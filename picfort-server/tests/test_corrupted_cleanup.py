"""Corrupted media failures surfaced in Clean up (T-142)."""

import os
import sqlite3
import sys
import tempfile
import unittest
from contextlib import closing
from types import SimpleNamespace
from unittest.mock import MagicMock

import requests

sys.path.insert(0, os.path.dirname(os.path.dirname(__file__)))
sys.path.insert(0, os.path.dirname(__file__))

import app as server_app
from auth import Authenticator
from helpers import FakeImmich
from photo_ai import MAX_ATTEMPTS, PhotoAiConfig, PhotoAiStore, PhotoAiWorker
from test_wall import FakeImmichAuth, MAMA, TATA
from video_ai import MediaError, VideoAiConfig, VideoAiStore, VideoAiWorker

DAD = TATA
VID_1 = "bbbb0000-0000-0000-0000-000000000001"
VID_2 = "33333333-3333-3333-3333-333333333333"
PHOTO_1 = "44444444-4444-4444-4444-444444444444"
PHOTO_2 = "55555555-5555-5555-5555-555555555555"


class CorruptedCleanupTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.photo_store = PhotoAiStore(os.path.join(self.tmp.name, "photo_ai.db"))
        self.video_store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))
        auth = Authenticator(FakeImmichAuth())
        self.tagger = MagicMock()
        flask_app = server_app.create_app(
            controller=MagicMock(),
            slideshow=MagicMock(),
            immich=FakeImmich(),
            auth=auth,
            photo_ai=self.photo_store,
            photo_ai_tagger=self.tagger,
            video_ai=self.video_store,
        )
        self.app = flask_app.test_client()

    def tearDown(self):
        self.tmp.cleanup()

    def _headers(self, token="mama-token"):
        return {"Authorization": f"Bearer {token}"}

    def _fail_video(self, asset_id, owner_id, error="ffprobe failed: Invalid data", corrupted=True, times=MAX_ATTEMPTS):
        for _ in range(times):
            self.video_store.record_failure(asset_id, owner_id, error, corrupted=corrupted)

    def _fail_photo(self, asset_id, owner_id, error="Unreadable preview", corrupted=True, times=MAX_ATTEMPTS):
        for _ in range(times):
            self.photo_store.record_failure(asset_id, error, owner_id=owner_id, corrupted=corrupted)

    def test_corrupted_videos_and_photos_listed_for_owner_only(self):
        self._fail_video(VID_1, MAMA, corrupted=True)
        self._fail_video(VID_2, DAD, corrupted=True)
        self._fail_photo(PHOTO_1, MAMA, corrupted=True)
        # Non-corrupted failure (e.g. transient error) and < MAX_ATTEMPTS must not appear.
        self._fail_video("66666666-6666-6666-6666-666666666666", MAMA, error="transcription error", corrupted=False)
        self._fail_photo(PHOTO_2, MAMA, corrupted=True, times=MAX_ATTEMPTS - 1)

        r = self.app.get("/photo-insights/cleanup?filter=low_quality", headers=self._headers("mama-token"))
        self.assertEqual(200, r.status_code)
        items = {i["asset_id"]: i for i in r.get_json()["items"]}
        self.assertEqual({VID_1, PHOTO_1}, set(items))
        self.assertTrue(items[VID_1]["is_video"])
        self.assertEqual("corrupted", items[VID_1]["category"])
        self.assertEqual(0, items[VID_1]["quality"])
        self.assertFalse(items[PHOTO_1]["is_video"])

        status = self.app.get("/photo-insights/status", headers=self._headers("mama-token")).get_json()
        self.assertEqual(2, status["corrupted_count"])
        self.assertEqual(2, status["cleanup_count"])

    def test_dismiss_hides_corrupted_item_and_enforces_owner(self):
        self._fail_video(VID_1, MAMA, corrupted=True)
        self._fail_photo(PHOTO_1, MAMA, corrupted=True)

        # Dad cannot dismiss Mama's corrupted video or photo.
        r = self.app.post(f"/photo-insights/{VID_1}/dismiss", headers=self._headers("tata-token"))
        self.assertEqual(403, r.status_code)
        r = self.app.post(f"/photo-insights/{PHOTO_1}/dismiss", headers=self._headers("tata-token"))
        self.assertEqual(403, r.status_code)

        # Mama keeps both -> they leave Clean up and lose ai/cleanup/low-quality tag.
        self.assertEqual(200, self.app.post(f"/photo-insights/{VID_1}/dismiss", headers=self._headers()).status_code)
        self.assertEqual(200, self.app.post(f"/photo-insights/{PHOTO_1}/dismiss", headers=self._headers()).status_code)
        self.tagger.remove_cleanup_tags.assert_any_call(VID_1, ["ai/cleanup/low-quality"])
        self.tagger.remove_cleanup_tags.assert_any_call(PHOTO_1, ["ai/cleanup/low-quality"])
        r = self.app.get("/photo-insights/cleanup?filter=low_quality", headers=self._headers())
        self.assertEqual([], r.get_json()["items"])
        status = self.app.get("/photo-insights/status", headers=self._headers()).get_json()
        self.assertEqual(0, status["corrupted_count"])

    def test_delete_and_delete_batch_remove_corrupted_failures_with_owner_check(self):
        self._fail_video(VID_1, MAMA, corrupted=True)
        self._fail_video(VID_2, DAD, corrupted=True)
        self._fail_photo(PHOTO_1, MAMA, corrupted=True)

        # Single delete rejects other owner.
        self.assertEqual(403, self.app.delete(f"/photo-insights/{VID_2}", headers=self._headers()).status_code)
        self.assertEqual(204, self.app.delete(f"/photo-insights/{VID_1}", headers=self._headers()).status_code)

        # Batch delete skips Dad's video and removes Mama's photo.
        r = self.app.post(
            "/photo-insights/delete-batch",
            json={"asset_ids": [PHOTO_1, VID_2]},
            headers=self._headers(),
        )
        self.assertEqual(200, r.status_code)
        body = r.get_json()
        self.assertEqual(1, body["deleted"])
        self.assertEqual([VID_2], body["forbidden"])

        self.assertEqual([], self.app.get("/photo-insights/cleanup?filter=corrupted", headers=self._headers()).get_json()["items"])
        dad_items = self.app.get("/photo-insights/cleanup?filter=corrupted", headers=self._headers("tata-token")).get_json()["items"]
        self.assertEqual([VID_2], [i["asset_id"] for i in dad_items])

    def test_video_worker_marks_media_error_as_corrupted(self):
        immich = MagicMock()
        immich.recent_videos.return_value = ([{"id": VID_1, "ownerId": MAMA, "duration": "0:05"}], False)
        immich.download_video.side_effect = lambda asset_id, dest, original=False: open(dest, "wb").write(b"junk")
        media = MagicMock()
        media.probe.side_effect = MediaError("ffprobe failed: Invalid data found when processing input")
        lib = SimpleNamespace(key="server", name="server", user_id=MAMA, immich=immich, tagger=MagicMock())
        worker = VideoAiWorker(
            VideoAiConfig(transcribe_model="m", transcribe_url="http://localhost:11434", batch_size=1),
            self.video_store,
            lambda: [lib],
            MagicMock(model="m"),
            media=media,
        )
        worker.check = lambda: None

        for _ in range(MAX_ATTEMPTS):
            worker.run_batch()

        items = self.video_store.list_corrupted(owner_id=MAMA)
        self.assertEqual([VID_1], [i["asset_id"] for i in items])
        lib.tagger.apply.assert_called_once_with(VID_1, ["ai/cleanup/low-quality"])

    def test_photo_worker_marks_unreadable_preview_as_corrupted(self):
        immich = MagicMock()
        immich.me.return_value = {"id": MAMA, "name": "Mama"}
        immich.recent_images.return_value = ([{"id": PHOTO_1, "ownerId": MAMA}], False)
        resp = requests.Response()
        resp.status_code = 500
        immich.preview_bytes.side_effect = requests.HTTPError("500 Server Error", response=resp)
        tagger = MagicMock()
        worker = PhotoAiWorker(
            PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="m", batch_size=1, tag_immich=False),
            self.photo_store,
            immich,
            MagicMock(),
            tagger,
        )

        for _ in range(MAX_ATTEMPTS):
            worker.run_batch()

        items = self.photo_store.list_corrupted(owner_id=MAMA)
        self.assertEqual([PHOTO_1], [i["asset_id"] for i in items])
        tagger.apply.assert_called_once_with(PHOTO_1, ["ai/cleanup/low-quality"])

    def test_video_ai_v4_migration_marks_existing_ffprobe_failures_as_corrupted(self):
        db = os.path.join(self.tmp.name, "video_v4.db")
        VideoAiStore(db)
        with closing(sqlite3.connect(db)) as conn:
            conn.executescript(
                f"""
                ALTER TABLE video_failures DROP COLUMN corrupted;
                ALTER TABLE video_failures DROP COLUMN dismissed;
                ALTER TABLE video_insights DROP COLUMN quality;
                ALTER TABLE video_insights DROP COLUMN interest;
                ALTER TABLE video_insights DROP COLUMN is_best;
                INSERT INTO video_failures (asset_id, owner_id, attempts, last_error, updated_at) VALUES
                    ('{VID_1}', '{MAMA}', 3, 'ffprobe failed: /tmp/x/video: Invalid data found', '2026-12-06T07:34:37Z'),
                    ('{VID_2}', '{MAMA}', 3, 'transcription timed out', '2026-12-06T07:00:00Z');
                PRAGMA user_version = 4;
                """
            )
        store = VideoAiStore(db)
        self.assertIsNone(store.migration_error)
        items = store.list_corrupted(owner_id=MAMA)
        self.assertEqual([VID_1], [i["asset_id"] for i in items])


if __name__ == "__main__":
    unittest.main()
