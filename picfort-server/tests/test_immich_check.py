"""T-086: the server says whether it reaches Immich with its key (/status "immich", start log)."""
import os
import tempfile
import unittest
from unittest import mock

import requests

from helpers import Clock, FakeImmich  # noqa: F401  (sets sys.path)
from app import FrameController, create_app
from frame import Config
from immich import (IMMICH_CHECK_LOG, IMMICH_KEY_REJECTED, IMMICH_NOT_IMMICH, IMMICH_OK, IMMICH_UNREACHABLE,
                    ImmichClient)
from slideshow import Picker, SettingsStore, Slideshow


def response(status, text=""):
    r = mock.Mock()
    r.status_code, r.text = status, text
    return r


class ImmichClientCheckTest(unittest.TestCase):
    def check(self, *answers):
        with mock.patch("immich.requests.get", side_effect=list(answers)) as get:
            result = ImmichClient("http://photos.example.com", "key").check()
        return result, get

    def test_ok(self):
        result, get = self.check(response(200, '{"res":"pong"}'), response(200, "[]"))
        self.assertEqual(IMMICH_OK, result)
        self.assertEqual("key", get.call_args_list[1].kwargs["headers"]["x-api-key"])

    def test_nothing_answers(self):
        self.assertEqual(IMMICH_UNREACHABLE, self.check(requests.ConnectionError())[0])
        self.assertEqual(IMMICH_UNREACHABLE, self.check(requests.Timeout())[0])

    def test_something_else_answers(self):
        self.assertEqual(IMMICH_NOT_IMMICH, self.check(response(404, "Not Found"))[0])
        self.assertEqual(IMMICH_NOT_IMMICH, self.check(response(200, "<html>router</html>"))[0])

    def test_key_rejected_or_without_album_read(self):
        self.assertEqual(IMMICH_KEY_REJECTED, self.check(response(200, "pong"), response(401))[0])
        self.assertEqual(IMMICH_KEY_REJECTED, self.check(response(200, "pong"), response(403))[0])

    def test_description_is_written_with_patch(self):
        """Immich 4 dropped PUT /assets/{id} from its API spec; PATCH works on 3 and 4."""
        client = ImmichClient("http://photos.example.com", "key")
        client.session = mock.Mock()
        client.set_description("a1", "Lake")
        client.session.patch.assert_called_once_with(
            "http://photos.example.com/api/assets/a1", json={"description": "Lake"},
            headers=client.headers, timeout=client.timeout)
        client.session.put.assert_not_called()

    def test_person_photos_and_face_boxes(self):
        client = ImmichClient("http://photos.example.com", "key")
        client.session = mock.Mock()
        client.session.post.return_value.json.return_value = {"assets": {"items": [
            {"id": "group", "people": [{}, {}, {}]}, {"id": "solo", "people": [{}]}]}}
        self.assertEqual(["solo", "group"], client.person_photos("p1"))
        face = {"boundingBoxX1": 10, "boundingBoxY1": 10, "boundingBoxX2": 20, "boundingBoxY2": 30,
                "imageWidth": 100, "imageHeight": 50}
        client.session.get.return_value.json.return_value = [
            {**face, "person": {"id": "p1"}}, {**face, "person": {"id": "p2"}}, {**face, "person": None}]
        self.assertEqual([(0.1, 0.2, 0.2, 0.6)], client.face_boxes("a1", "p1"))

    def test_every_result_has_a_log_line_with_the_fix(self):
        for state in (IMMICH_OK, IMMICH_UNREACHABLE, IMMICH_NOT_IMMICH, IMMICH_KEY_REJECTED):
            self.assertIn("%s", IMMICH_CHECK_LOG[state])
        self.assertIn("INSTALL.md", IMMICH_CHECK_LOG[IMMICH_UNREACHABLE])
        self.assertIn("INSTALL.md", IMMICH_CHECK_LOG[IMMICH_KEY_REJECTED])


class StatusImmichTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        config = Config(immich_url="http://photos.example.com", immich_api_key="k")
        controller = FrameController(config, min_interval=30, display=lambda _: None, prepare=lambda a: a)
        self.immich = FakeImmich()
        slideshow = Slideshow(SettingsStore(os.path.join(self.tmp.name, "s.json")), Picker(self.immich),
                              controller.try_show)
        self.clock = Clock()
        self.client = create_app(controller, slideshow, self.immich, clock=self.clock).test_client()

    def checks(self):
        return sum(1 for c in self.immich.calls if c[0] == "check")

    def test_reported_and_cached_while_fine(self):
        self.assertEqual("ok", self.client.get("/status").get_json()["immich"])
        self.client.get("/status")
        self.clock.advance(30)
        self.client.get("/status")
        self.assertEqual(1, self.checks())
        self.clock.advance(31)
        self.client.get("/status")
        self.assertEqual(2, self.checks())

    def test_a_problem_is_checked_again_soon(self):
        self.immich.health = IMMICH_KEY_REJECTED
        self.assertEqual("key_rejected", self.client.get("/status").get_json()["immich"])
        self.immich.health = IMMICH_OK
        self.clock.advance(5)
        self.assertEqual("ok", self.client.get("/status").get_json()["immich"])


class PeopleTest(unittest.TestCase):
    """Immich validates booleans as "true"/"false" and wraps the list in {"people": [...]}."""

    def test_sends_lowercase_false_and_reads_the_people_list(self):
        from immich import ImmichClient

        class Resp:
            def raise_for_status(self):
                pass

            def json(self):
                return {"people": [{"id": "p1", "name": "Ola"}, {"id": "p2", "name": None}], "total": 2}

        class Session:
            def get(self, url, params=None, **kw):
                self.url, self.params = url, params
                return Resp()

        client = ImmichClient("http://immich:2283", "key")
        client.session = Session()
        self.assertEqual([{"id": "p1", "name": "Ola"}, {"id": "p2", "name": ""}], client.people())
        self.assertEqual("false", client.session.params["withHidden"])
        self.assertTrue(client.session.url.endswith("/api/people"))


if __name__ == "__main__":
    unittest.main()
