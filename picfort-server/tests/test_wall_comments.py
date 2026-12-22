"""Flat comments on wall posts and the new-comments feed for notifications (T-146)."""

import os
import shutil
import sqlite3
import tempfile
import unittest
from contextlib import closing

import test_wall
from test_wall import MAMA, TATA, Clock
from wall import MAX_COMMENT_LENGTH, WallStore


class WallCommentsApiTest(unittest.TestCase):
    setUp = test_wall.WallApiTest.setUp
    post = test_wall.WallApiTest.post

    def comment(self, post_id, text, token="tata-token"):
        return self.client.post(f"/wall/{post_id}/comments", json={"text": text},
                                headers={"Authorization": f"Bearer {token}"})

    def delete(self, post_id, comment_id, token="tata-token"):
        return self.client.delete(f"/wall/{post_id}/comments/{comment_id}",
                                  headers={"Authorization": f"Bearer {token}"})

    def new(self, since, token="mama-token"):
        return self.client.get("/wall/new-comments", query_string={"since": since},
                               headers={"Authorization": f"Bearer {token}"})

    def test_comment_is_listed_and_previewed_on_the_post(self):
        post_id = self.post(text="Obiad gotowy").get_json()["id"]
        r = self.comment(post_id, "  Już idę!  ")
        self.assertEqual(201, r.status_code, r.get_json())
        c = r.get_json()
        self.assertEqual((post_id, TATA, "Tata", "Już idę!"), (c["post_id"], c["author_id"], c["author"], c["text"]))
        listed = self.client.get(f"/wall/{post_id}/comments").get_json()["items"]
        self.assertEqual([c], listed)
        [wall_post] = self.client.get("/wall").get_json()
        self.assertEqual((1, [c]), (wall_post["comment_count"], wall_post["comments_preview"]))

    def test_preview_has_only_the_latest_comment(self):
        post_id = self.post(text="x").get_json()["id"]
        other = self.post(text="y").get_json()["id"]
        for text in ("a", "b", "c"):
            self.comment(post_id, text)
        posts = {p["id"]: p for p in self.client.get("/wall").get_json()}
        self.assertEqual(3, posts[post_id]["comment_count"])
        self.assertEqual(["c"], [c["text"] for c in posts[post_id]["comments_preview"]])
        self.assertEqual((0, []), (posts[other]["comment_count"], posts[other]["comments_preview"]))

    def test_text_is_validated_and_post_must_exist(self):
        post_id = self.post(text="x").get_json()["id"]
        self.assertEqual(400, self.comment(post_id, "   ").status_code)
        self.assertEqual(400, self.comment(post_id, None).status_code)
        self.assertEqual(400, self.comment(post_id, "x" * (MAX_COMMENT_LENGTH + 1)).status_code)
        self.assertEqual(201, self.comment(post_id, "x" * MAX_COMMENT_LENGTH).status_code)
        self.assertEqual(404, self.comment(999, "hej").status_code)
        self.assertEqual(404, self.client.get("/wall/999/comments").status_code)

    def test_only_comment_or_post_author_deletes(self):
        post_id = self.post(text="Mama's", token="mama-token").get_json()["id"]
        mine = self.comment(post_id, "Tata's", token="tata-token").get_json()["id"]
        own = self.comment(post_id, "Mama's own", token="mama-token").get_json()["id"]
        self.assertEqual(403, self.delete(post_id, own, token="tata-token").status_code)
        self.assertEqual(204, self.delete(post_id, mine, token="mama-token").status_code)  # post's author
        self.assertEqual(204, self.delete(post_id, own, token="mama-token").status_code)
        self.assertEqual(404, self.delete(post_id, own, token="mama-token").status_code)
        self.assertEqual([], self.client.get(f"/wall/{post_id}/comments").get_json()["items"])

    def test_wrong_post_id_is_not_found(self):
        a = self.post(text="a").get_json()["id"]
        b = self.post(text="b").get_json()["id"]
        cid = self.comment(a, "hej").get_json()["id"]
        self.assertEqual(404, self.delete(b, cid).status_code)

    def test_new_comments_are_others_on_my_posts_after_since(self):
        mine = self.post(text="Pierwsze pomidory", token="mama-token").get_json()["id"]  # 12:01
        theirs = self.post(text="Tata's", token="tata-token").get_json()["id"]  # 12:02
        self.comment(mine, "own", token="mama-token")  # 12:03, mine: not reported
        self.comment(theirs, "not my post", token="mama-token")  # 12:04
        self.comment(mine, "Piękne!", token="tata-token")  # 12:05
        items = self.new("2026-11-10T00:00:00Z").get_json()["items"]
        self.assertEqual(1, len(items))
        item = items[0]
        del item["id"]
        self.assertEqual({"post_id": mine, "post_text": "Pierwsze pomidory", "has_photo": False,
                          "by": "Tata", "text": "Piękne!", "at": "2026-11-10T12:05:00Z"}, item)
        self.assertEqual([], self.new("2026-11-10T12:05:00Z").get_json()["items"])
        self.assertEqual(400, self.client.get("/wall/new-comments").status_code)

    def test_deleting_a_post_deletes_its_comments(self):
        post_id = self.post(text="x").get_json()["id"]
        self.comment(post_id, "hej")
        self.assertEqual(204, self.client.delete(f"/wall/{post_id}").status_code)
        with closing(sqlite3.connect(self.store.db_path)) as conn:
            self.assertEqual(0, conn.execute("SELECT COUNT(*) FROM comments").fetchone()[0])


class WallCommentsMigrationTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def test_v2_posts_survive_and_can_get_comments(self):
        db = os.path.join(self.dir, "wall.db")
        photos = os.path.join(self.dir, "photos")
        WallStore(db, photos, clock=Clock()).create(MAMA, "Mama", "old")
        with closing(sqlite3.connect(db)) as conn, conn:
            conn.executescript(
                "DROP TABLE comments;"
                + "".join(f"ALTER TABLE posts DROP COLUMN {c};" for c in
                          ("link_url", "link_title", "link_site", "link_kind", "link_image", "lat", "lon", "place"))
                + "PRAGMA user_version = 2;"
            )
        store = WallStore(db, photos, clock=Clock())
        self.assertIsNone(store.migration_error)
        [post] = store.list()
        self.assertEqual(("old", 0), (post["text"], post["comment_count"]))
        store.add_comment(post["id"], TATA, "Tata", "hej")
        self.assertEqual(1, store.list()[0]["comment_count"])


if __name__ == "__main__":
    unittest.main()
