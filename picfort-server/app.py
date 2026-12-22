"""HTTP API used by the Picfort app to control the frame.

    GET  /status                -> {"status": "ok", "busy": bool, "currentAsset": …, "slideshow": {…},
                                    "immich": "ok" | "unreachable" | "not_immich" | "key_rejected"}
    POST /run-local             -> 202 {"status": "accepted"} renders multipart JPEG bytes directly
                                   (no Immich ID needed; use field name 'photo').
    GET  /run?assetId=<uuid>    -> 202 {"status": "accepted"} once the photo is fetched and rendered;
                                   the (slow) e-paper refresh continues in the background.
    GET  /current               -> PNG preview of the last rendered frame
    GET  /slideshow             -> slideshow settings + next change time
    PUT  /slideshow             -> update settings (JSON body, same shape as GET)
    POST /next                  -> show the next slideshow photo now
    GET  /albums                -> [{"id", "name"}] for choosing a slideshow album
    GET  /frame                 -> the frame as a web page (browser_frame.py, T-072); needs PICFORT_API_KEY
    GET  /frame/state           -> {"version", "shown", "fit"}: what the frame shows, a new version per photo
    GET  /frame/photo?w=&h=     -> that photo in full colour, scaled for a w x h screen (JPEG)

With PICFORT_API_KEY set, every call also needs `X-Picfort-Key: <key>`; without it: 401 with
`WWW-Authenticate: Picfort-Key` (so the app can tell it from a rejected Immich token).

Joining the family from a QR code (see invites.py, T-148, ADR 0026).
    POST   /invites             -> 201 {"code", "expires_at", "ttl_seconds"}: a one-time invite (15 min)
                                   for {immich_url, servers: {id: {url, key}}}; Immich token needed
    DELETE /invites             -> 204, the caller's open invite withdrawn
    POST   /join {"code"}       -> {"immich_url", "immich_home_url", "api_key", "servers"}, once; open (no key, no token).
                                   404 unknown/used/expired, 429 after 10 wrong codes in 15 min

Family Wall (see wall.py). Every call needs `Authorization: Bearer <Immich token>` (auth.py);
the author is the Immich user of that token.
    GET    /wall?limit=20       -> posts, pinned first, then newest first
    POST   /wall                -> 201 new post (multipart: text?, photo? incl. GIF); the first URL
                                   in the text gets a link preview (T-147)
    DELETE /wall/<id>           -> 204 (own posts only)
    PUT    /wall/<id>/pin       -> the post with pinned toggled (own posts only)
    GET    /wall/photo/<file>   -> the photo attached to a post
    PUT    /wall/<id>/reactions -> the post, with the caller's {"emoji"} added (T-084; anyone, any post)
    DELETE /wall/<id>/reactions?emoji=<emoji> -> the post, without the caller's emoji
    GET    /wall/first-reactions?since=<ISO> -> the caller's posts whose first reaction came after since
    GET    /wall/<id>/comments  -> all comments on the post, oldest first (T-146)
    POST   /wall/<id>/comments  -> 201 the caller's new comment {"text"} (anyone, any post)
    DELETE /wall/<id>/comments/<cid> -> 204 (the comment's or the post's author)
    GET    /wall/new-comments?since=<ISO> -> comments by others on the caller's posts after since

Shopping lists (see shopping.py, T-018), same token auth; everyone can edit every list.
    GET    /lists[?archived=1]               -> active (or archived) lists with all items
    POST   /lists                            -> 201 new list ({title, items?: [text]})
    GET    /lists/<id>                       -> the list; ETag "<id>-<revision>", 304 on If-None-Match
    PATCH  /lists/<id>                       -> {title?, archived?}
    DELETE /lists/<id>                       -> 204 (creator only)
    POST   /lists/<id>/uncheck-all           -> the list
    POST   /lists/<id>/delete-checked        -> the list
    POST   /lists/<id>/items                 -> 201 new item ({text, position?})
    PATCH  /lists/<id>/items/<item>          -> {text?, checked?, position?}
    DELETE /lists/<id>/items/<item>          -> 204

Family profiles (see family.py, T-031), same token auth; anyone can edit any member's profile.
    GET    /family                           -> {"profiles": [profile, …]}
    POST   /family/members                   -> {display_name, birth_date?}: a member who isn't an Immich user
    PATCH  /family/<user_id>                 -> {display_name?, hidden?, birth_date?} (null clears)
    DELETE /family/<user_id>                 -> 204, only members who aren't Immich users (T-033)
    PUT    /family/<user_id>/photo           -> multipart photo (JPEG/PNG <= 2 MB)
    DELETE /family/<user_id>/photo           -> 204
    GET    /family/photo/<file>              -> the profile photo

Events (see events.py, T-022), same token auth; anyone can edit, only the creator deletes.
    GET    /events?after=<YYYY-MM-DD>        -> upcoming and ongoing events
    GET    /events?before=<YYYY-MM-DD>[&limit=50&offset=0] -> past events, latest end first
    POST   /events                           -> 201 new event
    GET    /events/<id>                      -> the event
    PATCH  /events/<id>                      -> update any field (null clears optional ones)
    DELETE /events/<id>                      -> 204 (creator only)
    Every event has `members`: the family member ids it is for (T-053), settable on POST and PATCH.

School timetables (see school.py, T-028), same token auth; anyone can edit or delete.
    GET    /school                           -> {children: [child with periods and entries]}
    POST   /school/children                  -> 201 {name, color}
    PATCH/DELETE /school/children/<id>       -> rename/recolor; delete with its timetable
    PUT/DELETE /school/children/<id>/photo   -> multipart photo (JPEG/PNG <= 2 MB)
    PUT/DELETE /school/children/<id>/person  -> the caller's link to an Immich person
    PUT    /school/children/<id>/periods     -> replace the bell schedule (lessons follow)
    POST/PATCH/DELETE /school/children/<id>/entries[/<entry>] -> lessons and activities
    POST   /school/children/<id>/copy-day    -> {from, to, kinds?}
    POST   /school/children/<id>/copy-periods -> {from_child}
"""

