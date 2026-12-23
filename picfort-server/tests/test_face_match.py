"""Face gate + Immich ML matching to the owner's people (T-131, ADR 0025)."""

import json
import os
import sys
import tempfile
import unittest
from datetime import datetime
from types import SimpleNamespace

sys.path.insert(0, os.path.dirname(os.path.dirname(__file__)))
sys.path.insert(0, os.path.dirname(__file__))

import requests

from face_match import (
    FaceMatcher, PersonFaceIndex, cosine_distance, decode_embedding, encode_embedding, parse_ml_embedding, person_tag,
    recurring_face,
)
from photo_ai import ImmichTagger
from test_video_ai import FakeDescriber, http_error, FakeMedia, FakeResponse, FakeTranscriber, FakeVideoImmich, MAMA, no_dns, video
from video_ai import VideoAiConfig, VideoAiStore, VideoAiWorker

NOW = datetime(2026, 12, 5, 2, 0)
REF = [1.0, 0.0]
NEAR = [0.99, 0.01]
FAR = [0.0, 1.0]
BOX = (0.1, 0.1, 0.3, 0.3)
OTHER_BOX = (0.6, 0.6, 0.8, 0.8)


class MathTest(unittest.TestCase):
    def test_embedding_round_trip_and_distances(self):
        self.assertEqual([0.5, -0.25], decode_embedding(encode_embedding([0.5, -0.25])))
        self.assertAlmostEqual(0.0, cosine_distance(REF, REF), places=6)
        self.assertAlmostEqual(1.0, cosine_distance(REF, FAR), places=6)
        self.assertEqual(2.0, cosine_distance([], REF))
        self.assertEqual(2.0, cosine_distance(REF, [1.0]))

    def test_match_respects_the_distance_threshold(self):
        matcher = FaceMatcher("http://ml:3003", max_distance=0.5)
        refs = [{"person_id": "p1", "name": "Ola", "embedding": REF}]
        self.assertEqual("p1", matcher.match(NEAR, refs)["person_id"])
        self.assertIsNone(matcher.match(FAR, refs))

    def test_person_tag_sanitizes(self):
        self.assertEqual("ai/person/Ola Kowalska", person_tag(" Ola / Kowalska "))
        self.assertEqual("", person_tag("  / "))


class ContractTest(unittest.TestCase):
    def test_predict_entries_and_multipart_image(self):
        sent = {}

        class Session:
            def post(self, url, files=None, data=None, timeout=None):
                sent.update(url=url, entries=json.loads(data["entries"]), image=files["image"][1])
                return FakeResponse(body={"facial-recognition": [
                    {"boundingBox": {"x1": 0, "y1": 0, "x2": 10, "y2": 10},
                     "embedding": json.dumps(REF), "score": 0.9},
                ], "imageWidth": 40, "imageHeight": 20})

        matcher = FaceMatcher("http://ml:3003/", session=Session())
        faces = matcher.faces(b"jpeg")
        self.assertEqual("http://ml:3003/predict", sent["url"])
        self.assertEqual(b"jpeg", sent["image"])
        face = sent["entries"]["facial-recognition"]
        self.assertEqual(("buffalo_l", 0.7), (face["detection"]["modelName"], face["detection"]["options"]["minScore"]))
        self.assertEqual("buffalo_l", face["recognition"]["modelName"])
        self.assertEqual([(REF, 0.9, 100)], [(f["embedding"], f["score"], f["area"]) for f in faces])
        self.assertEqual((0.0, 0.0, 0.25, 0.5), faces[0]["box"])


    def test_unknown_embedding_format_is_an_error(self):
        self.assertEqual(REF, parse_ml_embedding("[1.0,0.0]"))
        for bad in (encode_embedding(REF), "[]", "{}", None):
            with self.assertRaises(ValueError):
                parse_ml_embedding(bad)


