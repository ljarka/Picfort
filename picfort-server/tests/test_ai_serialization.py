"""Photo AI and video AI share one Ollama: staggered starts and one batch at a time (T-130)."""

import os
import tempfile
import threading
import time
import unittest
from datetime import datetime
from types import SimpleNamespace

from photo_ai import ImmichTagger, PhotoAiConfig, PhotoAiStore, PhotoAiWorker
from test_photo_ai import FakeImmichForAi
from test_video_ai import MAMA, FakeMedia, FakeTranscriber, FakeVideoImmich, no_dns, video
from video_ai import VideoAiConfig, VideoAiStore, VideoAiWorker

INSIGHT = {"scene": "a girl on a bike", "category": "photo", "is_nature": False, "quality": 4,
           "issues": [], "frame_worthy": True, "cleanup_candidate": False, "cleanup_reason": ""}


def wait_for(condition, timeout=5.0):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if condition():
            return True
        time.sleep(0.02)
    return False


class BlockingAnalyzer:
    """Holds the photo batch inside the Ollama lock until released."""

    def __init__(self, release):
        self.release = release
        self.calls = 0

    def analyze(self, image_bytes):
        self.calls += 1
        self.release.wait(5)
        return INSIGHT


class BlockingTranscriber(FakeTranscriber):
    """Holds the video batch inside the Ollama lock until released."""

    def __init__(self, release):
        super().__init__()
        self.release = release

    def transcribe(self, wav_path):
        self.pieces.append(1.0)
        self.release.wait(5)
        return "Cześć babciu!"


class SharedOllamaTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.lock = threading.Lock()
        self.photo_store = PhotoAiStore(os.path.join(self.tmp.name, "photo_ai.db"))
        self.video_store = VideoAiStore(os.path.join(self.tmp.name, "video_ai.db"))

    def tearDown(self):
        self.tmp.cleanup()

    def photo_worker(self, analyzer):
        immich = FakeImmichForAi(pages={1: [{"id": "a1"}]})
        cfg = PhotoAiConfig(ollama_url="http://localhost:11434", ollama_model="m", batch_size=1)
        return PhotoAiWorker(cfg, self.photo_store, immich, analyzer, ImmichTagger(immich, enabled=False),
                             now=lambda: datetime(2026, 12, 5, 2, 0), ollama_lock=self.lock)

    def video_worker(self, transcriber, **cfg):
        immich = FakeVideoImmich({1: [video("v1")]})
        lib = SimpleNamespace(key="server", immich=immich, user_id=None, name="server")
        config = VideoAiConfig(transcribe_model="gemma4:e4b", transcribe_url="http://localhost:11434", **cfg)
        return VideoAiWorker(config, self.video_store, lambda: [lib], transcriber, media=FakeMedia(),
                             now=lambda: datetime(2026, 12, 5, 2, 0), resolve=no_dns,
                             media_available=lambda: True, ollama_lock=self.lock)

    def test_video_batch_waits_while_photo_ai_holds_ollama(self):
        release = threading.Event()
        analyzer = BlockingAnalyzer(release)
        transcriber = FakeTranscriber()
        photo, video_ai = self.photo_worker(analyzer), self.video_worker(transcriber)
        results = {}
        photo_thread = threading.Thread(target=lambda: results.update(photo=photo.run_batch()))
        photo_thread.start()
        self.assertTrue(wait_for(lambda: analyzer.calls == 1))
        video_thread = threading.Thread(target=lambda: results.update(video=video_ai.run_batch()))
        video_thread.start()
        time.sleep(0.3)
        self.assertEqual([], transcriber.pieces)  # video waits, Ollama is busy with the photo
        self.assertIsNone(self.video_store.get("v1", {MAMA}))
        release.set()
        photo_thread.join(5)
        video_thread.join(5)
        self.assertEqual(1, results["photo"])
        self.assertEqual(1, results["video"])

    def test_photo_batch_waits_while_video_ai_holds_ollama(self):
        release = threading.Event()
        analyzer = BlockingAnalyzer(release)
        transcriber = BlockingTranscriber(release)
        photo, video_ai = self.photo_worker(analyzer), self.video_worker(transcriber)
        video_thread = threading.Thread(target=video_ai.run_batch)
        video_thread.start()
        self.assertTrue(wait_for(lambda: len(transcriber.pieces) == 1))
        photo_thread = threading.Thread(target=photo.run_batch)
        photo_thread.start()
        time.sleep(0.3)
        self.assertEqual(0, analyzer.calls)  # photo waits, Ollama is busy with the video
        release.set()
        video_thread.join(5)
        photo_thread.join(5)
        self.assertEqual(1, analyzer.calls)

    def test_video_start_is_staggered_after_boot(self):
        transcriber = FakeTranscriber()
        late = self.video_worker(transcriber, start_delay_minutes=60)
        late.start()
        time.sleep(0.3)
        self.assertEqual([], transcriber.pieces)  # first batch not due for an hour
        late.stop()
        prompt = self.video_worker(FakeTranscriber(), start_delay_minutes=0)
        prompt.start()
        self.assertTrue(wait_for(lambda: prompt.store.get("v1", {MAMA}) is not None))
        prompt.stop()


if __name__ == "__main__":
    unittest.main()