import hashlib
import hmac
import ipaddress
import json
import logging
import math
import os
import re
import sys
import threading
import time

import requests
from flask import Flask, g, jsonify, request, send_file
from waitress import serve
from werkzeug.exceptions import RequestEntityTooLarge

import frame
from browser_frame import FRAME_PAGE_PATH, register_browser_frame
from crash_mappings import CrashRetracer, MappingCache
from crashes import CrashStore
from dashboard import DASHBOARD_PAGE_PATH, register_dashboard
from auth import Authenticator, AuthError, AuthUnavailable, immich_lookup, immich_partners
from events import DEFAULT_LIMIT as EVENTS_DEFAULT_LIMIT, EventStore
from family import FamilyStore
from invites import InviteStore, TooManyWrongCodes
from immich import IMMICH_CHECK_LOG, IMMICH_OK, ImmichClient
from locations import LocationStore
from photo_ai import ImmichTagger, OllamaAnalyzer, PhotoAiConfig, PhotoAiStore, PhotoAiWorker
from shopping import ShoppingStore
from school import SchoolStore
from video_ai import Transcriber, VideoAiConfig, VideoAiStore, VideoAiWorker, VideoDescriber
from face_match import FaceMatcher, PersonFaceIndex
from slideshow import INTERVALS, MODES, Picker, SettingsStore, Slideshow, SlideshowSettings
from store import StoreError
import wall_links
from wall import DEFAULT_LIMIT, MAX_LIMIT, MAX_PHOTO_BYTES, WallError, WallStore

from routes import (
    JOIN_PATH,
    UUID_RE,
    client_address,
    crashes_blueprint,
    error,
    events_blueprint,
    family_blueprint,
    invites_blueprint,
    locations_blueprint,
    photo_insights_blueprint,
    school_blueprint,
    shopping_blueprint,
    video_insights_blueprint,
    wall_blueprint,
)


class Rejected(Exception):
    def __init__(self, message, status, **extra):
        super().__init__(message)
        self.status = status
        self.extra = extra


