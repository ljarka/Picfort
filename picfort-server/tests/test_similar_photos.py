import io
import os
import tempfile
import unittest
from datetime import datetime

from PIL import Image

import app as server_app
import frame
from auth import Authenticator, User
from photo_ai import (
    SIMILAR_MAX_DHASH_DIST,
    ImmichTagger,
    PhotoAiConfig,
    PhotoAiStore,
    PhotoAiWorker,
    cluster_similar_photos,
    compute_dhash,
    dhash_distance,
)
from slideshow import Picker, SettingsStore, Slideshow
from test_app import FakeImmich

DAD = "11111111-1111-1111-1111-111111111111"
MOM = "22222222-2222-2222-2222-222222222222"


def _gradient_jpeg(shift: int = 0, reverse: bool = False) -> bytes:
    img = Image.new("RGB", (64, 64))
    px = img.load()
    for y in range(64):
        for x in range(64):
            v = ((63 - x) if reverse else x) * 4 + shift
            v = max(0, min(255, v))
            px[x, y] = (v, v, v)
    out = io.BytesIO()
    img.save(out, format="JPEG", quality=90)
    return out.getvalue()


class FakeBurstImmich:
    def __init__(self, previews: dict[str, bytes], owner_id: str = DAD):
        self._previews = previews
        self._owner_id = owner_id

    def me(self):
        return {"id": self._owner_id, "name": "Dad"}

    def recent_images(self, page=1, size=100):
        return [], False

    def preview_bytes(self, asset_id: str) -> bytes:
        return self._previews[asset_id]


class FakeSimilarAnalyzer:
    def __init__(self, same_moment: bool = True, best_index: int = 1, reason: str = "Sharpest eyes open"):
        self.same_moment = same_moment
        self.best_index = best_index
        self.reason = reason
        self.calls = 0

    def pick_best_similar(self, previews, meta=None):
        self.calls += 1
        return self.same_moment, self.best_index, self.reason


