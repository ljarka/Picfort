"""One-time invites for joining the family from a QR code (T-148, ADR 0026)."""

import os
import tempfile
import unittest

import frame
from app import FrameController, create_app
from auth import Authenticator
from helpers import Clock, FakeImmich
from invites import INVITE_TTL_SECONDS, MAX_WRONG_CODES, InviteStore
from slideshow import Picker, SettingsStore, Slideshow
from test_wall import FakeImmichAuth

BODY = {
    "immich_url": "https://photos.example.com",
    "servers": {"school": {"url": "https://school.example.com", "key": "school-key"}},
}


class InvitesApiTest(unittest.TestCase):
    def make_client(self, api_key=""):
        cfg = frame.Config(immich_url="http://immich", immich_api_key="k",
                           preview_path=os.path.join(self.dir, "p.png"))
        controller = FrameController(cfg, min_interval=30, display=lambda img: None, prepare=lambda a: a)
        slideshow = Slideshow(SettingsStore(os.path.join(self.dir, "s.json")), Picker(FakeImmich()),
                              controller.try_show)
        return create_app(controller, slideshow, FakeImmich(), auth=Authenticator(FakeImmichAuth()),
                          api_key=api_key, invites=self.invites).test_client()

    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.clock = Clock()
        self.invites = InviteStore(clock=self.clock)
        self.client = self.make_client()

    def invite(self, token="mama-token", body=None, headers=None):
        return self.client.post("/invites", json=BODY if body is None else body,
                                headers={"Authorization": f"Bearer {token}", **(headers or {})})

    def join(self, code, client=None):
        return (client or self.client).post("/join", json={"code": code})

    def test_invite_is_redeemed_once(self):
        r = self.invite()
        self.assertEqual(201, r.status_code, r.get_json())
        created = r.get_json()
        self.assertEqual(INVITE_TTL_SECONDS, created["ttl_seconds"])
        self.assertGreaterEqual(len(created["code"]), 32)
        joined = self.join(created["code"])
        self.assertEqual(200, joined.status_code)
        self.assertEqual({"immich_url": "https://photos.example.com", "immich_home_url": "", "api_key": "",
                          "servers": BODY["servers"]}, joined.get_json())
        self.assertEqual(404, self.join(created["code"]).status_code)

    def test_invite_expires(self):
        code = self.invite().get_json()["code"]
        self.clock.advance(INVITE_TTL_SECONDS + 1)
        self.assertEqual(404, self.join(code).status_code)

    def test_a_new_invite_replaces_the_callers_old_one_only(self):
        old = self.invite().get_json()["code"]
        other = self.invite(token="tata-token").get_json()["code"]
        new = self.invite().get_json()["code"]
        self.assertEqual(404, self.join(old).status_code)
        self.assertEqual(200, self.join(new).status_code)
        self.assertEqual(200, self.join(other).status_code)

    def test_withdraw(self):
        code = self.invite().get_json()["code"]
        r = self.client.delete("/invites", headers={"Authorization": "Bearer mama-token"})
        self.assertEqual(204, r.status_code)
        self.assertEqual(404, self.join(code).status_code)

    def test_creating_needs_an_immich_token_and_a_valid_body(self):
        self.assertEqual(401, self.client.post("/invites", json=BODY).status_code)
        self.assertEqual(401, self.invite(token="wrong").status_code)
        self.assertEqual(400, self.invite(body={"immich_url": "ftp://x"}).status_code)
        self.assertEqual(400, self.invite(body={"immich_url": "https://x", "servers": {"s": {"url": "x"}}}).status_code)
        self.assertEqual(400, self.invite(body={"immich_url": "https://x", "immich_home_url": "ftp://x"}).status_code)
        self.assertEqual(201, self.invite(body={"immich_url": "https://x"}).status_code)
        self.assertEqual(201, self.invite(body={"immich_url": "https://x", "immich_home_url": ""}).status_code)

    def test_invite_passes_home_network_address(self):
        code = self.invite(body={**BODY, "immich_home_url": "http://192.168.0.10:2283"}).get_json()["code"]
        joined = self.join(code)
        self.assertEqual(200, joined.status_code)
        self.assertEqual("http://192.168.0.10:2283", joined.get_json()["immich_home_url"])

    def test_join_is_open_and_hands_out_the_api_key(self):
        self.client = self.make_client(api_key="secret")
        key = {"X-Picfort-Key": "secret"}
        self.assertEqual(401, self.invite().status_code)
        code = self.invite(headers=key).get_json()["code"]
        joined = self.join(code)
        self.assertEqual(200, joined.status_code)
        self.assertEqual("secret", joined.get_json()["api_key"])

    def test_wrong_codes_are_limited_per_address(self):
        code = self.invite().get_json()["code"]
        for _ in range(MAX_WRONG_CODES):
            self.assertEqual(404, self.join("guess").status_code)
        r = self.join(code)  # even the right code, until the window passes
        self.assertEqual(429, r.status_code)
        self.assertIn("Retry-After", r.headers)
        self.clock.advance(15 * 60 + 1)
        self.assertEqual(200, self.join(self.invite().get_json()["code"]).status_code)


if __name__ == "__main__":
    unittest.main()