class FrameController:
    """Owns the panel: one refresh at a time, and not more often than min_interval."""

    def __init__(self, config, min_interval, clock=time.monotonic, display=None, prepare=None):
        self.config = config
        self.min_interval = min_interval
        self.clock = clock
        self._display = display or (lambda img: frame.display(config, img))
        self._prepare = prepare or (lambda asset_id: frame.prepare(config, asset_id))
        self.lock = threading.Lock()
        self.busy = False
        self.last_run = -float("inf")
        self.current_asset = None
        self.last_error = None
        self.on_shown = lambda: None  # set by the slideshow
        # The browser frame (T-072): a new version per photo shown; a photo from the phone kept as sent.
        self.version = 0
        self.local_photo = None
        state_dir = os.path.dirname(os.path.abspath(config.preview_path))
        self._state_path = os.path.join(state_dir, "frame_current.json")
        self._local_path = os.path.join(state_dir, "frame_local.img")
        self._restore()

    def _restore(self):
        """What was on the frame before a restart (the panel keeps it; so does the browser frame)."""
        try:
            with open(self._state_path) as f:
                asset = json.load(f).get("asset")
            if asset == "local":
                with open(self._local_path, "rb") as f:
                    self.local_photo = f.read()
            if asset:
                # Not 1: every restart would reuse the same versions, and a phone that cached
                # "/frame/photo?v=1" from an earlier run showed that old photo on the Wall (T-105).
                self.current_asset, self.version = asset, int(time.time())
        except (OSError, ValueError, AttributeError):
            pass

    def _remember(self, asset_id, data):
        try:
            if data is not None:
                with open(self._local_path, "wb") as f:
                    f.write(data)
            with open(self._state_path, "w") as f:
                json.dump({"asset": asset_id}, f)
        except OSError as e:
            log.warning("Could not save the current photo: %s", e)

    def show(self, asset_id: str):
        """Fetch + render now (raises Rejected / frame.FrameError), refresh the panel in the background."""
        with self.lock:
            if self.busy:
                raise Rejected("The frame is still refreshing", 409)
            wait = self.min_interval - (self.clock() - self.last_run)
            if wait > 0:
                raise Rejected("Too soon, please wait", 429, retry_after=math.ceil(wait))
            self.busy = True
        try:
            img = self._prepare(asset_id)
        except Exception:
            with self.lock:
                self.busy = False
            raise
        with self.lock:
            self.last_run = self.clock()
        threading.Thread(target=self._refresh, args=(img, asset_id), daemon=True).start()
        self.on_shown()

    def _refresh(self, img, asset_id, data=None):
        try:
            self._display(img)
            with self.lock:
                self.current_asset, self.last_error = asset_id, None
                self.local_photo = data
                self.version += 1
            self._remember(asset_id, data)
            log.info("Displayed %s", asset_id)
        except Exception as e:
            log.exception("Display failed")
            with self.lock:
                self.last_error = str(e)
        finally:
            with self.lock:
                self.busy = False

    def show_local(self, data: bytes):
        """Render raw image bytes from the phone without fetching from Immich."""
        with self.lock:
            if self.busy:
                raise Rejected("The frame is still refreshing", 409)
            wait = self.min_interval - (self.clock() - self.last_run)
            if wait > 0:
                raise Rejected("Too soon, please wait", 429, retry_after=math.ceil(wait))
            self.busy = True
        try:
            img = frame.prepare_from_bytes(self.config, data)
        except Exception:
            with self.lock:
                self.busy = False
            raise
        with self.lock:
            self.last_run = self.clock()
        threading.Thread(target=self._refresh, args=(img, "local", data), daemon=True).start()
        self.on_shown()

    def try_show(self, asset_id: str) -> bool:
        """For the slideshow: True if accepted, False if busy/too soon (errors propagate)."""
        try:
            self.show(asset_id)
            return True
        except Rejected:
            return False



def settings_json(slideshow: Slideshow):
    s = slideshow.settings
    return {
        "mode": s.mode,
        "album_id": s.album_id,
        "interval_minutes": s.interval_minutes,
        "quiet_start": s.quiet_start,
        "quiet_end": s.quiet_end,
        "filter_photos": s.filter_photos,
        "best_only": s.best_only,
        "next_change_at": slideshow.next_change_at(),
        "last_error": slideshow.last_error,
        "modes": list(MODES),
        "intervals": list(INTERVALS),
    }