class SimilarPhotosTest(unittest.TestCase):
    def test_dhash_is_close_for_similar_images_and_far_for_different_ones(self):
        a = compute_dhash(_gradient_jpeg(shift=0))
        b = compute_dhash(_gradient_jpeg(shift=4))
        c = compute_dhash(_gradient_jpeg(shift=0, reverse=True))
        self.assertEqual(16, len(a))
        self.assertLessEqual(dhash_distance(a, b), SIMILAR_MAX_DHASH_DIST)
        self.assertGreater(dhash_distance(a, c), SIMILAR_MAX_DHASH_DIST)
        self.assertEqual("", compute_dhash(b"not-an-image"))

    def test_cluster_similar_photos_groups_by_time_and_hash_and_caps_size(self):
        h_same = "0f0f0f0f0f0f0f0f"
        h_near = "0f0f0f0f0f0f0f0e"  # distance 1
        h_diff = "f0f0f0f0f0f0f0f0"  # distance 64
        rows = [
            {"asset_id": "a1", "owner_id": DAD, "dhash": h_same, "taken_at": "2026-05-01T10:00:00Z", "quality": 3},
            {"asset_id": "a2", "owner_id": DAD, "dhash": h_near, "taken_at": "2026-05-01T10:00:12Z", "quality": 5},
            {"asset_id": "a3", "owner_id": DAD, "dhash": h_diff, "taken_at": "2026-05-01T10:00:20Z", "quality": 4},
            # Same hash, but 10 minutes later -> separate moment
            {"asset_id": "a4", "owner_id": DAD, "dhash": h_same, "taken_at": "2026-05-01T10:15:00Z", "quality": 4},
        ]
        groups = cluster_similar_photos(rows)
        self.assertEqual(1, len(groups))
        self.assertEqual(["a1", "a2"], groups[0]["asset_ids"])

    def test_worker_detects_burst_picks_best_and_skips_non_similar_on_recheck(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            p1, p2, p3 = _gradient_jpeg(0), _gradient_jpeg(2), _gradient_jpeg(4)
            for aid, raw, ts in [
                ("a1", p1, "2026-05-01T10:00:00Z"),
                ("a2", p2, "2026-05-01T10:00:05Z"),
                ("a3", p3, "2026-05-01T10:00:09Z"),
            ]:
                store.save(
                    aid, "m", {"category": "photo", "quality": 4},
                    owner_id=DAD, dhash=compute_dhash(raw), taken_at=ts,
                )

            immich = FakeBurstImmich({"a1": p1, "a2": p2, "a3": p3}, owner_id=DAD)
            analyzer = FakeSimilarAnalyzer(same_moment=True, best_index=1, reason="Everyone smiling")
            cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="gemma4")
            worker = PhotoAiWorker(cfg, store, immich, analyzer, ImmichTagger(immich, enabled=False),
                                   now=lambda: datetime(2026, 5, 1, 23, 0))

            self.assertEqual(1, worker.refresh_similar_groups())
            self.assertEqual(1, analyzer.calls)
            groups = store.list_similar_groups(owner_id=DAD)
            self.assertEqual(1, len(groups))
            self.assertEqual("a2", groups[0]["best_asset_id"])
            self.assertEqual("Everyone smiling", groups[0]["reason"])
            self.assertEqual(["a1", "a2", "a3"], groups[0]["asset_ids"])

            # Second run skips already-known group.
            self.assertEqual(0, worker.refresh_similar_groups())
            self.assertEqual(1, analyzer.calls)

    def test_not_similar_verdict_is_remembered_and_hidden(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            p1, p2 = _gradient_jpeg(0), _gradient_jpeg(2)
            for aid, raw, ts in [("b1", p1, "2026-05-01T10:00:00Z"), ("b2", p2, "2026-05-01T10:00:05Z")]:
                store.save(
                    aid, "m", {"category": "photo", "quality": 4},
                    owner_id=DAD, dhash=compute_dhash(raw), taken_at=ts,
                )
            immich = FakeBurstImmich({"b1": p1, "b2": p2}, owner_id=DAD)
            analyzer = FakeSimilarAnalyzer(same_moment=False, best_index=0, reason="Different moments")
            cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="gemma4")
            worker = PhotoAiWorker(cfg, store, immich, analyzer, ImmichTagger(immich, enabled=False))

            self.assertEqual(0, worker.refresh_similar_groups())
            self.assertEqual([], store.list_similar_groups(owner_id=DAD))
            # Won't ask Ollama again.
            self.assertEqual(0, worker.refresh_similar_groups())
            self.assertEqual(1, analyzer.calls)

    def test_api_isolates_similar_groups_per_owner_and_handles_dismiss_and_delete(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            a1 = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1"
            a2 = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2"
            m1 = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1"
            m2 = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2"
            store.save(a1, "m", {"category": "photo"}, owner_id=DAD)
            store.save(a2, "m", {"category": "photo"}, owner_id=DAD)
            store.save_similar_group("g-dad", DAD, [a1, a2], a2, "Sharper", "2026-05-01T10:00:05Z")
            store.save_similar_group("g-mom", MOM, [m1, m2], m1, "Better light", "2026-05-02T10:00:05Z")

            users = {"dad-token": User(DAD, "Dad"), "mom-token": User(MOM, "Mom")}
            cfg = frame.Config(immich_url="http://immich", immich_api_key="k",
                               preview_path=os.path.join(d, "p.png"))
            controller = server_app.FrameController(cfg, min_interval=0, display=lambda _: None, prepare=lambda a: a)
            slideshow = Slideshow(SettingsStore(os.path.join(d, "s.json")), Picker(FakeImmich()), controller.try_show)
            flask_app = server_app.create_app(
                controller,
                slideshow,
                FakeImmich(),
                auth=Authenticator(lambda t: users.get(t)),
                photo_ai=store,
            )
            dad_client = flask_app.test_client()
            dad_headers = {"Authorization": "Bearer dad-token"}
            mom_headers = {"Authorization": "Bearer mom-token"}

            dad_items = dad_client.get("/photo-insights/similar", headers=dad_headers).get_json()["items"]
            mom_items = dad_client.get("/photo-insights/similar", headers=mom_headers).get_json()["items"]
            self.assertEqual(["g-dad"], [g["group_key"] for g in dad_items])
            self.assertEqual(["g-mom"], [g["group_key"] for g in mom_items])

            # Cross-owner dismiss / resolve is forbidden.
            self.assertEqual(403, dad_client.post("/photo-insights/similar/g-mom/dismiss", headers=dad_headers).status_code)
            self.assertEqual(403, dad_client.post("/photo-insights/similar/g-dad/resolve", headers=mom_headers).status_code)

            # Deleting one of two assets in Dad's group resolves the group automatically.
            self.assertEqual(204, dad_client.delete(f"/photo-insights/{a1}", headers=dad_headers).status_code)
            self.assertEqual([], dad_client.get("/photo-insights/similar", headers=dad_headers).get_json()["items"])

            # Mom dismissing her group hides it.
            self.assertEqual(200, dad_client.post("/photo-insights/similar/g-mom/dismiss", headers=mom_headers).status_code)
            self.assertEqual([], dad_client.get("/photo-insights/similar", headers=mom_headers).get_json()["items"])

    def test_backfill_dhashes_populates_already_analyzed_photos_and_finds_bursts(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            p1, p2 = _gradient_jpeg(0), _gradient_jpeg(4)
            # Pre-existing analyzed rows without dhash / taken_at.
            store.save("old-1", "m", {"category": "photo", "quality": 3}, owner_id=DAD)
            store.save("old-2", "m", {"category": "photo", "quality": 5}, owner_id=DAD)

            class BackfillImmich(FakeBurstImmich):
                def recent_images(self, page=1, size=100):
                    if page != 1:
                        return [], False
                    return [
                        {"id": "old-1", "ownerId": DAD, "localDateTime": "2026-04-01T12:00:00Z"},
                        {"id": "old-2", "ownerId": DAD, "localDateTime": "2026-04-01T12:00:08Z"},
                    ], False

            immich = BackfillImmich({"old-1": p1, "old-2": p2}, owner_id=DAD)
            analyzer = FakeSimilarAnalyzer(same_moment=True, best_index=1, reason="Sharper")
            cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="gemma4")
            worker = PhotoAiWorker(cfg, store, immich, analyzer, ImmichTagger(immich, enabled=False))

            self.assertEqual(2, worker.backfill_dhashes())
            self.assertEqual(1, worker.refresh_similar_groups())
            groups = store.list_similar_groups(owner_id=DAD)
            self.assertEqual(1, len(groups))
            self.assertEqual("old-2", groups[0]["best_asset_id"])

    def test_backfill_skips_immich_once_everything_is_hashed(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            store.save("done-1", "m", {"category": "photo"}, owner_id=DAD, dhash="ab" * 8, taken_at="2026-04-01")

            class CountingImmich(FakeBurstImmich):
                calls = 0

                def recent_images(self, page=1, size=100):
                    CountingImmich.calls += 1
                    return [], False

            immich = CountingImmich({}, owner_id=DAD)
            cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="gemma4")
            worker = PhotoAiWorker(cfg, store, immich, FakeSimilarAnalyzer(), ImmichTagger(immich, enabled=False))

            self.assertEqual(0, worker.backfill_dhashes())
            self.assertEqual(0, CountingImmich.calls)

    def test_backfill_failure_does_not_skip_similar_groups(self):
        with tempfile.TemporaryDirectory() as d:
            store = PhotoAiStore(os.path.join(d, "photo_ai.db"))
            immich = FakeBurstImmich({}, owner_id=DAD)
            cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="gemma4")
            worker = PhotoAiWorker(cfg, store, immich, FakeSimilarAnalyzer(), ImmichTagger(immich, enabled=False))
            refreshed = []

            def broken_backfill(lib=None):
                raise ConnectionError("Immich is down")

            worker.backfill_dhashes = broken_backfill
            worker.refresh_similar_groups = lambda lib=None: refreshed.append(lib) or 0

            worker.run_batch()
            self.assertEqual(1, len(refreshed))


if __name__ == "__main__":
    unittest.main()
