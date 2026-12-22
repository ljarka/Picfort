"""Places on Family Wall posts, which are also the notes on the family map (T-154)."""

import os
import shutil
import sqlite3
import tempfile
import unittest

from test_wall import MAMA, Clock, WallApiTest, image_bytes

from wall import MAX_PLACE_LENGTH, WallStore

TATA_HEADERS = {"Authorization": "Bearer tata-token"}


class WallPlacesTest(unittest.TestCase):
    setUp = WallApiTest.setUp
    post = WallApiTest.post

    def test_post_with_a_place(self):
        r = self.post(text="Lody!", lat="10.123456", lon="-20.5", place="  Rynek ")
        self.assertEqual(201, r.status_code, r.get_json())
        self.assertEqual({"lat": 10.123456, "lon": -20.5, "place": "Rynek"}, r.get_json()["location"])
        self.assertEqual(r.get_json(), self.client.get("/wall").get_json()[0])

    def test_place_without_a_name_and_at_zero(self):
        r = self.post(text="Statek", lat="0", lon="0")
        self.assertEqual({"lat": 0.0, "lon": 0.0, "place": None}, r.get_json()["location"])
        self.assertEqual(1, len(self.client.get("/wall/places").get_json()["items"]))

    def test_wrong_places_are_refused_and_leave_nothing_behind(self):
        wrong = [
            {"lat": "10"}, {"lon": "10"}, {"place": "Rynek"},
            {"lat": "91", "lon": "0"}, {"lat": "0", "lon": "-181"},
            {"lat": "nan", "lon": "0"}, {"lat": "0", "lon": "inf"}, {"lat": "", "lon": ""}, {"lat": "x", "lon": "0"},
            {"lat": "1", "lon": "1", "place": "a" * (MAX_PLACE_LENGTH + 1)},
        ]
        for form in wrong:
            with self.subTest(form):
                self.assertEqual(400, self.post(text="x", photo=image_bytes(), **form).status_code)
        self.assertEqual([], os.listdir(self.photos))
        self.assertEqual([], self.client.get("/wall").get_json())

    def test_errors_do_not_repeat_the_coordinates(self):
        r = self.post(text="x", lat="123.456", lon="0")
        self.assertNotIn("123.456", r.get_data(as_text=True))

    def test_places_lists_only_posts_with_a_place_from_everyone(self):
        self.post(text="bez miejsca")
        first = self.post(text="las", lat="1", lon="2", photo=image_bytes()).get_json()
        second = self.post(token="tata-token", text="morze", lat="3", lon="4").get_json()
        r = self.client.get("/wall/places")
        self.assertIn("no-store", r.headers["Cache-Control"])
        items = r.get_json()["items"]
        self.assertEqual([second["id"], first["id"]], [i["id"] for i in items])
        self.assertEqual(
            {k: first[k] for k in ("id", "author_id", "author", "text", "photo_url", "created", "location")}, items[1]
        )

    def test_places_has_no_paging(self):
        for i in range(120):
            self.store.create(MAMA, "Mama", f"n{i}", lat=1, lon=2)
        self.assertEqual(120, len(self.client.get("/wall/places").get_json()["items"]))

    def test_the_author_removes_only_the_place(self):
        post = self.post(text="las", lat="1", lon="2", place="Las").get_json()
        url = f"/wall/{post['id']}/place"
        self.assertEqual(403, self.client.delete(url, headers=TATA_HEADERS).status_code)
        r = self.client.delete(url)
        self.assertEqual(200, r.status_code)
        self.assertEqual({**post, "location": None}, r.get_json())
        self.assertEqual([], self.client.get("/wall/places").get_json()["items"])
        self.assertEqual(404, self.client.delete("/wall/999/place").status_code)

    def test_deleting_the_post_deletes_its_place(self):
        post = self.post(text="las", lat="1", lon="2").get_json()
        self.client.delete(f"/wall/{post['id']}")
        self.assertEqual([], self.client.get("/wall/places").get_json()["items"])

    def test_one_post(self):
        post = self.post(text="las").get_json()
        self.assertEqual(post, self.client.get(f"/wall/{post['id']}", headers=TATA_HEADERS).get_json())
        self.assertEqual(404, self.client.get("/wall/999").status_code)


class WallPlacesMigrationTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)

    def test_v4_posts_survive_without_a_place(self):
        db, photos = os.path.join(self.dir, "wall.db"), os.path.join(self.dir, "photos")
        WallStore(db, photos, clock=Clock()).create(MAMA, "Mama", "stary")
        conn = sqlite3.connect(db)
        conn.executescript(
            "".join(f"ALTER TABLE posts DROP COLUMN {c};" for c in ("lat", "lon", "place"))
            + "PRAGMA user_version = 4;"
        )
        conn.close()
        store = WallStore(db, photos, clock=Clock())
        self.assertIsNone(store.migration_error)
        self.assertEqual([("stary", None)], [(p["text"], p["location"]) for p in store.list()])
        self.assertIsNotNone(store.create(MAMA, "Mama", "nowy", lat=1, lon=2)["location"])


if __name__ == "__main__":
    unittest.main()
