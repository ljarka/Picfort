"""Tests for fetching release mappings and retracing stored crash reports (T-149, ADR 0021)."""

import io
import os
import shutil
import sqlite3
import tempfile
import unittest
import urllib.error
from contextlib import closing

from crash_mappings import RETRY_AFTER_SECONDS, CrashRetracer, MappingCache
from crashes import CrashStore
from test_crash_retrace import MAP_ID, MAPPING
from test_crashes import MAMA, MutableClock, sample_report

AT = f"r8-map-id-{MAP_ID}"
# The same bug in a later release: other obfuscated names, another map id.
MAP_ID_2 = "fedcba9876543210" * 4
MAPPING_2 = (MAPPING.replace(MAP_ID, MAP_ID_2)
             .replace("com.github.ljarka.picfort.ui.init.SetupScreenKt -> a:", "com.github.ljarka.picfort.ui.init.SetupScreenKt -> zq:")
             .replace("1:3:void SetupScreen(kotlin.jvm.functions.Function0):60:62 -> a",
                      "1:3:void SetupScreen(kotlin.jvm.functions.Function0):70:72 -> k"))


def release_report(map_id=MAP_ID, cls="a", meth="a", version="v1.0.0", **overrides):
    return sample_report(
        app_version=version,
        exception="java.lang.IllegalStateException",
        frames=[f"{cls}.{meth}(r8-map-id-{map_id}:2)", "android.view.View.performClick(View.java:7)"],
        causes=[],
        **overrides,
    )


class FakeGitHub:
    """`urlopen` stand-in: {url: bytes | Exception}; records the URLs asked for."""

    def __init__(self, files=None):
        self.files = files or {}
        self.calls = []

    def __call__(self, url, timeout=None):
        self.calls.append(url)
        found = self.files.get(url)
        if found is None:
            raise urllib.error.HTTPError(url, 404, "Not Found", {}, None)
        if isinstance(found, Exception):
            raise found
        return io.BytesIO(found)


def url(tag):
    return f"https://example.test/{tag}/mapping.txt"


class Clock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now