class GateImmich(FakeVideoImmich):
    """FakeVideoImmich plus people, their photos and a working tag store."""

    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.tag_ids = {}
        self.asset_tags = {}
        self.people_list = [{"id": "p1", "name": "Ola"}]

    def upsert_tags(self, names):
        for name in names:
            self.tag_ids.setdefault(name, f"t:{name}")
        return {name: self.tag_ids[name] for name in names}

    def tag_assets(self, tag_ids, asset_ids):
        values = {i: v for v, i in self.tag_ids.items()}
        for asset_id in asset_ids:
            self.asset_tags.setdefault(asset_id, set()).update(values[t] for t in tag_ids)

    def untag_asset(self, tag_id, asset_id):
        values = {i: v for v, i in self.tag_ids.items()}
        self.asset_tags.get(asset_id, set()).discard(values.get(tag_id))

    def asset_info(self, asset_id):
        info = super().asset_info(asset_id)
        info["tags"] = [{"value": v, "id": self.tag_ids.get(v, "")}
                        for v in sorted(self.asset_tags.get(asset_id, set()))]
        return info

    def people(self, size=1000):
        return self.people_list

    def person_photos(self, person_id, size=20):
        return [f"face-{person_id}"]

    def face_boxes(self, asset_id, person_id):
        return [BOX]

    def preview_bytes(self, asset_id):
        return asset_id.encode()


class FakeMatcher(FaceMatcher):
    """Canned faces per image bytes; counts calls."""

    def __init__(self, by_image):
        super().__init__("http://ml:3003")
        self.by_image = by_image
        self.calls = []

    def faces(self, jpeg):
        self.calls.append(jpeg)
        return [{"embedding": e, "score": 0.9, "area": 100, "box": BOX if i == 0 else OTHER_BOX}
                for i, e in enumerate(self.by_image.get(jpeg, []))]


class ReferenceTest(unittest.TestCase):
    """The reference face comes from the person's photos; thumbnails are too tight for the detector."""

    class Immich:
        def __init__(self, photos, boxes=None):
            self.photos, self.boxes, self.box_calls = photos, boxes, 0

        def people(self, size=1000):
            return [{"id": "p1", "name": "Ola"}, {"id": "p2", "name": ""}]

        def person_photos(self, person_id, size=20):
            assert person_id == "p1", "unnamed people need no reference"
            return list(self.photos)

        def face_boxes(self, asset_id, person_id):
            self.box_calls += 1
            if self.boxes is None:
                raise http_error(403)
            return self.boxes

        def preview_bytes(self, asset_id):
            return asset_id.encode()

    def references(self, photos, boxes=None):
        store = SimpleNamespace(person_faces=lambda owner: [], replace_person_faces=lambda owner, refs: None)
        self.immich = self.Immich(photos, boxes)
        matcher = FakeMatcher({name.encode(): faces for name, faces in photos.items()})
        index = PersonFaceIndex(matcher, store, now=lambda: NOW)
        return [r["embedding"] for r in index.for_library(SimpleNamespace(key="k", user_id=None, immich=self.immich))]

    def test_immich_box_picks_the_face_in_a_group(self):
        self.assertEqual([FAR], self.references({"a": [REF, FAR]}, boxes=[OTHER_BOX]))

    def test_different_looks_of_one_person_still_give_a_reference(self):
        reference, = self.references({"a": [REF], "b": [FAR], "c": [NEAR], "d": [REF]}, boxes=[BOX])
        self.assertLess(cosine_distance(REF, reference), 0.01)  # one odd photo does not win
        self.assertEqual(1, len(self.references({"a": [REF], "b": [REF], "c": [FAR], "d": [FAR]}, boxes=[BOX])))

    def test_no_detected_face_in_the_box_means_no_reference(self):
        self.assertEqual([], self.references({"a": [REF]}, boxes=[OTHER_BOX]))

    def test_without_face_read_the_recurring_face_is_used(self):
        self.assertEqual([REF], self.references({"a": [FAR, REF], "b": [REF], "c": [REF]}))
        self.assertEqual(1, self.immich.box_calls)  # one 403 is enough

    def test_people_always_together_are_not_guessed(self):
        self.assertIsNone(recurring_face([[{"embedding": REF}, {"embedding": FAR}]] * 3))
        self.assertIsNone(recurring_face([[{"embedding": REF}, {"embedding": FAR}]]))
        self.assertIsNone(recurring_face([]))


