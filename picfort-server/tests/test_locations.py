import os
import shutil
import tempfile
import unittest
from pathlib import Path

from helpers import FakeImmich
from test_wall import MAMA, TATA, FakeImmichAuth

import frame
from app import FrameController, create_app
from auth import Authenticator
from locations import LocationStore
from slideshow import Picker, SettingsStore, Slideshow

NOW = "2026-11-10T12:00:00Z"


class LocationsApiTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        self.now = NOW
        self.db = os.path.join(self.dir, "locations.db")
        self.store = LocationStore(self.db, clock=lambda: self.now)
        self.client = self.make_client()
        self.client.environ_base["HTTP_AUTHORIZATION"] = "Bearer mama-token"

    def make_client(self, api_key=""):
        cfg = frame.Config(immich_url="http://immich", immich_api_key="k",
                           preview_path=os.path.join(self.dir, "p.png"))
        controller = FrameController(cfg, min_interval=30, display=lambda img: None, prepare=lambda a: a)
        slideshow = Slideshow(SettingsStore(os.path.join(self.dir, "s.json")), Picker(FakeImmich()),
                              controller.try_show)
        return create_app(controller, slideshow, FakeImmich(), auth=Authenticator(FakeImmichAuth()),
                          api_key=api_key, locations=self.store).test_client()

    def put(self, token="mama-token", expect=204, **fields):
        body = {"lat": 10.5, "lon": 20.25, "accuracy_m": 15, "recorded_at": NOW, **fields}
        r = self.client.put("/locations/me", json=body, headers={"Authorization": f"Bearer {token}"})
        self.assertEqual(expect, r.status_code, r.get_data(as_text=True))
        return r

    def locations(self):
        r = self.client.get("/locations")
        self.assertEqual(200, r.status_code)
        return r.get_json()["locations"]

    def test_everyone_sees_each_members_last_position(self):
        self.assertEqual([], self.locations())
        self.put()
        self.put(token="tata-token", lat=-1, lon=2, accuracy_m=None)
        self.assertEqual([
            {"user_id": MAMA, "lat": 10.5, "lon": 20.25, "accuracy_m": 15.0, "recorded_at": NOW},
            {"user_id": TATA, "lat": -1.0, "lon": 2.0, "accuracy_m": None, "recorded_at": NOW},
        ], self.locations())

    def test_a_new_position_replaces_the_old_one(self):
        self.put(recorded_at="2026-11-10T11:00:00Z")
        self.put(lat=11)
        self.assertEqual([11.0], [p["lat"] for p in self.locations()])

    def test_an_older_position_is_ignored(self):
        self.put(lat=11)
        self.put(lat=12, recorded_at="2026-11-10T11:59:59Z")
        self.assertEqual([11.0], [p["lat"] for p in self.locations()])

    def test_the_user_comes_from_the_token(self):
        self.put(user_id=TATA)
        self.assertEqual([MAMA], [p["user_id"] for p in self.locations()])

    def test_delete_removes_only_my_position(self):
        self.put()
        self.put(token="tata-token")
        for _ in range(2):  # also when there is nothing left to delete
            self.assertEqual(204, self.client.delete("/locations/me").status_code)
        self.assertEqual([TATA], [p["user_id"] for p in self.locations()])

    def test_recorded_at_is_kept_in_utc(self):
        self.put(recorded_at="2026-11-10T12:30:00.750+01:00")
        self.assertEqual("2026-11-10T11:30:00Z", self.locations()[0]["recorded_at"])

    def test_a_time_in_the_future_becomes_now(self):
        self.put(recorded_at="2026-11-10T15:00:00Z")
        self.assertEqual(NOW, self.locations()[0]["recorded_at"])
        self.now = "2026-11-10T12:15:00Z"  # so the next position is not taken for an older one
        self.put(lat=11, recorded_at=self.now)
        self.assertEqual(11.0, self.locations()[0]["lat"])

    def test_positions_expire_after_7_days(self):
        self.put()
        self.now = "2026-11-17T12:00:00Z"
        self.assertEqual(1, len(self.locations()))
        self.now = "2026-11-17T12:00:01Z"
        self.assertEqual([], self.locations())
        self.assertEqual({"locations": 0}, self.store.summary()["tables"])

    def test_a_write_deletes_expired_positions_too(self):
        self.put()
        self.now = "2026-11-20T12:00:00Z"
        self.put(token="tata-token", recorded_at=self.now)
        self.assertEqual({"locations": 1}, self.store.summary()["tables"])

    def test_wrong_values_are_refused_without_repeating_them(self):
        bad = [
            {"lat": 90.123456}, {"lat": -90.123456}, {"lat": None}, {"lat": "52.123456"}, {"lat": True},
            {"lat": float("nan")}, {"lon": 180.123456}, {"lon": float("inf")}, {"lon": 10 ** 400},
            {"accuracy_m": -1}, {"accuracy_m": "15"},
            {"recorded_at": None}, {"recorded_at": 5}, {"recorded_at": "yesterday"},
            {"recorded_at": "2026-11-10T12:00:00"}, {"recorded_at": "0001-01-01T00:00:00+10:00"},
        ]
        for fields in bad:
            with self.subTest(fields=list(fields)):
                self.assertNotIn("123456", self.put(expect=400, **fields).get_data(as_text=True))
        self.assertEqual(400, self.client.put("/locations/me", json=[1]).status_code)
        self.assertEqual([], self.locations())

    def test_a_token_is_needed(self):
        del self.client.environ_base["HTTP_AUTHORIZATION"]
        for call in (lambda: self.client.get("/locations"), lambda: self.client.put("/locations/me", json={}),
                     lambda: self.client.delete("/locations/me")):
            self.assertEqual(401, call().status_code)

    def test_the_server_key_is_needed_when_set(self):
        client = self.make_client(api_key="secret")
        headers = {"Authorization": "Bearer mama-token"}
        self.assertEqual(401, client.get("/locations", headers=headers).status_code)
        self.assertEqual(200, client.get("/locations", headers={**headers, "X-Picfort-Key": "secret"}).status_code)

    def test_answers_are_never_cached(self):
        self.assertIn("no-store", self.client.get("/locations").headers["Cache-Control"])

    def test_nothing_is_left_on_disk_or_in_the_log(self):
        def on_disk(marker):
            files = list(Path(self.dir).glob("locations.db*"))
            self.assertTrue(files)
            return any(marker in f.read_bytes() for f in files)

        old = "2026-11-10T11:11:11Z"
        with self.assertNoLogs(level="WARNING"):
            self.put(recorded_at=old)
            self.assertTrue(on_disk(old.encode()))
            self.put(lat=11)
            self.assertFalse(on_disk(old.encode()))
            self.client.delete("/locations/me")
        self.assertFalse(on_disk(NOW.encode()))
        self.assertFalse(on_disk(MAMA.encode()))


if __name__ == "__main__":
    unittest.main()
