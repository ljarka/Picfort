"""Link previews, reels and GIF memes on the Family Wall (T-147). No network: pages are fixtures."""

import os
import shutil
import sqlite3
import tempfile
import unittest
import urllib.request
from contextlib import closing
from io import BytesIO

from PIL import Image

import wall_links
from store import StoreError
from test_wall import MAMA, Clock
from wall import WallStore
from wishlist_preview import _SafeRedirectHandler

OG_PAGE = """<html><head><title>Ignored</title>
<meta property="og:title" content="Przepis na  pierogi">
<meta property="og:site_name" content="Kuchnia Babci">
<meta property="og:image" content="/img/pierogi.jpg"></head><body></body></html>"""
TITLE_ONLY = "<html><head><title>Rozkład jazdy</title></head></html>"
INSTAGRAM_LOGIN = """<html><head><meta property="og:title" content="Instagram">
<meta property="og:image" content="https://static.cdninstagram.com/logo.png"></head></html>"""


def jpeg(w=2400, h=1200, fmt="JPEG") -> bytes:
    out = BytesIO()
    Image.new("RGB", (w, h), (200, 80, 40)).save(out, fmt)
    return out.getvalue()


def page_from(html):
    return lambda url: wall_links.preview_from_html(html, url)


def failing(url):
    raise StoreError("Could not fetch: timed out", status=502)


class LinkHelpersTest(unittest.TestCase):
    def test_first_url_drops_sentence_punctuation(self):
        self.assertEqual("https://example.com/a?b=1",
                         wall_links.first_url("Zobacz (https://example.com/a?b=1). Fajne!"))
        self.assertEqual("http://x.pl", wall_links.first_url("http://x.pl, a potem https://y.pl"))
        self.assertIsNone(wall_links.first_url("bez linku"))
        self.assertIsNone(wall_links.first_url(None))

    def test_reels_tiktoks_and_youtube_are_video(self):
        for url in ("https://www.instagram.com/reel/Cx1/", "https://instagram.com/ola.k/reel/Cx1/",
                    "https://www.instagram.com/p/Cx2/", "https://vm.tiktok.com/ZM1/",
                    "https://www.youtube.com/watch?v=abc", "https://youtube.com/shorts/abc", "https://youtu.be/abc"):
            self.assertEqual("video", wall_links.link_kind(url), url)
        for url in ("https://www.instagram.com/ola.k/", "https://youtube.com/@kanal", "https://example.com/"):
            self.assertEqual("page", wall_links.link_kind(url), url)


class UnfurlTest(unittest.TestCase):
    def test_opengraph_title_site_and_shrunk_image(self):
        seen = []
        preview = wall_links.unfurl("Na obiad https://kuchnia.example.com/pierogi",
                                    page=page_from(OG_PAGE), image=lambda u: seen.append(u) or jpeg())
        self.assertEqual(["https://kuchnia.example.com/img/pierogi.jpg"], seen)
        self.assertEqual(("https://kuchnia.example.com/pierogi", "Przepis na pierogi", "Kuchnia Babci", "page"),
                         (preview["url"], preview["title"], preview["site"], preview["kind"]))
        data, w, h = preview["image"]
        self.assertEqual((1200, 600), (w, h))
        self.assertEqual("JPEG", Image.open(BytesIO(data)).format)

    def test_title_only_page_gets_the_domain_as_site(self):
        preview = wall_links.unfurl("https://www.pkp.example.com/rozklad", page=page_from(TITLE_ONLY),
                                    image=lambda u: self.fail("no image to fetch"))
        self.assertEqual(("Rozkład jazdy", "pkp.example.com", None),
                         (preview["title"], preview["site"], preview["image"]))

    def test_unreachable_page_keeps_a_plain_link(self):
        preview = wall_links.unfurl("https://slow.example.com/x", page=failing)
        self.assertEqual({"url": "https://slow.example.com/x", "kind": "page", "image": None,
                          "title": None, "site": "slow.example.com"}, preview)

    def test_broken_image_is_left_out(self):
        preview = wall_links.unfurl("https://kuchnia.example.com/p", page=page_from(OG_PAGE),
                                    image=lambda u: b"not an image")
        self.assertEqual(("Przepis na pierogi", None), (preview["title"], preview["image"]))

    def test_instagram_login_wall_falls_back_to_reel_and_handle(self):
        preview = wall_links.unfurl("https://www.instagram.com/ola.k/reel/Cx1/?igsh=abc",
                                    page=page_from(INSTAGRAM_LOGIN), image=lambda u: self.fail("logo"))
        self.assertEqual(("Reel on Instagram by @ola.k", "Instagram", "video", None),
                         (preview["title"], preview["site"], preview["kind"], preview["image"]))
        no_handle = wall_links.unfurl("https://instagram.com/reel/Cx1/", page=failing)
        self.assertEqual("Reel on Instagram", no_handle["title"])

    def test_instagram_share_link_and_login_redirect_next(self):
        self.assertEqual("video", wall_links.link_kind("https://www.instagram.com/share/reel/BA123/"))
        self.assertEqual("video", wall_links.link_kind("https://www.instagram.com/share/BA123/"))
        share_fail = wall_links.unfurl("https://www.instagram.com/share/reel/BA123/", page=failing)
        self.assertEqual(("Reel on Instagram", "Instagram", "video"),
                         (share_fail["title"], share_fail["site"], share_fail["kind"]))

        def login_redirect(url):
            res = wall_links.preview_from_html(INSTAGRAM_LOGIN, url)
            res["final_url"] = "https://www.instagram.com/accounts/login/?next=%2Fola.k%2Freel%2FCx1%2F"
            return res

        redirected = wall_links.unfurl("https://www.instagram.com/share/BA123/", page=login_redirect,
                                       image=lambda u: self.fail("logo"))
        self.assertEqual(("Reel on Instagram by @ola.k", "Instagram", "video", None),
                         (redirected["title"], redirected["site"], redirected["kind"], redirected["image"]))

    def test_instagram_uses_description_and_real_thumbnail_when_title_is_generic(self):
        html = """<html><head>
        <meta property="og:title" content="Instagram">
        <meta property="og:description" content="5K likes - kuchnia_babci: Przepis na pączki">
        <meta property="og:image" content="https://scontent.cdninstagram.com/v/thumb.jpg">
        </head></html>"""
        preview = wall_links.unfurl("https://www.instagram.com/reel/Cx1/", page=page_from(html),
                                    image=lambda u: jpeg(600, 1000))
        self.assertEqual("5K likes - kuchnia_babci: Przepis na pączki", preview["title"])
        self.assertIsNotNone(preview["image"])

    def test_no_url_no_preview(self):
        self.assertIsNone(wall_links.unfurl("Obiad o 14", page=self.fail))