class CrashRetracerTests(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.store = CrashStore(os.path.join(self.dir, "crashes.db"), clock=MutableClock())
        self.github = FakeGitHub({
            url("v1.0.0"): MAPPING.encode(),
            url("v1.1.0"): MAPPING_2.encode(),
        })
        self.clock = Clock()
        self.cache = MappingCache(os.path.join(self.dir, "maps"), "https://example.test/{tag}/mapping.txt",
                                  max_files=2, opener=self.github, clock=self.clock)
        self.retracer = CrashRetracer(self.store, self.cache)

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def statuses(self):
        with closing(self.store.connect()) as conn:
            return [r[0] for r in conn.execute("SELECT retrace_status FROM crash_reports ORDER BY id")]

    def test_release_report_is_decoded_and_grouped_by_readable_signature(self):
        self.store.add_batch(MAMA, [release_report()])
        self.assertEqual(["pending"], self.statuses())
        self.assertEqual(1, self.retracer.run_once())
        self.assertEqual(["ok"], self.statuses())
        group = self.store.dashboard_groups()[0]
        self.assertEqual(
            "java.lang.IllegalStateException @ com.github.ljarka.picfort.ui.init.SetupScreenKt.SetupScreen(SetupScreen.kt)",
            group["signature"],
        )
        self.assertEqual("com.github.ljarka.picfort.ui.init.SetupScreenKt.SetupScreen(SetupScreen.kt:61)",
                         group["latest_frames"][0])
        self.assertEqual({"exception": "java.lang.IllegalStateException", "app_version": "v1.0.0",
                          "device": "Google Pixel 9", "time": "2026-11-29T09:59:00Z", "retrace": "ok"},
                         group["latest"])
        self.assertIsNone(self.retracer.last_error)

    def test_same_bug_from_two_releases_is_one_group(self):
        self.store.add_batch(MAMA, [release_report(), release_report(MAP_ID_2, cls="zq", meth="k", version="v1.1.0")])
        self.assertEqual(2, self.retracer.run_once())
        groups = self.store.dashboard_groups()
        self.assertEqual(1, len(groups))
        self.assertEqual(2, groups[0]["count"])
        self.assertEqual(["v1.0.0", "v1.1.0"], groups[0]["app_versions"])
        self.assertTrue(groups[0]["latest_frames"][0].endswith("(SetupScreen.kt:71)"))

    def test_mapping_is_downloaded_once_and_kept_gzipped(self):
        self.store.add_batch(MAMA, [release_report()])
        self.retracer.run_once()
        self.store.add_batch(MAMA, [release_report()])
        self.retracer.run_once()
        self.assertEqual([url("v1.0.0")], self.github.calls)
        self.assertEqual([f"{MAP_ID}.txt.gz"], os.listdir(self.cache.directory))

    def test_only_the_newest_mappings_are_kept(self):
        self.cache.max_files = 1
        self.store.add_batch(MAMA, [release_report()])
        self.retracer.run_once()
        self.store.add_batch(MAMA, [release_report(MAP_ID_2, cls="zq", meth="k", version="v1.1.0")])
        self.retracer.run_once()
        self.assertEqual([f"{MAP_ID_2}.txt.gz"], os.listdir(self.cache.directory))

    def test_debug_build_needs_no_mapping(self):
        self.store.add_batch(MAMA, [sample_report()])
        self.assertEqual(1, self.retracer.run_once())
        self.assertEqual(["plain"], self.statuses())
        self.assertEqual([], self.github.calls)
        self.assertEqual("plain", self.store.dashboard_groups()[0]["latest"]["retrace"])

    def test_no_release_or_another_build_stays_obfuscated_for_good(self):
        other = "1111111111111111" * 4
        self.store.add_batch(MAMA, [
            release_report(version="v9.9.9"),  # no such release: 404
            release_report(map_id=other),  # v1.0.0's mapping has another id: a local build
            release_report(map_id="2222222222222222" * 4, version="dev"),  # never a release
        ])
        self.assertEqual(3, self.retracer.run_once())
        self.assertEqual(["no_mapping"] * 3, self.statuses())
        self.assertEqual([url("v9.9.9"), url("v1.0.0")], self.github.calls)
        self.assertFalse(os.path.exists(self.cache.path(other)))
        self.assertEqual(0, self.retracer.run_once())  # settled: not asked again
        self.assertEqual(2, len(self.github.calls))
        self.assertTrue(self.store.dashboard_groups()[0]["latest_frames"][0].startswith("a.a(r8-map-id-"))

    def test_network_error_is_retried_later(self):
        self.github.files[url("v1.0.0")] = urllib.error.URLError("offline")
        self.store.add_batch(MAMA, [release_report()])
        self.assertEqual(0, self.retracer.run_once())
        self.assertEqual(["pending"], self.statuses())
        self.assertIn("offline", self.retracer.last_error)
        self.retracer.run_once()
        self.assertEqual(1, len(self.github.calls))  # backing off
        self.github.files[url("v1.0.0")] = MAPPING.encode()
        self.clock.now += RETRY_AFTER_SECONDS + 1
        self.assertEqual(1, self.retracer.run_once())
        self.assertEqual(["ok"], self.statuses())
        self.assertIsNone(self.retracer.last_error)

    def test_downloads_off_when_url_is_empty(self):
        cache = MappingCache(os.path.join(self.dir, "maps"), "", opener=self.github)
        self.assertFalse(cache.enabled)
        self.store.add_batch(MAMA, [release_report()])
        CrashRetracer(self.store, cache).run_once()
        self.assertEqual(["no_mapping"], self.statuses())
        self.assertEqual([], self.github.calls)

    def test_reports_from_schema_v1_are_retraced_after_migration(self):
        db = os.path.join(self.dir, "old.db")
        with closing(sqlite3.connect(db)) as conn:
            conn.executescript("""
            CREATE TABLE crash_reports (
              id INTEGER PRIMARY KEY AUTOINCREMENT, received_at TEXT NOT NULL, user_id TEXT NOT NULL,
              kind TEXT NOT NULL, signature TEXT NOT NULL, app_version TEXT NOT NULL,
              version_code INTEGER NOT NULL, android TEXT NOT NULL, device TEXT NOT NULL, report TEXT NOT NULL
            );
            PRAGMA user_version = 1;
            """)
            conn.execute(
                "INSERT INTO crash_reports (received_at, user_id, kind, signature, app_version, version_code,"
                " android, device, report) VALUES ('2026-12-19T10:00:00Z', ?, 'crash', ?, 'v1.0.0', 10, '15', 'Pixel', ?)",
                (MAMA, f"java.lang.IllegalStateException @ a.a({AT}:2)",
                 __import__("json").dumps(release_report())),
            )
            conn.commit()
        store = CrashStore(db)
        self.assertIsNone(store.migration_error)
        self.assertEqual(1, CrashRetracer(store, self.cache).run_once())
        self.assertTrue(store.dashboard_groups()[0]["signature"].endswith("SetupScreen(SetupScreen.kt)"))


if __name__ == "__main__":
    unittest.main()
