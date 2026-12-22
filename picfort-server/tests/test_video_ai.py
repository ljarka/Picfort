import os
import subprocess
import tempfile
import unittest
import wave
from contextlib import closing
from datetime import datetime
from types import SimpleNamespace

import requests
from helpers import FakeImmich

import frame
from app import FrameController, create_app
from auth import Authenticator, User
from photo_ai import MAX_ATTEMPTS
from slideshow import Picker, SettingsStore, Slideshow
from video_ai import (
    PIECE_MAX_SECONDS,
    MediaError,
    MediaTools,
    TranscribeTimeout,
    Transcriber,
    TranscriberUnavailable,
    VideoAiConfig,
    VideoAiStore,
    VideoAiWorker,
    VideoDescriber,
    immich_description,
    keyframe_positions,
    local_url_problem,
    owner_library,
    parse_duration,
    parse_silences,
    plan_pieces,
    silent_share,
    slice_wav,
)

MAMA = "11111111-1111-1111-1111-111111111111"
TATA = "22222222-2222-2222-2222-222222222222"
OBCY = "33333333-3333-3333-3333-333333333333"
USERS = {"mama-token": User(MAMA, "Mama"), "tata-token": User(TATA, "Tata"), "obcy-token": User(OBCY, "Obcy")}
SPEECH = "Cześć babciu! Zobacz, jak jeżdżę."


def http_error(status):
    resp = requests.Response()
    resp.status_code = status
    return requests.HTTPError(response=resp)


def no_dns(host, port):
    raise AssertionError(f"unexpected DNS lookup of {host}")


def write_wav(path, seconds, rate=16000):
    with closing(wave.open(path, "wb")) as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(b"\0\0" * int(seconds * rate))


def wav_seconds(path):
    with closing(wave.open(path, "rb")) as w:
        return w.getnframes() / w.getframerate()


class LocalUrlTest(unittest.TestCase):
    def test_local_hosts_are_accepted_without_dns(self):
        for url in ("http://host.docker.internal:11434", "http://localhost:11434", "http://127.0.0.1:11434",
                    "http://192.168.1.20:11434", "http://10.0.0.5", "http://100.101.102.103:11434",
                    "http://[::1]:11434", "http://ollama:11434", "http://mac-mini.local:11434",
                    "https://ollama.home.arpa"):
            with self.subTest(url=url):
                self.assertIsNone(local_url_problem("OLLAMA_URL", url, resolve=no_dns))

    def test_public_address_is_refused(self):
        problem = local_url_problem("VIDEO_AI_TRANSCRIBE_URL", "https://8.8.8.8/v1", resolve=no_dns)
        self.assertIn("VIDEO_AI_TRANSCRIBE_URL", problem)
        self.assertIn("public address", problem)

    def test_hostname_resolving_to_public_address_is_refused(self):
        resolve = lambda host, port: [(None, None, None, "", ("203.0.113.9", 0)), (None, None, None, "", ("1.1.1.1", 0))]
        self.assertIn("1.1.1.1", local_url_problem("OLLAMA_URL", "https://api.speech.example.com", resolve=resolve))

    def test_hostname_resolving_to_private_address_is_accepted(self):
        resolve = lambda host, port: [(None, None, None, "", ("192.168.0.7", 0))]
        self.assertIsNone(local_url_problem("OLLAMA_URL", "http://nas.example.com:11434", resolve=resolve))

    def test_unresolvable_host_and_bad_scheme(self):
        def fail(host, port):
            raise OSError("nodename nor servname provided")
        self.assertIn("does not resolve", local_url_problem("OLLAMA_URL", "http://ollama.example.com", resolve=fail))
        self.assertIn("http(s)", local_url_problem("OLLAMA_URL", "ftp://localhost", resolve=no_dns))
        self.assertIn("http(s)", local_url_problem("OLLAMA_URL", "localhost:11434", resolve=no_dns))


class PiecesTest(unittest.TestCase):
    def test_short_audio_is_one_piece(self):
        self.assertEqual([(0.0, 12.0)], plan_pieces(12.0, [(5.0, 6.0)]))
        self.assertEqual([], plan_pieces(0.0, []))

    def test_long_audio_is_cut_at_pauses_near_the_target(self):
        silences = [(2.0, 2.4), (6.6, 7.4), (12.0, 12.6), (20.0, 20.4), (27.0, 27.6)]
        self.assertEqual([(0.0, 7.0), (7.0, 12.3), (12.3, 20.2), (20.2, 30.0)], plan_pieces(30.0, silences))

    def test_without_pauses_cuts_hard_at_the_maximum(self):
        pieces = plan_pieces(40.0, [])
        self.assertEqual([(0.0, 15.0), (15.0, 30.0), (30.0, 40.0)], pieces)
        self.assertTrue(all(e - s <= PIECE_MAX_SECONDS for s, e in pieces))

    def test_parse_silences_from_ffmpeg_log(self):
        log = """[silencedetect @ 0x1] silence_start: -0.0123
[silencedetect @ 0x1] silence_end: 1.5 | silence_duration: 1.51
[silencedetect @ 0x1] silence_start: 4.508063
[silencedetect @ 0x1] silence_end: 5.908188 | silence_duration: 1.400125
[silencedetect @ 0x1] silence_start: 9.25"""
        self.assertEqual([(0.0, 1.5), (4.508063, 5.908188), (9.25, float("inf"))], parse_silences(log))

    def test_silent_share(self):
        self.assertEqual(0.4, silent_share(0, 10, [(2, 4), (8, 11)]))
        self.assertEqual(1.0, silent_share(5, 10, [(4, float("inf"))]))
        self.assertEqual(0.0, silent_share(0, 10, []))

    def test_slice_wav(self):
        with tempfile.TemporaryDirectory() as tmp:
            src, dst = os.path.join(tmp, "a.wav"), os.path.join(tmp, "b.wav")
            write_wav(src, 10)
            slice_wav(src, dst, 2.5, 6.0)
            self.assertAlmostEqual(3.5, wav_seconds(dst), places=3)