class _CachedCheck:
    """Runs [check] at most once a minute while it is fine, every 5 s while it isn't: /status is
    polled, Immich needn't be, and a fixed .env shows up at the next Test."""

    OK_TTL, PROBLEM_TTL = 60.0, 5.0

    def __init__(self, check, clock):
        self.check, self.clock = check, clock
        self.lock = threading.Lock()
        self.value, self.at = None, None

    def __call__(self):
        with self.lock:
            now = self.clock()
            ttl = self.OK_TTL if self.value == IMMICH_OK else self.PROBLEM_TTL
            if self.at is None or now - self.at >= ttl:
                self.value, self.at = self.check(), now
            return self.value


def create_app(controller: FrameController, slideshow: Slideshow, immich: ImmichClient,
               wall: WallStore = None, auth: Authenticator = None, api_key: str = "",
               shopping: ShoppingStore = None, family: FamilyStore = None,
               events: EventStore = None, school: SchoolStore = None,
               photo_ai: PhotoAiStore = None, photo_ai_worker: PhotoAiWorker = None,
               photo_ai_tagger: ImmichTagger = None,
               frame_fetch=None, clock=time.monotonic, data_dir: str | None = None,
               partner_lookup=None, crashes: CrashStore = None,
               video_ai: VideoAiStore = None, video_ai_worker: VideoAiWorker = None,
               invites: InviteStore = None, crash_retracer: CrashRetracer = None,
               locations: LocationStore = None) -> Flask:
    app = Flask(__name__)
    if api_key:
        # The browser frame's and dashboard's pages have no secrets: they ask for the key (T-072, T-095).
        # /join is how a new phone gets the key (T-148): it has a one-time invite code instead.
        require_api_key(app, api_key, open_paths={FRAME_PAGE_PATH, DASHBOARD_PAGE_PATH, JOIN_PATH}, clock=clock)
    # The photo plus a little room for the text fields; larger requests get 413.
    app.config["MAX_CONTENT_LENGTH"] = MAX_PHOTO_BYTES + 64 * 1024
    controller.on_shown = slideshow.photo_changed
    immich_health = _CachedCheck(immich.check, clock)

    @app.route("/run")
    def run():
        asset_id = request.args.get("assetId", "").strip()
        if not UUID_RE.match(asset_id):
            return error("assetId must be an Immich asset id", 400)
        try:
            controller.show(asset_id)
        except Rejected as e:
            return error(str(e), e.status, **e.extra)
        except frame.FrameError as e:
            log.warning("Rejected %s: %s", asset_id, e)
            return error(str(e), e.status)
        except Exception as e:
            log.exception("Rendering failed")
            return error(f"Rendering failed: {e}", 500)
        return jsonify(status="accepted", assetId=asset_id), 202

    @app.route("/status")
    def status():
        with controller.lock:
            body = dict(
                status="ok",
                busy=controller.busy,
                currentAsset=controller.current_asset,
                lastError=controller.last_error,
                width=controller.config.width,
                height=controller.config.height,
                hardware=bool(controller.config.driver),
            )
        body["slideshow"] = settings_json(slideshow)
        # Whether this server reaches Immich with its key (T-086): the app's Test names the fix.
        body["immich"] = immich_health()
        return jsonify(body)

    @app.route("/current")
    def current():
        path = controller.config.preview_path
        if not os.path.exists(path):
            return error("Nothing has been displayed yet", 404)
        return send_file(os.path.abspath(path), mimetype="image/png", max_age=0)

    @app.route("/slideshow", methods=["GET"])
    def get_slideshow():
        return jsonify(settings_json(slideshow))

    @app.route("/slideshow", methods=["PUT"])
    def put_slideshow():
        body = request.get_json(silent=True)
        if not isinstance(body, dict):
            return error("Expected a JSON object", 400)
        try:
            new = SlideshowSettings.from_dict({**settings_json(slideshow), **body})
        except (ValueError, TypeError) as e:
            return error(str(e), 400)
        slideshow.update(new)
        return jsonify(settings_json(slideshow))

    @app.route("/next", methods=["POST"])
    def next_photo():
        if slideshow.settings.mode == "off":
            return error("The slideshow is off", 409)
        slideshow.skip()
        return jsonify(status="accepted"), 202

    @app.route("/run-local", methods=["POST"])
    def run_local():
        file = request.files.get("photo")
        if file is None:
            return error("Missing 'photo' field", 400)
        data = file.read()
        if not data:
            return error("Empty file", 400)
        try:
            controller.show_local(data)
        except Rejected as e:
            return error(str(e), e.status, **e.extra)
        except frame.FrameError as e:
            log.warning("run-local rejected: %s", e)
            return error(str(e), e.status)
        except Exception as e:
            log.exception("run-local rendering failed")
            return error(f"Rendering failed: {e}", 500)
        return jsonify(status="accepted"), 202

    @app.route("/albums")
    def albums():
        try:
            return jsonify(sorted(immich.albums(), key=lambda a: a["name"].lower()))
        except Exception as e:
            return error(f"Could not load albums from Immich: {e}", 502)

    @app.errorhandler(StoreError)
    def store_error(e):
        return error(str(e), e.status)

    register_browser_frame(app, controller, enabled=bool(api_key), fetch=frame_fetch)
    if auth is not None:
        register_auth(app, auth)
    if wall is not None:
        app.register_blueprint(wall_blueprint(wall))
    if invites is not None and auth is not None:
        app.register_blueprint(invites_blueprint(invites, api_key))
    if shopping is not None:
        app.register_blueprint(shopping_blueprint(shopping))
    if family is not None:
        app.register_blueprint(family_blueprint(family))
    if events is not None:
        app.register_blueprint(events_blueprint(events))
    if school is not None:
        app.register_blueprint(school_blueprint(school))
    if locations is not None:
        app.register_blueprint(locations_blueprint(locations))
    on_member_removed = []
    if photo_ai is not None:
        key_permissions = [video_ai_worker.permissions] if video_ai_worker is not None else []
        app.register_blueprint(photo_insights_blueprint(photo_ai, photo_ai_worker, photo_ai_tagger, partner_lookup,
                                                        on_member_removed, key_permissions=key_permissions,
                                                        video_store=video_ai))
    if video_ai is not None:
        app.register_blueprint(video_insights_blueprint(video_ai, video_ai_worker, partner_lookup))
    if crashes is not None:
        app.register_blueprint(crashes_blueprint(crashes, crash_retracer.wake if crash_retracer else None))
    if family is not None and events is not None:
        family.events = events
        events.family = family
    stores = {
        name: store
        for name, store in (
            ("wall", wall), ("shopping", shopping), ("family", family), ("events", events),
            ("school", school), ("photo_ai", photo_ai), ("video_ai", video_ai), ("crashes", crashes),
            ("locations", locations),
        )
        if store is not None
    }
    evict_dashboard_member = register_dashboard(
        app, controller=controller, slideshow=slideshow, settings_json=settings_json, immich=immich,
        immich_health=immich_health, stores=stores, photo_ai=photo_ai, photo_ai_worker=photo_ai_worker,
        crashes=crashes, crash_retracer=crash_retracer, video_ai=video_ai, video_ai_worker=video_ai_worker,
        api_key_set=bool(api_key), data_dir=data_dir, clock=clock,
    )
    if callable(evict_dashboard_member):
        on_member_removed.append(evict_dashboard_member)
    return app