class FaceDescriber(FakeDescriber):
    has_face = True

    def describe(self, frames, transcript, language):
        answer = super().describe(frames, transcript, language)
        answer["has_face"] = self.has_face
        return answer


class WorkerGateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))

    def tearDown(self):
        self.tmp.cleanup()

    def worker(self, immich, matcher, describer=None, **cfg):
        lib = SimpleNamespace(key="server", immich=immich, user_id=None, name="server",
                              tagger=ImmichTagger(immich, enabled=True))
        index = PersonFaceIndex(matcher, self.store, now=lambda: NOW)
        cfg.setdefault("ollama_url", "http://localhost:11434")
        cfg.setdefault("ml_url", "http://ml:3003")
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://localhost:11434", **cfg)
        return VideoAiWorker(config, self.store, lambda: [lib], FakeTranscriber(), describer,
                             media=FakeMedia(), now=lambda: NOW, resolve=no_dns,
                             media_available=lambda: True, face_index=index)

    def matcher(self):
        return FakeMatcher({b"face-p1": [REF], b"jpeg-1": [NEAR], b"jpeg-2": [NEAR], b"jpeg-3": [NEAR]})

    def test_face_gate_tags_person_and_face(self):
        immich = GateImmich({1: [video("v1")]})
        matcher = self.matcher()
        w = self.worker(immich, matcher, describer=FaceDescriber())
        self.assertEqual(1, w.run_batch())
        self.assertEqual({"ai/face", "ai/person/Ola"}, immich.asset_tags["v1"])
        self.assertIn(b"face-p1", matcher.calls)  # reference embedding fetched
        self.assertEqual(4, len(matcher.calls))  # reference + three keyframes
        with self.store.connect() as conn:
            self.assertEqual(1, conn.execute("SELECT has_face FROM video_insights").fetchone()[0])
        stats = self.store.dashboard_stats()
        self.assertEqual((1, 1, 1), (stats["with_face"], stats["with_people"], stats["face_references"]))

    def test_no_face_means_no_ml_calls_and_no_tags(self):
        immich = GateImmich({1: [video("v1")]})
        matcher = self.matcher()
        describer = FaceDescriber()
        describer.has_face = False
        w = self.worker(immich, matcher, describer=describer)
        self.assertEqual(1, w.run_batch())
        self.assertEqual([], matcher.calls)
        self.assertEqual(set(), immich.asset_tags.get("v1", set()))

    def test_retry_replaces_stale_person_tags(self):
        immich = GateImmich({1: [video("v1")]})
        immich.upsert_tags(["ai/person/Inny"])
        immich.tag_assets(["t:ai/person/Inny"], ["v1"])
        w = self.worker(immich, self.matcher(), describer=FaceDescriber())
        self.assertEqual(1, w.run_batch())
        self.assertEqual({"ai/face", "ai/person/Ola"}, immich.asset_tags["v1"])

    def test_false_gate_removes_old_face_tags(self):
        immich = GateImmich({1: [video("v1")]})
        immich.upsert_tags(["ai/face", "ai/person/Ola"])
        immich.tag_assets(["t:ai/face", "t:ai/person/Ola"], ["v1"])
        describer = FaceDescriber()
        describer.has_face = False
        w = self.worker(immich, self.matcher(), describer=describer)
        self.assertEqual(1, w.run_batch())
        self.assertEqual(set(), immich.asset_tags["v1"])

    def test_ml_outage_does_not_blame_the_video(self):
        class DownMatcher(FakeMatcher):
            def faces(self, jpeg):
                raise requests.ConnectionError("ml down")

        immich = GateImmich({1: [video("v1")]})
        w = self.worker(immich, DownMatcher({}), describer=FaceDescriber())
        self.assertEqual(1, w.run_batch())
        self.assertIsNotNone(self.store.get("v1", {MAMA}))

    def test_unexpected_ml_answer_keeps_the_transcript(self):
        class OddMatcher(FakeMatcher):
            def faces(self, jpeg):
                raise ValueError("Incorrect padding")

        immich = GateImmich({1: [video("v1")]})
        w = self.worker(immich, OddMatcher({}), describer=FaceDescriber())
        with self.assertLogs("video_ai", "WARNING") as logs:
            self.assertEqual(1, w.run_batch())
        self.assertTrue(any("Face matching of v1 failed" in line for line in logs.output))
        self.assertIsNotNone(self.store.get("v1", {MAMA}))
        self.assertEqual(0, self.store.dashboard_stats()["failed_skipped"])

    def test_missing_person_read_is_one_warning_and_a_dashboard_line(self):
        class NoPeopleImmich(GateImmich):
            forbidden = True

            def people(self, size=1000):
                if self.forbidden:
                    raise http_error(403)
                return super().people(size)

        immich = NoPeopleImmich({1: [video("v1"), video("v2")]})
        w = self.worker(immich, self.matcher(), describer=FaceDescriber())
        with self.assertLogs("video_ai", "WARNING") as logs:
            self.assertEqual(2, w.run_batch())
        self.assertEqual(1, sum("person.read" in line for line in logs.output))
        self.assertTrue(all("Face matching of" not in line for line in logs.output))
        self.assertIn("person.read", " ".join(w.permissions.problems()))
        immich.forbidden = False
        immich.pages = {1: [video("v3")]}
        self.assertEqual(1, w.run_batch())
        self.assertEqual([], w.permissions.problems())
        self.assertEqual({"ai/face", "ai/person/Ola"}, immich.asset_tags["v3"])

    def test_without_describer_there_is_no_gate_and_no_matching(self):
        immich = GateImmich({1: [video("v1")]})
        matcher = self.matcher()
        w = self.worker(immich, matcher, describer=None)
        self.assertEqual(1, w.run_batch())
        self.assertEqual([], matcher.calls)

    def test_public_ml_url_disables_the_worker(self):
        w = self.worker(GateImmich({1: [video("v1")]}), self.matcher(), ml_url="https://8.8.8.8")
        self.assertEqual(0, w.run_batch())
        self.assertIn("IMMICH_ML_URL", w.problem or "")

    def test_unreachable_ml_logs_install_hint_at_start(self):
        class DownMatcher(FakeMatcher):
            def ping(self):
                raise requests.ConnectionError("name resolution")

        immich = GateImmich({1: [video("v1")]})
        w = self.worker(immich, DownMatcher({}), describer=FaceDescriber(), start_delay_minutes=60)
        with self.assertLogs("video_ai", "WARNING") as logs:
            w.start()
        w.stop()
        self.assertTrue(any("INSTALL.md" in line for line in logs.output))

    def test_references_refresh_after_ttl_and_drop_gone_people(self):
        immich = GateImmich({1: [video("v1")]})
        matcher = self.matcher()
        index = PersonFaceIndex(matcher, self.store, now=lambda: NOW)
        lib = SimpleNamespace(key="server", immich=immich, user_id=None)
        self.assertEqual(1, len(index.for_library(lib)))
        calls = len(matcher.calls)
        index.for_library(lib)  # fresh cache: no new ML calls
        self.assertEqual(calls, len(matcher.calls))
        immich.people_list = []
        later = PersonFaceIndex(matcher, self.store, now=lambda: NOW.replace(day=7))
        self.assertEqual([], later.for_library(lib))


if __name__ == "__main__":
    unittest.main()