class ParsingTest(unittest.TestCase):
    def test_durations(self):
        self.assertEqual(62.5, parse_duration("0:01:02.500000"))
        self.assertEqual(3725.0, parse_duration("1:02:05"))
        self.assertEqual(12.0, parse_duration("12.0"))
        self.assertAlmostEqual(127.911, parse_duration(127911))
        self.assertAlmostEqual(2.916, parse_duration(2916))
        self.assertIsNone(parse_duration(0))
        self.assertIsNone(parse_duration(True))
        self.assertIsNone(parse_duration("0:00:00.00000"))
        self.assertIsNone(parse_duration(None))
        self.assertIsNone(parse_duration("n/a"))

    def test_immich_description_prefers_ai_text_then_transcript(self):
        self.assertEqual("Rower\n\nOla jedzie.", immich_description("Rower", "Ola jedzie.", "bla"))
        self.assertEqual("Cześć babciu!", immich_description("", "", "  Cześć   babciu! "))
        self.assertEqual("", immich_description("", "", "  "))
        long = immich_description("", "", "słowo " * 1000)
        self.assertLessEqual(len(long), 2000)
        self.assertTrue(long.endswith("…"))


class StoreTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))

    def tearDown(self):
        self.tmp.cleanup()

    def test_save_get_batch_and_owner_isolation(self):
        self.store.save("v1", MAMA, "done", language="pl", transcript="Cześć",
                        segments=[{"start": 0, "end": 1, "text": "Cześć"}])
        self.store.save("v2", TATA, "no_audio")
        item = self.store.get("v1", {MAMA})
        self.assertEqual("Cześć", item["segments"][0]["text"])
        self.assertNotIn("summary", item)  # descriptions live only in Immich (T-124)
        self.assertNotIn("description", item)
        self.assertIsNone(self.store.get("v1", {TATA}))
        self.assertEqual({"v1", "v2"}, set(self.store.batch(["v1", "v2", "v3"], {MAMA, TATA})))
        self.assertEqual({"v2"}, set(self.store.batch(["v1", "v2"], {TATA})))
        with self.assertRaises(ValueError):
            self.store.save("v3", MAMA, "weird")

    def test_failures_cap_and_forget(self):
        for _ in range(MAX_ATTEMPTS - 1):
            self.store.record_failure("v1", MAMA, "boom")
        self.assertEqual(set(), self.store.existing_ids(["v1"]))
        self.assertEqual(MAX_ATTEMPTS, self.store.record_failure("v1", MAMA, "boom"))
        self.assertEqual({"v1"}, self.store.existing_ids(["v1"]))
        self.assertEqual({"analyzed_count": 0, "failed_count": 1}, self.store.stats(owner_id=MAMA))
        self.assertEqual(MAMA, self.store.owner_of("v1"))
        self.store.forget("v1")
        self.assertEqual(set(), self.store.existing_ids(["v1"]))
        self.assertIsNone(self.store.owner_of("v1"))


class FakeVideoImmich:
    def __init__(self, pages=None, descriptions=None, update_error=None, originals=None):
        self.pages = pages or {}
        self.descriptions = dict(descriptions or {})
        self.update_error = update_error
        self.originals = dict(originals or {})  # asset_id -> what /original holds (default: same file)
        self.downloaded = []
        self.written = {}

    def recent_videos(self, page=1, size=100):
        return self.pages.get(page, []), (page + 1) in self.pages

    def download_video(self, asset_id, dest, original=False):
        self.downloaded.append(asset_id + (" (original)" if original else ""))
        content = self.originals.get(asset_id, asset_id) if original else asset_id
        with open(dest, "wb") as f:
            f.write(content.encode())

    def asset_info(self, asset_id):
        return {"id": asset_id, "exifInfo": {"description": self.descriptions.get(asset_id, "")}}

    def set_description(self, asset_id, text):
        if self.update_error:
            raise self.update_error
        self.written[asset_id] = text