class SsrfTest(unittest.TestCase):
    def test_private_addresses_are_never_fetched(self):
        for url in ("http://127.0.0.1:5000/wall", "http://10.0.0.8/", "http://192.168.0.105/",
                    "http://169.254.169.254/latest/meta-data", "http://[::1]/"):
            with self.assertRaises(StoreError, msg=url):
                wall_links.fetch_page(url)
            with self.assertRaises(StoreError, msg=url):
                wall_links.fetch_image(url)
            self.assertIsNone(wall_links.unfurl(f"Zobacz {url}")["image"])

    def test_redirect_to_a_private_address_is_refused(self):
        handler = _SafeRedirectHandler()
        req = urllib.request.Request("https://example.com/")
        with self.assertRaises(StoreError):
            handler.redirect_request(req, None, 302, "Found", {}, "http://10.0.0.5/admin")


class WallLinksStoreTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.photos = os.path.join(self.dir, "photos")
        self.previews = []

        def unfurl(text):
            self.previews.append(text)
            return wall_links.unfurl(text, page=page_from(OG_PAGE), image=lambda u: jpeg(800, 400))

        self.store = WallStore(os.path.join(self.dir, "wall.db"), self.photos, clock=Clock(), unfurl=unfurl)

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def test_post_with_a_link_keeps_its_preview_and_image(self):
        post = self.store.create(MAMA, "Mama", "Dziś to https://kuchnia.example.com/pierogi")
        link = post["link"]
        self.assertEqual(("Przepis na pierogi", "Kuchnia Babci", "page"), (link["title"], link["site"], link["kind"]))
        name = link["image_url"].removeprefix("/wall/photo/")
        self.assertIsNotNone(self.store.photo_path(name))
        self.assertEqual(link, self.store.list()[0]["link"])
        self.store.delete(post["id"])
        self.assertEqual([], os.listdir(self.photos))

    def test_posts_without_a_link_or_text_are_not_previewed(self):
        self.assertIsNone(self.store.create(MAMA, "Mama", "Obiad o 14")["link"])
        self.assertIsNone(self.store.create(MAMA, "Mama", None, photo=jpeg(10, 10))["link"])
        self.assertEqual(["Obiad o 14"], self.previews)

    def test_gif_is_stored_unchanged(self):
        frames = [Image.new("RGB", (40, 30), c) for c in ((255, 0, 0), (0, 0, 255))]
        out = BytesIO()
        frames[0].save(out, "GIF", save_all=True, append_images=frames[1:], duration=100, loop=0)
        post = self.store.create(MAMA, "Mama", None, photo=out.getvalue())
        self.assertTrue(post["photo_url"].endswith(".gif"))
        self.assertEqual((40, 30), (post["photo_width"], post["photo_height"]))
        with open(self.store.photo_path(post["photo_url"].removeprefix("/wall/photo/")), "rb") as f:
            self.assertEqual(out.getvalue(), f.read())

    def test_v3_posts_survive_and_get_no_link(self):
        db = self.store.db_path
        self.store.create(MAMA, "Mama", "stary")
        with closing(sqlite3.connect(db)) as conn, conn:
            conn.executescript(
                "".join(f"ALTER TABLE posts DROP COLUMN {c};" for c in
                        ("link_url", "link_title", "link_site", "link_kind", "link_image", "lat", "lon", "place"))
                + "PRAGMA user_version = 3;"
            )
        store = WallStore(db, self.photos, clock=Clock())
        self.assertIsNone(store.migration_error)
        self.assertEqual(("stary", None), (store.list()[0]["text"], store.list()[0]["link"]))


if __name__ == "__main__":
    unittest.main()
