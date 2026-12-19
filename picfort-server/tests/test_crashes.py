"""Tests for crash & ANR reporting (T-116, ADR 0021)."""

import os
import shutil
import tempfile
import unittest
from datetime import datetime, timedelta, timezone

import frame
from app import FrameController, create_app
from auth import Authenticator, User
from crashes import CrashStore, compute_signature
from helpers import FakeImmich
from slideshow import Picker, SettingsStore, Slideshow

MAMA = "11111111-1111-1111-1111-111111111111"
USERS = {"mama-token": User(MAMA, "Mama")}


class MutableClock:
    def __init__(self, start="2026-11-29T10:00:00Z"):
        self.now = datetime.strptime(start, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)

    def __call__(self):
        return self.now.strftime("%Y-%m-%dT%H:%M:%SZ")

    def advance_days(self, days: int):
        self.now += timedelta(days=days)

    def advance_seconds(self, seconds: int):
        self.now += timedelta(seconds=seconds)


def sample_report(**overrides):
    base = {
        "time": "2026-11-29T09:59:00Z",
        "app_version": "v1.4.0",
        "version_code": 140,
        "android": "15 (35)",
        "device": "Google Pixel 9",
        "kind": "crash",
        "thread": "main",
        "exception": "java.lang.IllegalStateException",
        "frames": [
            "android.os.Handler.dispatchMessage(Handler.java:107)",
            "com.github.ljarka.picfort.ui.CleanupScreen.onTrash(CleanupScreen.kt:84)",
        ],
        "causes": [
            {
                "exception": "java.io.IOException",
                "frames": ["com.github.ljarka.picfort.core.network.Client.call(Client.kt:42)"],
            }
        ],
    }
    base.update(overrides)
    return base