class FakeMedia:
    """Videos named `silent*` have no audio stream; `broken*` can't be read by ffprobe.

    The extracted audio is `seconds` long with pauses at `pauses`.
    """

    def __init__(self, seconds=12.0, pauses=((5.8, 6.2),)):
        self.seconds = seconds
        self.pauses = list(pauses)

    def probe(self, path):
        with open(path, "rb") as f:
            name = f.read().decode()
        if name.startswith("broken"):
            raise MediaError("ffprobe failed: Invalid data found when processing input")
        return {"duration": self.seconds, "has_audio": not name.startswith("silent"), "has_video": True}

    def extract_audio(self, src, dst):
        write_wav(dst, self.seconds)

    def silences(self, wav):
        return self.pauses

    def keyframes(self, src, duration):
        return [b"jpeg-1", b"jpeg-2", b"jpeg-3"]


class FakeTranscriber:
    model = "gemma4:e4b"

    def __init__(self, error=None, texts=None):
        self.error = error
        self.texts = list(texts or [])
        self.pieces = []

    def transcribe(self, wav_path):
        self.pieces.append(round(wav_seconds(wav_path), 2))
        if self.error:
            raise self.error
        return self.texts.pop(0) if self.texts else SPEECH


class FakeDescriber:
    model = "gemma4:31b-mlx"

    def __init__(self, error=None):
        self.error = error
        self.calls = []

    def describe(self, frames, transcript, language):
        self.calls.append((len(frames), transcript, language))
        if self.error:
            raise self.error
        return {"summary": "Ola na rowerze", "description": "Ola jedzie na rowerze i woła babcię."}


def video(asset_id, owner=MAMA, duration="0:00:12.000000"):
    return {"id": asset_id, "ownerId": owner, "duration": duration}


class KeyframePositionsTest(unittest.TestCase):
    def test_count_grows_with_duration_between_three_and_eight(self):
        # T-139: three frames missed most of what happens in a longer clip.
        self.assertEqual([0.0], keyframe_positions(None))
        self.assertEqual(3, len(keyframe_positions(7)))
        self.assertEqual(4, len(keyframe_positions(60)))
        self.assertEqual(8, len(keyframe_positions(120)))
        self.assertEqual(8, len(keyframe_positions(600)))

    def test_frames_sit_in_the_middle_of_equal_slices(self):
        self.assertEqual([1.0, 3.0, 5.0], keyframe_positions(6))


class WorkerTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))
        self.media = FakeMedia()

    def tearDown(self):
        self.tmp.cleanup()

    def worker(self, immich, transcriber=None, describer=None, url="http://host.docker.internal:11434", **cfg):
        lib = SimpleNamespace(key="server", immich=immich, user_id=None, name="server")
        cfg.setdefault("ollama_url", url)
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url=url, **cfg)
        return VideoAiWorker(config, self.store, lambda: [lib], transcriber or FakeTranscriber(), describer,
                             media=self.media, now=lambda: datetime(2026, 12, 4, 2, 0),
                             resolve=no_dns, media_available=lambda: True)

    def failures(self):
        with closing(self.store.connect()) as conn:
            return [tuple(r) for r in conn.execute("SELECT asset_id, attempts FROM video_failures")]

    def test_pick_prefers_playable_videos_over_newer_long_ones(self):
        # T-137: newest pages full of over-limit recordings must not starve the short older ones.
        immich = FakeVideoImmich({
            1: [video("long1", duration="1:00:00.000000")],
            2: [video("long2", duration="2:00:00.000000")],
            3: [video("short1", duration="0:00:07.000000"), video("short2", duration="0:00:03.000000")],
        })
        w = self.worker(immich, batch_size=2)
        picked = [a["id"] for a in w._pick_unanalyzed(2, w.libraries()[0])]
        self.assertEqual(["short1", "short2"], picked)
        for sid in ("short1", "short2"):
            self.store.save(sid, MAMA, "done")
        # leftover slots still go newest-first, so long videos get their too_long mark
        picked2 = [a["id"] for a in w._pick_unanalyzed(2, w.libraries()[0])]
        self.assertEqual(["long1", "long2"], picked2)

    def test_deep_window_stays_on_a_page_that_filled_the_batch(self):
        # T-138: the rest of a page full of short videos comes next, not after a full lap.
        immich = FakeVideoImmich({
            1: [video("long1", duration="1:00:00.000000")],
            2: [video(f"s{i}") for i in range(4)],
            3: [video("later")],
        })
        w = self.worker(immich, batch_size=2)
        lib = w.libraries()[0]
        self.assertEqual(["s0", "s1"], [a["id"] for a in w._pick_unanalyzed(2, lib)])
        for sid in ("s0", "s1"):
            self.store.save(sid, MAMA, "done")
        self.assertEqual(["s2", "s3"], [a["id"] for a in w._pick_unanalyzed(2, lib)])

    def test_page_of_other_owners_videos_does_not_end_the_scan(self):
        # T-138: a page with none of this library's videos is not the end of Immich's list.
        immich = FakeVideoImmich({
            1: [video("theirs1", owner="papa")],
            2: [video("theirs2", owner="papa")],
            3: [video("mine")],
        })
        w = self.worker(immich, batch_size=2)
        lib = w.libraries()[0]
        lib.user_id = MAMA
        self.assertEqual(["mine"], [a["id"] for a in w._pick_unanalyzed(2, lib)])

    def test_disabled_without_speech_model_or_url(self):
        immich = FakeVideoImmich({1: [video("v1")]})
        w = self.worker(immich, url="")
        self.assertFalse(w.enabled)
        self.assertEqual(0, w.run_batch())
        self.assertFalse(VideoAiConfig(transcribe_url="http://localhost:11434").enabled)
        self.assertEqual([], immich.downloaded)

    def test_public_transcription_url_disables_the_worker(self):
        immich = FakeVideoImmich({1: [video("v1")]})
        w = self.worker(immich, url="https://8.8.8.8")
        self.assertEqual(0, w.run_batch())
        self.assertIn("VIDEO_AI_TRANSCRIBE_URL", w.problem)
        self.assertFalse(w.enabled)
        self.assertEqual([], immich.downloaded)

    def test_public_ollama_url_for_descriptions_disables_the_worker(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}), describer=FakeDescriber(), ollama_url="https://1.1.1.1")
        self.assertEqual(0, w.run_batch())
        self.assertIn("OLLAMA_URL", w.problem)

    def test_missing_ffmpeg_disables_the_worker(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}))
        w.media_available = lambda: False
        self.assertEqual(0, w.run_batch())
        self.assertIn("ffmpeg", w.problem)

    def test_outside_active_hours_does_nothing(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}), active_hours=(23, 7))
        w.now = lambda: datetime(2026, 12, 4, 14, 0)
        self.assertEqual(0, w.run_batch())

    def test_transcribes_describes_and_fills_empty_immich_description(self):
        immich = FakeVideoImmich({1: [video("v1"), video("v2")]}, descriptions={"v2": "Napisała mama"})
        describer = FakeDescriber()
        w = self.worker(immich, describer=describer, language="pl")
        self.assertEqual(2, w.run_batch())
        item = self.store.get("v1", {MAMA})
        self.assertEqual(("done", "pl"), (item["status"], item["language"]))
        self.assertEqual([{"start": 0.0, "end": 12.0, "text": SPEECH}], item["segments"])
        self.assertEqual((3, SPEECH, "pl"), describer.calls[0])
        self.assertEqual({"v1": "Ola na rowerze\n\nOla jedzie na rowerze i woła babcię."}, immich.written)
        self.assertEqual(1, self.store.dashboard_stats()["written_to_immich"])
        self.assertEqual(0, w.run_batch())  # nothing left

    def test_long_audio_becomes_captions_cut_at_pauses(self):
        self.media = FakeMedia(seconds=40.0, pauses=[(6.6, 7.4), (8.0, 21.0), (27.0, 27.6)])
        transcriber = FakeTranscriber(texts=["Raz.", "Dwa.", "Trzy."])
        self.assertEqual(1, self.worker(FakeVideoImmich({1: [video("v1")]}), transcriber=transcriber).run_batch())
        # Pieces 0-7, 7-14.5, 14.5-27.3, 27.3-40; 7-14.5 is 92% silence, so it is not sent to the model.
        self.assertEqual([7.0, 12.8, 12.7], transcriber.pieces)
        item = self.store.get("v1", {MAMA})
        self.assertEqual([(0.0, 7.0, "Raz."), (14.5, 27.3, "Dwa."), (27.3, 40.0, "Trzy.")],
                         [(s["start"], s["end"], s["text"]) for s in item["segments"]])
        self.assertEqual("Raz. Dwa. Trzy.", item["transcript"])

    def test_speech_model_only_writes_the_transcript(self):
        immich = FakeVideoImmich({1: [video("v1")]})
        self.assertEqual(1, self.worker(immich).run_batch())
        item = self.store.get("v1", {MAMA})
        self.assertNotIn("summary", item)
        self.assertNotIn("description", item)
        self.assertEqual({"v1": SPEECH}, immich.written)

    def test_write_back_can_be_turned_off(self):
        immich = FakeVideoImmich({1: [video("v1")]})
        self.worker(immich, write_immich_description=False).run_batch()
        self.assertEqual({}, immich.written)

    def test_missing_asset_update_permission_keeps_the_result(self):
        immich = FakeVideoImmich({1: [video("v1"), video("v2")]}, update_error=http_error(403))
        w = self.worker(immich)
        with self.assertLogs("video_ai", "WARNING") as logs:
            self.assertEqual(2, w.run_batch())
        self.assertEqual(1, sum("asset.update" in line for line in logs.output))  # warned once
        self.assertEqual(1, len(w.permissions.problems()))
        self.assertIn("asset.update", w.permissions.problems()[0])
        self.assertIsNotNone(self.store.get("v1", {MAMA}))
        self.assertEqual(0, self.store.dashboard_stats()["written_to_immich"])
        immich.update_error = None  # permission added: the dashboard line goes away
        self.store.forget("v1")
        w.run_batch()
        self.assertEqual([], w.permissions.problems())

    def test_video_without_audio_is_described_from_frames(self):
        transcriber, describer = FakeTranscriber(), FakeDescriber()
        immich = FakeVideoImmich({1: [video("silent-1")]})
        w = self.worker(immich, transcriber=transcriber, describer=describer, language="pl")
        self.assertEqual(1, w.run_batch())
        item = self.store.get("silent-1", {MAMA})
        self.assertEqual(("no_audio", ""), (item["status"], item["transcript"]))
        self.assertEqual({"silent-1": "Ola na rowerze\n\nOla jedzie na rowerze i woła babcię."}, immich.written)
        self.assertEqual([], transcriber.pieces)
        self.assertEqual([(3, "", "pl")], describer.calls)

    def test_too_long_videos_are_skipped_before_download(self):
        immich = FakeVideoImmich({1: [video("v1", duration="0:20:00.000000")]})
        transcriber = FakeTranscriber()
        self.assertEqual(1, self.worker(immich, transcriber=transcriber).run_batch())
        self.assertEqual("too_long", self.store.get("v1", {MAMA})["status"])
        self.assertEqual([], immich.downloaded)
        self.assertEqual([], transcriber.pieces)

    def test_immich_v3_millisecond_durations_are_parsed_as_seconds(self):
        immich = FakeVideoImmich({1: [video("short-ms", duration=19669), video("long-ms", duration=700_000)]})
        self.assertEqual(2, self.worker(immich, batch_size=2).run_batch())
        self.assertEqual("done", self.store.get("short-ms", {MAMA})["status"])
        long_item = self.store.get("long-ms", {MAMA})
        self.assertEqual("too_long", long_item["status"])
        self.assertEqual(700.0, long_item["duration_sec"])
        self.assertEqual(["short-ms"], immich.downloaded)

    def test_broken_video_is_skipped_after_max_attempts(self):
        w = self.worker(FakeVideoImmich({1: [video("broken-1"), video("v2")]}), batch_size=1)
        for _ in range(MAX_ATTEMPTS):
            self.assertEqual(0, w.run_batch())
        self.assertIn("ffprobe failed", w.last_error)
        self.assertEqual(1, w.run_batch())  # moves on to v2
        self.assertIsNotNone(self.store.get("v2", {MAMA}))

    def test_unreadable_playback_falls_back_to_the_original(self):
        immich = FakeVideoImmich({1: [video("broken-1")]}, originals={"broken-1": "v1"})
        self.assertEqual(1, self.worker(immich).run_batch())
        self.assertEqual("done", self.store.get("broken-1", {MAMA})["status"])
        self.assertEqual(["broken-1", "broken-1 (original)"], immich.downloaded)

    def test_transcription_timeout_counts_against_the_video(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}),
                        transcriber=FakeTranscriber(TranscribeTimeout("no transcript within 120 s")))
        self.assertEqual(0, w.run_batch())
        self.assertEqual([("v1", 1)], self.failures())

    def test_ollama_down_does_not_blame_the_video(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}),
                        transcriber=FakeTranscriber(requests.ConnectionError("refused")))
        self.assertEqual(0, w.run_batch())
        self.assertIn("refused", w.last_error)
        self.assertEqual([], self.failures())

    def test_missing_speech_model_does_not_blame_the_video(self):
        w = self.worker(FakeVideoImmich({1: [video("v1")]}),
                        transcriber=FakeTranscriber(TranscriberUnavailable("gemma4:e4b: model not found")))
        self.assertEqual(0, w.run_batch())
        self.assertIn("model not found", w.last_error)
        self.assertEqual([], self.failures())

    def test_failed_description_keeps_the_transcript(self):
        immich = FakeVideoImmich({1: [video("v1")]})
        w = self.worker(immich, describer=FakeDescriber(ValueError("invalid JSON")))
        self.assertEqual(1, w.run_batch())
        item = self.store.get("v1", {MAMA})
        self.assertEqual("done", item["status"])
        self.assertEqual(SPEECH, item["transcript"])
        self.assertEqual({"v1": SPEECH}, immich.written)  # the transcript fallback still reaches Immich

    def test_member_library_only_takes_their_videos(self):
        immich = FakeVideoImmich({1: [video("m1", MAMA), video("t1", TATA)]})
        lib = SimpleNamespace(key=MAMA, immich=immich, user_id=MAMA, name="Mama")
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://localhost:11434")
        w = VideoAiWorker(config, self.store, lambda: [lib], FakeTranscriber(), media=self.media,
                          resolve=no_dns, media_available=lambda: True)
        self.assertEqual(1, w.run_batch())
        self.assertEqual(["m1"], immich.downloaded)

    def test_partner_video_seen_by_the_server_key_is_written_with_the_owners_key(self):
        # The server key may read a partner's video but Immich answers 400 to its update.
        refused = requests.HTTPError("400 Client Error: Bad Request")
        server_immich = FakeVideoImmich({1: [video("t1", TATA)]}, update_error=refused)
        tata_immich = FakeVideoImmich()
        server = SimpleNamespace(key="server", immich=server_immich, user_id=None, name="server")
        tata = SimpleNamespace(key=TATA, immich=tata_immich, user_id=TATA, name="Tata")
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://localhost:11434")
        w = VideoAiWorker(config, self.store, lambda: [server, tata], FakeTranscriber(), media=self.media,
                          resolve=no_dns, media_available=lambda: True)
        self.assertEqual(1, w.run_batch())
        self.assertEqual({"t1": SPEECH}, tata_immich.written)
        self.assertEqual({}, server_immich.written)
        self.assertEqual(1, self.store.dashboard_stats()["written_to_immich"])

    def test_corrupted_partner_video_is_tagged_with_the_owners_key(self):
        def library(key, user_id, immich):
            tagged = []
            tagger = SimpleNamespace(apply=lambda asset_id, tags: tagged.append((asset_id, tags)))
            return SimpleNamespace(key=key, immich=immich, user_id=user_id, name=key, tagger=tagger, tagged=tagged)

        server = library("server", None, FakeVideoImmich({1: [video("broken1", TATA)]}))
        tata = library("tata", TATA, FakeVideoImmich())
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://localhost:11434")
        w = VideoAiWorker(config, self.store, lambda: [server, tata], FakeTranscriber(), media=self.media,
                          resolve=no_dns, media_available=lambda: True)
        for _ in range(2 * MAX_ATTEMPTS):  # the libraries take turns
            w.run_batch()
        self.assertEqual([("broken1", ["ai/cleanup/low-quality"])], tata.tagged)
        self.assertEqual([], server.tagged)

    def test_own_video_without_a_member_key_stays_with_the_library_that_found_it(self):
        immich = FakeVideoImmich({1: [video("m1", MAMA)]})
        server = SimpleNamespace(key="server", immich=immich, user_id=None, name="server")
        tata = SimpleNamespace(key=TATA, immich=FakeVideoImmich(), user_id=TATA, name="Tata")
        self.assertIs(server, owner_library(server, MAMA, [server, tata]))
        self.assertIs(tata, owner_library(server, TATA, [server, tata]))
        self.assertIs(server, owner_library(server, TATA, None))