API_KEY_HEADER = "X-Picfort-Key"


# Wrong keys: after MAX_WRONG_KEYS from one address within WRONG_KEY_WINDOW seconds, that address
# gets 429 (even with the right key) until the window passes (T-072: the server is on the internet).
MAX_WRONG_KEYS = 10
WRONG_KEY_WINDOW = 15 * 60
MAX_WRONG_KEY_IPS = 1024


def require_api_key(app: Flask, api_key: str, open_paths=frozenset(), clock=time.monotonic):
    """Every request needs the server's key (for a server reachable from outside, e.g. a tunnel)."""
    expected = api_key.encode()
    wrong = {}  # address -> times of wrong keys within the window
    wrong_lock = threading.Lock()

    @app.before_request
    def check_api_key():
        if request.path in open_paths:
            return None
        now = clock()
        address = client_address()
        with wrong_lock:
            recent = [t for t in wrong.get(address, []) if now - t < WRONG_KEY_WINDOW]
            if recent:
                wrong[address] = recent
            else:
                wrong.pop(address, None)
            if len(recent) >= MAX_WRONG_KEYS:
                retry = math.ceil(WRONG_KEY_WINDOW - (now - recent[0]))
                return error("Too many wrong keys, try again later", 429, retry_after=retry)
        given = (request.headers.get(API_KEY_HEADER) or "").strip().encode()
        if given and hmac.compare_digest(given, expected):
            return None
        if given:
            with wrong_lock:
                if address not in wrong and len(wrong) >= MAX_WRONG_KEY_IPS:
                    # Prune expired entries first; if still full, drop the oldest entry.
                    for ip_key in list(wrong):
                        fresh = [t for t in wrong[ip_key] if now - t < WRONG_KEY_WINDOW]
                        if fresh:
                            wrong[ip_key] = fresh
                        else:
                            wrong.pop(ip_key, None)
                    if len(wrong) >= MAX_WRONG_KEY_IPS:
                        oldest = min(wrong, key=lambda k: wrong[k][-1])
                        wrong.pop(oldest, None)
                wrong.setdefault(address, []).append(now)
            log.warning("Wrong Picfort key from %s", address)
        resp, status = error("Missing or wrong Picfort server API key", 401)
        resp.headers["WWW-Authenticate"] = "Picfort-Key"
        return resp, status

    @app.after_request
    def private_cache(resp):
        # Behind a proxy such as Cloudflare: a public response (wall photos are cached for a
        # year) would be kept at the edge and served to anyone, without the key.
        resp.cache_control.public = False
        resp.cache_control.private = True
        return resp