class CrashReportTests(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.clock = MutableClock()
        self.store = CrashStore(os.path.join(self.dir, "crashes.db"), clock=self.clock)

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def make_client(self, api_key="s3cret"):
        cfg = frame.Config(
            immich_url="http://immich",
            immich_api_key="k",
            preview_path=os.path.join(self.dir, "p.png"),
        )
        controller = FrameController(cfg, min_interval=0, display=lambda _: None, prepare=lambda a: a)
        slideshow = Slideshow(
            SettingsStore(os.path.join(self.dir, "s.json")),
            Picker(FakeImmich()),
            controller.try_show,
        )
        app = create_app(
            controller,
            slideshow,
            FakeImmich(),
            auth=Authenticator(lambda token: USERS.get(token)),
            api_key=api_key,
            crashes=self.store,
            data_dir=self.dir,
            crash_retracer=getattr(self, "retracer", None),
        )
        return app.test_client()

    def test_post_crashes_requires_immich_token_and_api_key(self):
        c = self.make_client(api_key="s3cret")
        # Missing API key -> 401 Picfort-Key
        r = c.post("/crashes", json={"reports": [sample_report()]})
        self.assertEqual(401, r.status_code)
        # With API key, missing Immich token -> 401 Bearer
        r = c.post("/crashes", json={"reports": [sample_report()]}, headers={"X-Picfort-Key": "s3cret"})
        self.assertEqual(401, r.status_code)
        # With both -> 201
        r = c.post(
            "/crashes",
            json={"reports": [sample_report()]},
            headers={"X-Picfort-Key": "s3cret", "Authorization": "Bearer mama-token"},
        )
        self.assertEqual(201, r.status_code)
        self.assertEqual({"accepted": 1}, r.get_json())

    def test_validation_rejects_messages_unknown_fields_and_oversized_batches(self):
        c = self.make_client(api_key="")
        headers = {"Authorization": "Bearer mama-token"}

        # Free-text message field rejected
        bad = sample_report(message="secret filename /sdcard/photo.jpg")
        self.assertEqual(400, c.post("/crashes", json={"reports": [bad]}, headers=headers).status_code)

        # Message inside cause rejected
        bad_cause = sample_report(causes=[{"exception": "java.io.IOException", "message": "oops", "frames": []}])
        self.assertEqual(400, c.post("/crashes", json={"reports": [bad_cause]}, headers=headers).status_code)

        # Exception string that looks like a message rejected
        bad_exc = sample_report(exception="java.lang.IllegalStateException: secret user text")
        self.assertEqual(400, c.post("/crashes", json={"reports": [bad_exc]}, headers=headers).status_code)

        # Invalid kind rejected
        bad_kind = sample_report(kind="warning")
        self.assertEqual(400, c.post("/crashes", json={"reports": [bad_kind]}, headers=headers).status_code)

        # More than 20 reports per call rejected
        too_many = [sample_report() for _ in range(21)]
        self.assertEqual(400, c.post("/crashes", json={"reports": too_many}, headers=headers).status_code)

        # Report > 64 KB rejected
        huge_frames = ["com.github.ljarka.picfort." + ("a" * 250) for _ in range(60)]
        huge_causes = [{"exception": "java.lang.RuntimeException", "frames": huge_frames} for _ in range(10)]
        self.assertEqual(
            400,
            c.post("/crashes", json={"reports": [sample_report(causes=huge_causes)]}, headers=headers).status_code,
        )

    def test_signature_prefers_first_picfort_frame_else_first_frame(self):
        r1 = sample_report()
        # Without the line number: one bug stays one group when its code moves (T-149).
        self.assertEqual(
            "java.lang.IllegalStateException @ com.github.ljarka.picfort.ui.CleanupScreen.onTrash(CleanupScreen.kt)",
            compute_signature(r1),
        )
        r2 = sample_report(
            exception="java.lang.OutOfMemoryError",
            frames=["android.graphics.Bitmap.nativeCreate(Native Method)"],
            causes=[],
        )
        self.assertEqual(
            "java.lang.OutOfMemoryError @ android.graphics.Bitmap.nativeCreate(Native Method)",
            compute_signature(r2),
        )

    def test_new_reports_wake_the_retracer(self):
        woken = []

        class Retracer:
            last_error = None

            def wake(self):
                woken.append(True)

        self.retracer = Retracer()
        c = self.make_client(api_key="s3cret")
        headers = {"X-Picfort-Key": "s3cret", "Authorization": "Bearer mama-token"}
        self.assertEqual(201, c.post("/crashes", json={"reports": [sample_report()]}, headers=headers).status_code)
        self.assertEqual([True], woken)
        c.post("/crashes", json={"reports": []}, headers=headers)
        self.assertEqual([True], woken)  # nothing stored, nothing to do

    def test_dashboard_groups_newest_first_and_hides_behind_key(self):
        c = self.make_client(api_key="s3cret")
        headers = {"X-Picfort-Key": "s3cret", "Authorization": "Bearer mama-token"}

        # First crash group
        c.post("/crashes", json={"reports": [sample_report(device="Pixel 8", app_version="v1.3.0")]}, headers=headers)
        self.clock.advance_seconds(30)
        # Second distinct crash group (ANR)
        anr = sample_report(
            kind="anr",
            exception="ANR",
            frames=["com.github.ljarka.picfort.MainActivity.onCreate(MainActivity.kt:12)"],
            causes=[],
        )
        c.post("/crashes", json={"reports": [anr]}, headers=headers)
        self.clock.advance_seconds(30)
        # Second occurrence of the first crash group -> now newest!
        c.post("/crashes", json={"reports": [sample_report(device="Pixel 9", app_version="v1.4.0")]}, headers=headers)

        # Open page holds no crash data
        page = c.get("/dashboard")
        self.assertEqual(200, page.status_code)
        self.assertNotIn(b"CleanupScreen", page.data)
        self.assertNotIn(b"Pixel 9", page.data)

        # Data requires key
        self.assertEqual(401, c.get("/dashboard/data").status_code)
        data = c.get("/dashboard/data", headers={"X-Picfort-Key": "s3cret"}).get_json()
        groups = data["crashes"]
        self.assertEqual(2, len(groups))
        self.assertEqual(2, groups[0]["count"])
        self.assertEqual("crash", groups[0]["kind"])
        self.assertEqual(["v1.3.0", "v1.4.0"], groups[0]["app_versions"])
        self.assertEqual(["Pixel 8", "Pixel 9"], groups[0]["devices"])
        self.assertIn("Caused by: java.io.IOException", groups[0]["latest_frames"])
        self.assertEqual(1, groups[1]["count"])
        self.assertEqual("anr", groups[1]["kind"])
        self.assertIn("crashes", data["stores"])

    def test_retention_drops_older_than_90_days_and_caps_at_500_rows(self):
        # Insert an old report, then advance 91 days and insert a new one
        self.store.add_batch(MAMA, [sample_report(exception="OldException")])
        self.clock.advance_days(91)
        self.store.add_batch(MAMA, [sample_report(exception="FreshException")])
        groups = self.store.dashboard_groups()
        self.assertEqual(1, len(groups))
        self.assertTrue(groups[0]["signature"].startswith("FreshException"))

        # Insert 520 reports -> store keeps at most 500
        for i in range(26):
            batch = [sample_report(exception=f"Exc{i}_{j}") for j in range(20)]
            self.clock.advance_seconds(1)
            self.store.add_batch(MAMA, batch)
        self.assertEqual(500, self.store.summary()["tables"]["crash_reports"])


if __name__ == "__main__":
    unittest.main()