class FakeResponse:
    def __init__(self, status=200, body=None):
        self.status_code = status
        self.body = body or {}
        self.text = str(body)

    def json(self):
        return self.body

    def raise_for_status(self):
        if self.status_code >= 400:
            raise http_error(self.status_code)


class TranscriberTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.wav = os.path.join(self.tmp.name, "a.wav")
        write_wav(self.wav, 1)

    def tearDown(self):
        self.tmp.cleanup()

    def client(self, answer):
        sent = {}

        class Session:
            def post(self, url, files, data, timeout):
                sent.update(url=url, data=data, name=files["file"][0], timeout=timeout)
                if isinstance(answer, Exception):
                    raise answer
                return answer

        t = Transcriber("http://host.docker.internal:11434/", "gemma4:e4b", language="pl", timeout=60)
        t.session = Session()
        return t, sent

    def test_posts_wav_to_ollama_openai_transcriptions(self):
        t, sent = self.client(FakeResponse(body={"text": " Cześć   babciu! "}))
        self.assertEqual("Cześć babciu!", t.transcribe(self.wav))
        self.assertEqual("http://host.docker.internal:11434/v1/audio/transcriptions", sent["url"])
        self.assertEqual({"model": "gemma4:e4b", "response_format": "json", "temperature": "0", "language": "pl"},
                         sent["data"])
        self.assertEqual((10, 60), sent["timeout"])

    def test_model_without_audio_or_missing_is_a_setup_problem(self):
        no_audio = FakeResponse(400, {"error": {"message": '"gemma4:31b" does not support audio input'}})
        missing = FakeResponse(404, {"error": {"message": 'model "gemma4:e4b" not found, try pulling it first'}})
        for answer in (no_audio, missing):
            with self.subTest(status=answer.status_code), self.assertRaises(TranscriberUnavailable):
                self.client(answer)[0].transcribe(self.wav)

    def test_other_errors_and_timeouts(self):
        with self.assertRaises(requests.HTTPError):
            self.client(FakeResponse(500, {"error": "boom"}))[0].transcribe(self.wav)
        with self.assertRaises(TranscribeTimeout):
            self.client(requests.ReadTimeout("slow"))[0].transcribe(self.wav)