# Family features: every call carries the caller's Immich token (ADR 0006, 0008). The frame
# endpoints stay open on the home network (ADR 0004).
AUTH_PREFIXES = (
    "/invites", "/wall", "/lists", "/receipts", "/spending", "/wishlist",
    "/events", "/school", "/family", "/photo-insights", "/video-insights", "/crashes",
    "/locations",
)


def needs_token(path: str) -> bool:
    return any(path == p or path.startswith(p + "/") for p in AUTH_PREFIXES)


def register_auth(app: Flask, auth: Authenticator):
    @app.before_request
    def authenticate():
        if not needs_token(request.path):
            return None
        try:
            g.user = auth.user(request.headers.get("Authorization"))
        except AuthError as e:
            resp, status = error(str(e), 401)
            resp.headers["WWW-Authenticate"] = "Bearer"
            return resp, status
        except AuthUnavailable as e:
            log.warning("Auth: %s", e)
            return error(str(e), 502)
        return None



log = logging.getLogger("server")

if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    config = frame.Config.from_env()
    if not config.immich_url or not config.immich_api_key:
        log.error("Set IMMICH_URL and IMMICH_API_KEY (in .env), then start the server again.")
        sys.exit(1)
    immich_client = ImmichClient(config.immich_url, config.immich_api_key)
    immich_state = immich_client.check()
    (log.info if immich_state == IMMICH_OK else log.error)(IMMICH_CHECK_LOG[immich_state], config.immich_url)
    photo_ai_config = PhotoAiConfig.from_env()
    # One Ollama, one analysis at a time: the photo and video AI workers share this lock (T-130).
    ollama_lock = threading.Lock()
    photo_ai_store = PhotoAiStore(os.environ.get("PHOTO_AI_DB_PATH", "photo_ai.db"))
    photo_ai_tagger = ImmichTagger(immich_client, enabled=photo_ai_config.tag_immich)
    photo_ai_worker = PhotoAiWorker(
        photo_ai_config,
        photo_ai_store,
        immich_client,
        OllamaAnalyzer(photo_ai_config.ollama_url, photo_ai_config.ollama_model),
        photo_ai_tagger,
        # Family members add their own keys in the app (T-104).
        client_factory=lambda key: ImmichClient(config.immich_url, key),
        ollama_lock=ollama_lock,
    )
    photo_ai_worker.start()
    video_ai_config = VideoAiConfig.from_env()
    video_ai_store = VideoAiStore(os.environ.get("VIDEO_AI_DB_PATH", "video_ai.db"))
    # Face matching (T-131): the LLM gate needs the describer, so both must be configured.
    face_index = None
    if video_ai_config.ml_url and video_ai_config.ollama_configured:
        face_index = PersonFaceIndex(
            FaceMatcher(video_ai_config.ml_url, video_ai_config.face_model, video_ai_config.face_max_distance),
            video_ai_store,
        )
    video_ai_worker = VideoAiWorker(
        video_ai_config,
        video_ai_store,
        # The same libraries as the photo AI: the server key, then members' own keys (ADR 0020).
        photo_ai_worker.libraries,
        Transcriber(video_ai_config.transcribe_url, video_ai_config.transcribe_model,
                    video_ai_config.language, timeout=video_ai_config.transcribe_timeout),
        VideoDescriber(video_ai_config.ollama_url, video_ai_config.ollama_model)
        if video_ai_config.ollama_configured else None,
        ollama_lock=ollama_lock,
        face_index=face_index,
    )
    video_ai_worker.start()
    frame_controller = FrameController(config, float(os.environ.get("FRAME_MIN_INTERVAL", "30")))
    show_slideshow = Slideshow(
        SettingsStore(os.environ.get("FRAME_STATE_PATH", "slideshow.json")),
        Picker(immich_client, photo_ai=photo_ai_store),
        show=frame_controller.try_show,
    )
    show_slideshow.start()
    family_wall = WallStore(os.environ.get("WALL_DB_PATH", "wall.db"),
                            os.environ.get("WALL_PHOTOS_PATH", "wall_photos"),
                            unfurl=wall_links.unfurl)
    shopping_store = ShoppingStore(
        os.environ.get("SHOPPING_DB_PATH", "shopping.db"),
        receipts_dir=os.environ.get("RECEIPTS_PATH", "receipts"),
        currency=os.environ.get("CURRENCY", "PLN"),
        wishlist_photos_dir=os.environ.get("WISHLIST_PHOTOS_PATH", "wishlist_photos"),
    )
    family_store = FamilyStore(os.environ.get("FAMILY_DB_PATH", "family.db"),
                               os.environ.get("PROFILE_PHOTOS_PATH", "profile_photos"))
    event_store = EventStore(os.environ.get("EVENTS_DB_PATH", "events.db"))
    school_store = SchoolStore(os.environ.get("SCHOOL_DB_PATH", "school.db"),
                               os.environ.get("CHILD_PHOTOS_PATH", "child_photos"))
    location_store = LocationStore(os.environ.get("LOCATIONS_DB_PATH", "locations.db"))
    crash_store = CrashStore(os.environ.get("CRASHES_DB_PATH", "crashes.db"))
    # Readable traces from release builds: their R8 mapping comes from the GitHub release (T-149).
    crash_retracer = CrashRetracer(crash_store, MappingCache.from_env())
    crash_retracer.start()
    wall_auth = Authenticator(immich_lookup(config.immich_url))
    api_key = os.environ.get("PICFORT_API_KEY", "").strip()
    if not api_key:
        log.info("PICFORT_API_KEY is not set: anyone who can reach this server can use it.")
    app = create_app(frame_controller, show_slideshow, immich_client, family_wall, wall_auth, api_key,
                     shopping_store, family_store, event_store, school_store,
                     photo_ai_store, photo_ai_worker, photo_ai_tagger,
                     partner_lookup=immich_partners(config.immich_url), crashes=crash_store,
                     video_ai=video_ai_store, video_ai_worker=video_ai_worker, invites=InviteStore(),
                     crash_retracer=crash_retracer, locations=location_store)
    port = int(os.environ.get("PORT", "5000"))
    log.info("Listening on port %s", port)
    # waitress, not Flask's development server: made for long-running use, and it handles
    # slow or broken clients without tying up the server.
    serve(app, host="0.0.0.0", port=port, threads=8, ident="picfort")