class VideoDescriberTest(unittest.TestCase):
    def test_sends_keyframes_transcript_and_schema_to_ollama(self):
        sent = {}

        class Session:
            def post(self, url, json, timeout):
                sent.update(url=url, body=json)
                return FakeResponse(
                    body={"message": {"content": '{"summary": " Ola  na rowerze ", "description": "Jedzie.", '
                                                 '"has_face": false, "quality": 5, "interest": 4, "is_best": true}'}}
                )

        describer = VideoDescriber("http://ollama:11434/", "gemma4:31b-mlx")
        describer.session = Session()
        answer = describer.describe([b"\xff\xd8a", b"\xff\xd8b"], "Cześć babciu!", "pl")
        self.assertEqual(
            {"summary": "Ola na rowerze", "description": "Jedzie.", "has_face": False,
             "quality": 5, "interest": 4, "is_best": True},
            answer,
        )
        self.assertEqual("http://ollama:11434/api/chat", sent["url"])
        body = sent["body"]
        self.assertEqual(("gemma4:31b-mlx", False, False), (body["model"], body["stream"], body["think"]))
        self.assertEqual(
            ["summary", "description", "has_face", "quality", "interest", "is_best"],
            body["format"]["required"],
        )
        message = body["messages"][0]
        self.assertEqual(2, len(message["images"]))
        self.assertIn("Write in Polish.", message["content"])
        self.assertIn("Cześć babciu!", message["content"])

    def test_no_frames_and_no_speech(self):
        sent = {}

        class Session:
            def post(self, url, json, timeout):
                sent.update(json)
                raise requests.ConnectionError("down")

        describer = VideoDescriber("http://ollama:11434", "m")
        describer.session = Session()
        with self.assertRaises(requests.ConnectionError):
            describer.describe([], "", "")
        self.assertNotIn("images", sent["messages"][0])
        self.assertIn("(no speech)", sent["messages"][0]["content"])


@unittest.skipUnless(MediaTools.available(), "ffmpeg is not installed")
class RealFfmpegTest(unittest.TestCase):
    """The real ffmpeg/ffprobe commands on tiny generated clips (with and without sound)."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.media = MediaTools()

    def tearDown(self):
        self.tmp.cleanup()

    def clip(self, name, audio=None):
        path = os.path.join(self.tmp.name, name)
        cmd = ["ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=10:duration=3"]
        if audio:
            cmd += ["-f", "lavfi", "-i", audio, "-shortest"]
        cmd += ["-pix_fmt", "yuv420p", path]
        subprocess.run(cmd, check=True, capture_output=True)
        return path

    def test_probe_extract_silences_and_keyframes(self):
        # A tone, one second of silence in the middle, then the tone again.
        path = self.clip("with_audio.mp4", "aevalsrc='if(between(t,1,2),0,0.5*sin(440*2*PI*t))':s=44100:d=3")
        info = self.media.probe(path)
        self.assertTrue(info["has_audio"])
        self.assertAlmostEqual(3.0, info["duration"], delta=0.3)
        wav = os.path.join(self.tmp.name, "a.wav")
        self.media.extract_audio(path, wav)
        with closing(wave.open(wav, "rb")) as w:
            self.assertEqual((1, 16000), (w.getnchannels(), w.getframerate()))
        silences = self.media.silences(wav)
        self.assertEqual(1, len(silences))
        self.assertAlmostEqual(1.0, silences[0][0], delta=0.15)
        self.assertAlmostEqual(2.0, silences[0][1], delta=0.15)
        frames = self.media.keyframes(path, info["duration"])
        self.assertEqual(3, len(frames))
        self.assertTrue(all(f.startswith(b"\xff\xd8") for f in frames))

    def test_video_without_audio_stream(self):
        info = self.media.probe(self.clip("silent.mp4"))
        self.assertEqual((False, True), (info["has_audio"], info["has_video"]))

    def test_unreadable_file_raises_media_error(self):
        path = os.path.join(self.tmp.name, "junk.mp4")
        with open(path, "wb") as f:
            f.write(b"not a video")
        with self.assertRaises(MediaError):
            self.media.probe(path)


class EndpointsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))
        self.store.save("mama-v", MAMA, "done", language="pl", transcript="Cześć",
                        segments=[{"start": 0.0, "end": 1.0, "text": "Cześć"}])
        self.store.save("tata-v", TATA, "no_audio")
        self.store.record_failure("mama-broken", MAMA, "boom")
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://host.docker.internal:11434",
                               ollama_url="http://host.docker.internal:11434", ollama_model="m")
        self.worker = VideoAiWorker(config, self.store, lambda: [], FakeTranscriber(), FakeDescriber(),
                                    resolve=no_dns, media_available=lambda: True)
        self.worker.check()

    def tearDown(self):
        self.tmp.cleanup()

    def client(self, token="mama-token", worker=True):
        cfg = frame.Config(immich_url="http://immich", immich_api_key="k",
                           preview_path=os.path.join(self.tmp.name, "p.png"))
        controller = FrameController(cfg, min_interval=0, display=lambda _: None, prepare=lambda a: a)
        slideshow = Slideshow(SettingsStore(os.path.join(self.tmp.name, "s.json")), Picker(FakeImmich()),
                              controller.try_show)
        # Tata shares his library with Mama (Immich partner).
        partners = {"Bearer mama-token": {TATA}}
        c = create_app(controller, slideshow, FakeImmich(), auth=Authenticator(lambda t: USERS.get(t)),
                       partner_lookup=lambda h: partners.get(h, set()), video_ai=self.store,
                       video_ai_worker=self.worker if worker else None).test_client()
        c.environ_base["HTTP_AUTHORIZATION"] = f"Bearer {token}"
        return c

    def test_requires_login(self):
        c = self.client()
        del c.environ_base["HTTP_AUTHORIZATION"]
        self.assertEqual(401, c.get("/video-insights/status").status_code)

    def test_status(self):
        body = self.client().get("/video-insights/status").get_json()
        self.assertEqual({"enabled": True, "transcription_configured": True, "ollama_configured": True,
                          "problem": None, "running": False, "analyzed_count": 1, "failed_count": 0}, body)
        off = self.client(worker=False).get("/video-insights/status").get_json()
        self.assertFalse(off["enabled"])
        self.assertFalse(off["transcription_configured"])

    def test_batch_returns_own_and_partners_videos_only(self):
        items = self.client().post("/video-insights/batch", json={"asset_ids": ["mama-v", "tata-v", "nope"]}) \
            .get_json()["items"]
        self.assertEqual({"mama-v", "tata-v"}, set(items))
        self.assertEqual([{"start": 0.0, "end": 1.0, "text": "Cześć"}], items["mama-v"]["segments"])
        stranger = self.client("obcy-token").post("/video-insights/batch", json={"asset_ids": ["mama-v"]})
        self.assertEqual({}, stranger.get_json()["items"])

    def test_batch_validation(self):
        c = self.client()
        self.assertEqual(400, c.post("/video-insights/batch", json={"asset_ids": "mama-v"}).status_code)
        self.assertEqual(400, c.post("/video-insights/batch", json={"asset_ids": ["x"] * 201}).status_code)
        self.assertEqual(400, c.post("/video-insights/batch", data="nope").status_code)

    def test_single_insight(self):
        self.assertEqual("Cześć", self.client().get("/video-insights/mama-v").get_json()["transcript"])
        self.assertEqual(404, self.client("tata-token").get("/video-insights/mama-v").status_code)
        self.assertEqual(404, self.client().get("/video-insights/unknown").status_code)

    def test_retry_only_own_videos(self):
        self.assertEqual(404, self.client("tata-token").post("/video-insights/mama-broken/retry").status_code)
        self.assertEqual(404, self.client().post("/video-insights/tata-v/retry").status_code)
        self.assertEqual({"status": "queued"}, self.client().post("/video-insights/mama-broken/retry").get_json())
        self.assertIsNone(self.store.owner_of("mama-broken"))
        self.assertEqual(200, self.client().post("/video-insights/mama-v/retry").status_code)
        self.assertEqual(404, self.client().get("/video-insights/mama-v").status_code)


class BestVideoScoringTest(unittest.TestCase):
    def test_best_gate_enforces_scores_flag_and_min_duration(self):
        from video_ai import BEST_VIDEO_TAG, is_best_video

        self.assertTrue(is_best_video(5, 4, True, 8.0))
        self.assertTrue(is_best_video(4, 4, True, 2.0))
        self.assertTrue(is_best_video(5, 5, True, None))
        self.assertFalse(is_best_video(5, 5, False, 8.0))
        self.assertFalse(is_best_video(3, 5, True, 8.0))
        self.assertFalse(is_best_video(5, 3, True, 8.0))
        self.assertFalse(is_best_video(5, 5, True, 1.5))
        self.assertEqual("ai/best/video", BEST_VIDEO_TAG)

    def test_worker_tags_best_video_and_removes_tag_when_not_best(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        store = VideoAiStore(os.path.join(tmp.name, "video_ai.db"))
        answers = iter([
            {"summary": "Urodziny", "description": "Tort i świeczki.", "has_face": False,
             "quality": 5, "interest": 5, "is_best": True},
            {"summary": "Kieszeń", "description": "Ciemno.", "has_face": False,
             "quality": 2, "interest": 1, "is_best": False},
        ])

        class StubDescriber:
            model = "gemma4:31b-mlx"

            def describe(self, frames, transcript, language):
                return next(answers)

        class StubTagger:
            def __init__(self):
                self.applied = []
                self.removed = []

            def apply(self, asset_id, tags):
                self.applied.append((asset_id, list(tags)))

            def remove_named(self, asset_id, tags):
                self.removed.append((asset_id, list(tags)))

        immich = FakeVideoImmich({1: [
            {"id": "v-good", "ownerId": "u1", "duration": "0:00:08.000"},
            {"id": "v-meh", "ownerId": "u1", "duration": "0:00:08.000"},
        ]})
        tagger = StubTagger()
        lib = SimpleNamespace(key="server", immich=immich, user_id="u1", name="server", tagger=tagger)
        worker = VideoAiWorker(
            VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://whisper:8000",
                          ollama_url="http://ollama:11434", ollama_model="gemma4:31b-mlx"),
            store,
            lambda: [lib],
            FakeTranscriber(),
            describer=StubDescriber(),
            media=FakeMedia(seconds=8.0),
            now=lambda: datetime(2026, 12, 4, 2, 0),
            resolve=no_dns,
            media_available=lambda: True,
        )
        self.assertEqual(2, worker.run_batch())
        self.assertEqual([("v-good", ["ai/best/video"])], tagger.applied)
        self.assertEqual([("v-meh", ["ai/best/video"])], tagger.removed)
        good = store.get("v-good", {"u1"})
        meh = store.get("v-meh", {"u1"})
        self.assertEqual((5, 5, True), (good["quality"], good["interest"], good["is_best"]))
        self.assertEqual((2, 1, False), (meh["quality"], meh["interest"], meh["is_best"]))
        self.assertEqual(1, store.dashboard_stats()["best"])


if __name__ == "__main__":
    unittest.main()
