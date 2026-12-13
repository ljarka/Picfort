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
from crashes import CrashStore
from dashboard import DASHBOARD_PAGE_PATH, register_dashboard
from auth import Authenticator, AuthError, AuthUnavailable, immich_lookup, immich_partners
from events import DEFAULT_LIMIT as EVENTS_DEFAULT_LIMIT, EventStore
from family import FamilyStore
from invites import InviteStore, TooManyWrongCodes
from immich import IMMICH_CHECK_LOG, IMMICH_OK, ImmichClient
from photo_ai import ImmichTagger, OllamaAnalyzer, PhotoAiConfig, PhotoAiStore, PhotoAiWorker
from shopping import ShoppingStore
from school import SchoolStore
from video_ai import Transcriber, VideoAiConfig, VideoAiStore, VideoAiWorker, VideoDescriber
from face_match import FaceMatcher, PersonFaceIndex
from slideshow import INTERVALS, MODES, Picker, SettingsStore, Slideshow, SlideshowSettings
from store import StoreError
import wall_links
from wall import DEFAULT_LIMIT, MAX_LIMIT, MAX_PHOTO_BYTES, WallError, WallStore

PHOTO_MIME_TYPES = {"jpg": "image/jpeg", "png": "image/png", "heic": "image/heic", "gif": "image/gif"}
UUID_RE = re.compile(r"^[0-9a-fA-F-]{36}$")
# Ids per POST /photo-insights/delete-batch (T-109).
DELETE_BATCH_MAX = 500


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


def error(message, status, **extra):
    resp = jsonify(status="error", message=message, **extra)
    if "retry_after" in extra:
        resp.headers["Retry-After"] = str(extra["retry_after"])
    return resp, status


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
               invites: InviteStore = None) -> Flask:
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
        register_wall(app, wall)
    if invites is not None and auth is not None:
        register_invites(app, invites, api_key)
    if shopping is not None:
        register_shopping(app, shopping)
    if family is not None:
        register_family(app, family)
    if events is not None:
        register_events(app, events)
    if school is not None:
        register_school(app, school)
    on_member_removed = []
    if photo_ai is not None:
        key_permissions = [video_ai_worker.permissions] if video_ai_worker is not None else []
        register_photo_insights(app, photo_ai, photo_ai_worker, photo_ai_tagger, partner_lookup, on_member_removed,
                                key_permissions=key_permissions, video_store=video_ai)
    if video_ai is not None:
        register_video_insights(app, video_ai, video_ai_worker, partner_lookup)
    if crashes is not None:
        register_crashes(app, crashes)
    if family is not None and events is not None:
        family.events = events
        events.family = family
    stores = {
        name: store
        for name, store in (
            ("wall", wall), ("shopping", shopping), ("family", family), ("events", events),
            ("school", school), ("photo_ai", photo_ai), ("video_ai", video_ai), ("crashes", crashes),
        )
        if store is not None
    }
    evict_dashboard_member = register_dashboard(
        app, controller=controller, slideshow=slideshow, settings_json=settings_json, immich=immich,
        immich_health=immich_health, stores=stores, photo_ai=photo_ai, photo_ai_worker=photo_ai_worker,
        crashes=crashes, video_ai=video_ai, video_ai_worker=video_ai_worker,
        browser_frame=bool(api_key), data_dir=data_dir, clock=clock,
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


def _is_trusted_proxy(addr: str | None) -> bool:
    """Trust CF-Connecting-IP only when the direct peer is loopback, private LAN, or explicitly opted in (T-108)."""
    if not addr:
        return False
    if os.environ.get("PICFORT_TRUST_PROXY", "").strip().lower() in ("1", "true", "yes"):
        return True
    try:
        ip = ipaddress.ip_address(addr.split("%", 1)[0])
    except ValueError:
        return False
    return ip.is_loopback or ip.is_private


def client_address() -> str:
    # Behind the Cloudflare tunnel every request comes from cloudflared; Cloudflare names the caller.
    remote = request.remote_addr or ""
    if _is_trusted_proxy(remote):
        cf_ip = (request.headers.get("CF-Connecting-IP") or "").strip()
        if cf_ip:
            return cf_ip
    return remote or "?"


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


JOIN_PATH = "/join"


def register_invites(app: Flask, invites: InviteStore, api_key: str):
    @app.route("/invites", methods=["POST"])
    def create_invite():
        return jsonify(invites.create(g.user.id, json_body())), 201

    @app.route("/invites", methods=["DELETE"])
    def withdraw_invite():
        invites.withdraw(g.user.id)
        return "", 204

    @app.route(JOIN_PATH, methods=["POST"])
    def join():
        body = request.get_json(silent=True)
        code = body.get("code") if isinstance(body, dict) else None
        try:
            payload = invites.redeem(code, client_address())
        except TooManyWrongCodes as e:
            return error(str(e), 429, retry_after=e.retry_after)
        log.info("Invite redeemed from %s", client_address())
        return jsonify(
            immich_url=payload["immich_url"],
            immich_home_url=payload["immich_home_url"],
            api_key=api_key,
            servers=payload["servers"],
        )


def json_body() -> dict:
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        raise StoreError("The body must be a JSON object")
    return body


def register_shopping(app: Flask, shopping: ShoppingStore):
    @app.route("/lists", methods=["GET"])
    def get_lists():
        return jsonify(shopping.lists(archived=request.args.get("archived") == "1"))

    @app.route("/lists", methods=["POST"])
    def create_list():
        body = json_body()
        return jsonify(shopping.create(g.user.id, body.get("title"), body.get("items"))), 201

    @app.route("/lists/<int:list_id>", methods=["GET"])
    def get_list(list_id):
        lst = shopping.get(list_id)
        etag = f"{lst['id']}-{lst['revision']}"
        if request.if_none_match.contains(etag):
            resp = app.response_class(status=304)
        else:
            resp = jsonify(lst)
        resp.set_etag(etag)
        return resp

    @app.route("/lists/<int:list_id>", methods=["PATCH"])
    def update_list(list_id):
        return jsonify(shopping.update(list_id, json_body()))

    @app.route("/lists/<int:list_id>", methods=["DELETE"])
    def delete_list(list_id):
        shopping.delete(list_id, g.user.id)
        return "", 204

    @app.route("/lists/<int:list_id>/uncheck-all", methods=["POST"])
    def uncheck_all(list_id):
        return jsonify(shopping.uncheck_all(list_id))

    @app.route("/lists/<int:list_id>/delete-checked", methods=["POST"])
    def delete_checked(list_id):
        return jsonify(shopping.delete_checked(list_id))

    @app.route("/lists/<int:list_id>/items", methods=["POST"])
    def add_item(list_id):
        return jsonify(shopping.add_item(list_id, g.user.id, json_body())), 201

    @app.route("/lists/<int:list_id>/items/<int:item_id>", methods=["PATCH"])
    def update_item(list_id, item_id):
        return jsonify(shopping.update_item(list_id, item_id, g.user.id, json_body()))

    @app.route("/lists/<int:list_id>/items/<int:item_id>", methods=["DELETE"])
    def delete_item(list_id, item_id):
        shopping.delete_item(list_id, item_id)
        return "", 204

    # Receipts and spending (T-020)

    @app.route("/receipts", methods=["GET"])
    def get_receipts():
        month = request.args.get("month")
        raw_list_id = request.args.get("list_id")
        list_id = None
        if raw_list_id is not None:
            try:
                list_id = int(raw_list_id)
            except ValueError:
                raise StoreError("list_id must be an integer")
        return jsonify(shopping.receipts(month=month, list_id=list_id))

    @app.route("/receipts", methods=["POST"])
    def create_receipt():
        upload = request.files.get("photo")
        photo = upload.read() if upload and upload.filename else None
        raw_list_id = request.form.get("list_id")
        list_id = None
        if raw_list_id is not None and raw_list_id != "":
            try:
                list_id = int(raw_list_id)
            except ValueError:
                raise StoreError("list_id must be an integer")
        payer_id = request.form.get("payer_id")
        if payer_id == "":
            raise StoreError("payer_id must not be empty")
        raw_total = request.form.get("total_minor")
        total_minor = None
        if raw_total is not None and raw_total != "":
            try:
                total_minor = int(raw_total)
            except ValueError:
                raise StoreError("total_minor must be an integer")
        receipt = shopping.create_receipt(
            g.user.id,
            photo,
            request.form.get("date"),
            list_id=list_id,
            payer_id=payer_id,
            shop=request.form.get("shop"),
            total_minor=total_minor,
        )
        return jsonify(receipt), 201

    @app.route("/receipts/<int:receipt_id>", methods=["GET"])
    def get_receipt(receipt_id):
        return jsonify(shopping.get_receipt(receipt_id))

    @app.route("/receipts/<int:receipt_id>", methods=["PATCH"])
    def update_receipt(receipt_id):
        return jsonify(shopping.update_receipt(receipt_id, json_body()))

    @app.route("/receipts/<int:receipt_id>", methods=["DELETE"])
    def delete_receipt(receipt_id):
        shopping.delete_receipt(receipt_id, g.user.id)
        return "", 204

    @app.route("/receipts/photo/<filename>")
    def receipt_photo(filename):
        return _send_private_photo(shopping.receipt_photo_path(filename), filename)

    @app.route("/spending", methods=["GET"])
    def get_spending():
        return jsonify(shopping.spending(request.args.get("from"), request.args.get("to")))

    # Wishlist (T-041)

    @app.route("/wishlist/preview", methods=["POST"])
    def preview_wishlist():
        body = json_body()
        return jsonify(shopping.preview_wishlist_url(body.get("url")))

    @app.route("/wishlist", methods=["GET"])
    def get_wishlist():
        raw_event_id = request.args.get("event_id")
        event_id = None
        if raw_event_id is not None:
            try:
                event_id = int(raw_event_id)
            except ValueError:
                raise StoreError("event_id must be an integer")
        raw_bought = request.args.get("bought")
        bought = None
        if raw_bought is not None:
            if raw_bought not in ("0", "1"):
                raise StoreError("bought must be 0 or 1")
            bought = raw_bought == "1"
        return jsonify(items=shopping.wishlist(event_id=event_id, bought=bought))

    @app.route("/wishlist", methods=["POST"])
    def create_wishlist_item():
        return jsonify(shopping.create_wishlist_item(g.user.id, json_body())), 201

    @app.route("/wishlist/<int:item_id>", methods=["PATCH"])
    def update_wishlist_item(item_id):
        return jsonify(shopping.update_wishlist_item(item_id, json_body()))

    @app.route("/wishlist/<int:item_id>", methods=["DELETE"])
    def delete_wishlist_item(item_id):
        shopping.delete_wishlist_item(item_id, g.user.id)
        return "", 204

    @app.route("/wishlist/<int:item_id>/photo", methods=["PUT"])
    def put_wishlist_photo(item_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(shopping.set_wishlist_photo(item_id, data))

    @app.route("/wishlist/photo/<filename>")
    def wishlist_photo(filename):
        return _send_private_photo(shopping.wishlist_photo_path(filename), filename)


def register_family(app: Flask, family: FamilyStore):
    @app.route("/family", methods=["GET"])
    def get_family():
        return jsonify(profiles=family.profiles())

    @app.route("/family/people", methods=["GET"])
    def get_my_family_people():
        return jsonify(people=family.my_people(g.user.id))

    @app.route("/family/<user_id>/person", methods=["PUT"])
    def link_family_person(user_id):
        return jsonify(family.link_person(user_id, g.user.id, json_body()))

    @app.route("/family/<user_id>/person", methods=["DELETE"])
    def unlink_family_person(user_id):
        family.unlink_person(user_id, g.user.id)
        return "", 204

    @app.route("/family/members", methods=["POST"])
    def add_family_member():
        return jsonify(family.add_member(g.user.id, json_body())), 201

    @app.route("/family/<user_id>", methods=["DELETE"])
    def delete_family_member(user_id):
        family.delete_member(user_id)
        return "", 204

    @app.route("/family/<user_id>", methods=["PATCH"])
    def update_family_member(user_id):
        return jsonify(family.update(user_id, g.user.id, json_body()))

    @app.route("/family/<user_id>/photo", methods=["PUT"])
    def put_family_photo(user_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(family.set_photo(user_id, g.user.id, data))

    @app.route("/family/<user_id>/photo", methods=["DELETE"])
    def delete_family_photo(user_id):
        family.delete_photo(user_id, g.user.id)
        return "", 204

    @app.route("/family/photo/<filename>")
    def family_photo(filename):
        path = family.photo_path(filename)
        if path is None:
            return error("Photo not found", 404)
        mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]
        resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
        resp.cache_control.private = True
        resp.cache_control.public = False
        return resp


def _int_arg(name: str, default: int) -> int:
    raw = request.args.get(name)
    if raw is None:
        return default
    try:
        return int(raw)
    except ValueError:
        raise StoreError(f"{name} must be a number")


def register_events(app: Flask, events: EventStore):
    @app.route("/events", methods=["GET"])
    def get_events():
        after = request.args.get("after")
        before = request.args.get("before")
        if (after is None) == (before is None):
            raise StoreError("Specify either after or before")
        if after is not None:
            return jsonify(events.upcoming(after))
        limit = _int_arg("limit", EVENTS_DEFAULT_LIMIT)
        offset = _int_arg("offset", 0)
        return jsonify(events.past(before, limit=limit, offset=offset))

    @app.route("/events", methods=["POST"])
    def create_event():
        body = json_body()
        if "kind" in body or "member_id" in body:
            return error("kind and member_id are managed by the server", 400)
        return jsonify(events.create(g.user.id, body)), 201

    @app.route("/events/<int:event_id>", methods=["GET"])
    def get_event(event_id):
        return jsonify(events.get(event_id, on=request.args.get("on")))

    @app.route("/events/<int:event_id>", methods=["PATCH"])
    def update_event(event_id):
        return jsonify(events.update(event_id, json_body()))

    @app.route("/events/<int:event_id>", methods=["DELETE"])
    def delete_event(event_id):
        events.delete(event_id, g.user.id)
        return "", 204


def register_school(app: Flask, school: SchoolStore):
    @app.route("/school", methods=["GET"])
    def get_school():
        return jsonify(children=school.children(g.user.id))

    @app.route("/school/children", methods=["POST"])
    def create_child():
        return jsonify(school.create_child(g.user.id, json_body())), 201

    @app.route("/school/children/<int:child_id>", methods=["PATCH"])
    def update_child(child_id):
        return jsonify(school.update_child(child_id, g.user.id, json_body()))

    @app.route("/school/children/<int:child_id>", methods=["DELETE"])
    def delete_child(child_id):
        school.delete_child(child_id)
        return "", 204

    @app.route("/school/children/<int:child_id>/photo", methods=["PUT"])
    def put_child_photo(child_id):
        upload = request.files.get("photo")
        data = upload.read() if upload and upload.filename else b""
        return jsonify(school.set_photo(child_id, g.user.id, data))

    @app.route("/school/children/<int:child_id>/photo", methods=["DELETE"])
    def delete_child_photo(child_id):
        school.delete_photo(child_id)
        return "", 204

    @app.route("/school/children/photo/<filename>")
    def child_photo(filename):
        path = school.photo_path(filename)
        if path is None:
            return error("Photo not found", 404)
        mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]
        resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
        resp.cache_control.private = True
        resp.cache_control.public = False
        return resp

    @app.route("/school/children/<int:child_id>/person", methods=["PUT"])
    def link_child_person(child_id):
        return jsonify(school.link_person(child_id, g.user.id, json_body()))

    @app.route("/school/children/<int:child_id>/person", methods=["DELETE"])
    def unlink_child_person(child_id):
        school.unlink_person(child_id, g.user.id)
        return "", 204

    @app.route("/school/children/<int:child_id>/periods", methods=["PUT"])
    def put_periods(child_id):
        return jsonify(school.set_periods(child_id, g.user.id, request.get_json(silent=True)))

    @app.route("/school/children/<int:child_id>/copy-periods", methods=["POST"])
    def copy_periods(child_id):
        return jsonify(school.copy_periods(child_id, g.user.id, json_body()))

    @app.route("/school/children/<int:child_id>/entries", methods=["POST"])
    def create_entry(child_id):
        return jsonify(school.create_entry(child_id, g.user.id, json_body())), 201

    @app.route("/school/children/<int:child_id>/entries/<int:entry_id>", methods=["PATCH"])
    def update_entry(child_id, entry_id):
        return jsonify(school.update_entry(child_id, entry_id, g.user.id, json_body()))

    @app.route("/school/children/<int:child_id>/entries/<int:entry_id>", methods=["DELETE"])
    def delete_entry(child_id, entry_id):
        school.delete_entry(child_id, entry_id)
        return "", 204

    @app.route("/school/children/<int:child_id>/copy-day", methods=["POST"])
    def copy_day(child_id):
        return jsonify(school.copy_day(child_id, g.user.id, json_body()))


def _send_private_photo(path, filename: str):
    if path is None:
        return error("Photo not found", 404)
    # Names are random and never reused, so the file can be cached for good (privately: it needs a login).
    mimetype = PHOTO_MIME_TYPES[filename.rsplit(".", 1)[1]]  # Python 3.11 doesn't know .heic
    resp = send_file(os.path.abspath(path), mimetype=mimetype, max_age=365 * 24 * 3600)
    resp.cache_control.private = True
    resp.cache_control.public = False
    return resp


def register_wall(app: Flask, wall: WallStore):
    @app.errorhandler(RequestEntityTooLarge)
    def too_large(_):
        return error("The photo is larger than 10 MB", 413)

    def own_post(post_id):
        """(post, None) if it exists and belongs to the caller, else (None, error response)."""
        post = wall.get(post_id)
        if post is None:
            return None, error("Post not found", 404)
        if post["author_id"] != g.user.id:
            return None, error("Only the author can change this post", 403)
        return post, None

    @app.route("/wall", methods=["GET"])
    def list_posts():
        try:
            limit = int(request.args.get("limit", DEFAULT_LIMIT))
        except ValueError:
            return error("limit must be a number", 400)
        if not 1 <= limit <= MAX_LIMIT:
            return error(f"limit must be between 1 and {MAX_LIMIT}", 400)
        return jsonify(wall.list(limit))

    @app.route("/wall", methods=["POST"])
    def create_post():
        upload = request.files.get("photo")
        photo = upload.read() if upload and upload.filename else None
        try:
            post = wall.create(g.user.id, g.user.name, request.form.get("text"), photo)
        except WallError as e:
            return error(str(e), e.status)
        log.info("Wall post %s by %s", post["id"], post["author"])
        return jsonify(post), 201

    @app.route("/wall/<int:post_id>", methods=["DELETE"])
    def delete_post(post_id):
        _, failure = own_post(post_id)
        if failure:
            return failure
        wall.delete(post_id)
        return "", 204

    @app.route("/wall/<int:post_id>/pin", methods=["PUT"])
    def pin_post(post_id):
        _, failure = own_post(post_id)
        if failure:
            return failure
        return jsonify(wall.toggle_pin(post_id))

    @app.route("/wall/<int:post_id>/reactions", methods=["PUT"])
    def add_reaction(post_id):
        post = wall.react(post_id, g.user.id, g.user.name, json_body().get("emoji"))
        return jsonify(post) if post else error("Post not found", 404)

    @app.route("/wall/<int:post_id>/reactions", methods=["DELETE"])
    def remove_reaction(post_id):
        post = wall.unreact(post_id, g.user.id, request.args.get("emoji"))
        return jsonify(post) if post else error("Post not found", 404)

    @app.route("/wall/first-reactions", methods=["GET"])
    def first_reactions():
        return jsonify(items=wall.first_reactions(g.user.id, request.args.get("since")))

    @app.route("/wall/<int:post_id>/comments", methods=["GET"])
    def list_comments(post_id):
        comments = wall.comments(post_id)
        return jsonify(items=comments) if comments is not None else error("Post not found", 404)

    @app.route("/wall/<int:post_id>/comments", methods=["POST"])
    def add_comment(post_id):
        try:
            comment = wall.add_comment(post_id, g.user.id, g.user.name, json_body().get("text"))
        except WallError as e:
            return error(str(e), e.status)
        return (jsonify(comment), 201) if comment else error("Post not found", 404)

    @app.route("/wall/<int:post_id>/comments/<int:comment_id>", methods=["DELETE"])
    def delete_comment(post_id, comment_id):
        try:
            wall.delete_comment(post_id, comment_id, g.user.id)
        except WallError as e:
            return error(str(e), e.status)
        return "", 204

    @app.route("/wall/new-comments", methods=["GET"])
    def new_comments():
        try:
            return jsonify(items=wall.new_comments(g.user.id, request.args.get("since")))
        except WallError as e:
            return error(str(e), e.status)

    @app.route("/wall/photo/<filename>")
    def wall_photo(filename):
        return _send_private_photo(wall.photo_path(filename), filename)


MAX_VIDEO_INSIGHTS_BATCH = 200


def register_video_insights(app: Flask, store: VideoAiStore, worker: VideoAiWorker = None, partner_lookup=None):
    """Transcripts of videos (ADR 0022, T-122): the caller's own videos and their Immich partners'
    (whose videos are in the caller's timeline). Descriptions live only in Immich (T-124)."""

    def my_owners() -> set[str]:
        owners = {g.user.id}
        if partner_lookup is not None:
            try:
                owners |= set(partner_lookup(request.headers.get("Authorization", "")))
            except Exception as e:
                log.warning("Partner lookup failed: %s", e)
        return owners

    @app.route("/video-insights/status", methods=["GET"])
    def video_insights_status():
        cfg = worker.config if worker else None
        return jsonify({
            "enabled": bool(worker and worker.enabled),
            "transcription_configured": bool(cfg and cfg.enabled),
            "ollama_configured": bool(cfg and cfg.ollama_configured),
            "problem": worker.problem if worker else None,
            "running": bool(worker and worker.running),
            **store.stats(owner_id=g.user.id),
        })

    @app.route("/video-insights/batch", methods=["POST"])
    def video_insights_batch():
        ids = json_body().get("asset_ids")
        if not isinstance(ids, list) or not all(isinstance(i, str) for i in ids):
            return error("asset_ids must be a list of asset ids", 400)
        if len(ids) > MAX_VIDEO_INSIGHTS_BATCH:
            return error(f"At most {MAX_VIDEO_INSIGHTS_BATCH} asset_ids per request", 400)
        return jsonify(items=store.batch(list(dict.fromkeys(ids)), my_owners()))

    @app.route("/video-insights/<asset_id>", methods=["GET"])
    def video_insight(asset_id):
        item = store.get(asset_id, my_owners())
        if item is None:
            return error("Not analyzed yet", 404)
        return jsonify(item)

    @app.route("/video-insights/<asset_id>/retry", methods=["POST"])
    def video_insight_retry(asset_id):
        """Forgets the caller's own video's result or failures, so the next cycle analyzes it again."""
        if store.owner_of(asset_id) != g.user.id:
            return error("No result or failure for this video of yours", 404)
        store.forget(asset_id)
        return jsonify(status="queued")


def register_photo_insights(app: Flask, store: PhotoAiStore, worker: PhotoAiWorker = None,
                            tagger: ImmichTagger = None, partner_lookup=None, on_member_removed=None,
                            key_permissions=(), video_store: VideoAiStore = None):
    """`partner_lookup(token)`: ids of users who share their library with the caller (Immich
    partners); None: labels are limited to the caller's own photos (T-104)."""

    def my_owners() -> set[str]:
        owners = {g.user.id}
        if partner_lookup is not None:
            try:
                owners |= set(partner_lookup(request.headers.get("Authorization", "")))
            except Exception as e:
                log.warning("Partner lookup failed: %s", e)
        return owners

    def my_library() -> dict:
        me = g.user.id
        row = next((k for k in store.library_keys() if k["user_id"] == me), None)
        via_server = bool(worker and worker.server_user_id() == me)
        images = None
        try:
            if row and worker and worker.client_factory:
                images = worker.client_factory(row["api_key"]).asset_statistics().get("images")
            elif via_server:
                images = worker.immich.asset_statistics().get("images")
        except Exception:
            images = None
        return {
            "ai_enabled": bool(worker and worker.config.enabled),
            "enabled": row is not None,
            "via_server": via_server,
            "key_id": row["key_id"] if row else "",
            "analyzed": store.owned_counts().get(me, 0),
            "images": images,
            "last_error": (row["last_error"] or None) if row else None,
            # Refused by Immich on this member's own key (T-141): the app offers to renew the key.
            "missing_permissions": sorted({p for perms in key_permissions for p in perms.missing_for(me)})
            if row else [],
        }

    @app.route("/photo-insights/my-library", methods=["GET"])
    def photo_insights_my_library():
        """Whether the caller's own Immich library is analyzed and tagged (T-104)."""
        return jsonify(my_library())

    @app.route("/photo-insights/my-library", methods=["PUT"])
    def photo_insights_add_my_library():
        """The caller's own Immich API key, so the worker analyzes and tags their library (T-104).

        Checked against Immich: it must belong to the caller. Stored on the server, never returned.
        """
        if worker is None or worker.client_factory is None:
            return error("Photo AI is not set up on this server", 404)
        body = json_body()
        api_key = str(body.get("api_key") or "").strip()
        key_id = str(body.get("key_id") or "").strip()
        if not api_key:
            return error("api_key is required", 400)
        try:
            owner = worker.client_factory(api_key).me()
        except requests.HTTPError:
            return error("Immich rejected this API key (it needs user.read, asset.read, asset.view and tag.*)", 400)
        except requests.RequestException as e:
            return error(f"Could not reach Immich: {e}", 502)
        if owner.get("id") != g.user.id:
            return error("This API key belongs to another Immich user", 403)
        store.set_library_key(g.user.id, g.user.name, api_key, key_id)
        for perms in key_permissions:
            perms.forget_owner(g.user.id)
        log.info("Photo AI: %s added their library", g.user.name)
        return jsonify(my_library())

    @app.route("/photo-insights/my-library", methods=["DELETE"])
    def photo_insights_remove_my_library():
        """Forgets the caller's key; answers its Immich key id so the app can delete it there."""
        key_id = store.delete_library_key(g.user.id)
        if key_id is None:
            return error("No key stored for you", 404)
        if worker is not None:
            worker.evict_member(g.user.id)
        for perms in key_permissions:
            perms.forget_owner(g.user.id)
        for cb in (on_member_removed or ()):
            cb(g.user.id)
        log.info("Photo AI: %s removed their library", g.user.name)
        return jsonify(key_id=key_id)

    @app.route("/photo-insights/status", methods=["GET"])
    def photo_insights_status():
        stats = store.stats(owner_id=g.user.id)
        corrupted = store.corrupted_count(owner_id=g.user.id)
        if video_store is not None:
            corrupted += video_store.corrupted_count(owner_id=g.user.id)
        stats["cleanup_count"] = stats.get("cleanup_count", 0) + corrupted
        return jsonify({
            "enabled": bool(worker and worker.config.enabled),
            "model": worker.config.ollama_model if worker else "",
            "running": bool(worker and worker.running),
            "last_error": worker.last_error if worker else None,
            "corrupted_count": corrupted,
            **stats,
        })

    @app.route("/photo-insights/labels", methods=["GET"])
    def photo_insights_labels():
        """Analyzed assets the caller can see, as [id, category, sensitive 0/1], compact for the app's
        cache (T-102): their own and their Immich partners' (T-104)."""
        rows = store.labels_for_owners(my_owners())
        items = sorted([asset_id, category, 1 if sensitive else 0] for asset_id, category, sensitive in rows)
        # Content hash (T-109): an unchanged set answers 304, so the app skips the download and
        # its Room rebuild. Per caller, since each sees their own and partners' photos.
        etag = hashlib.sha256(json.dumps(items, separators=(",", ":")).encode()).hexdigest()[:20]
        if request.if_none_match.contains(etag):
            resp = app.response_class(status=304)
        else:
            resp = jsonify(items=items, count=len(items))
        resp.set_etag(etag)
        return resp

    @app.route("/photo-insights/cleanup", methods=["GET"])
    def photo_insights_cleanup():
        kind = request.args.get("filter", "all")
        if kind not in ("all", "low_quality", "documents", "sensitive", "corrupted"):
            return error("filter must be all, low_quality, documents, sensitive or corrupted", 400)
        try:
            limit = int(request.args.get("limit", "100"))
        except ValueError:
            return error("limit must be an integer", 400)
        if kind == "corrupted":
            capped = max(1, min(500, limit))
            items = store.list_corrupted(owner_id=g.user.id, limit=capped)
            if video_store is not None:
                items.extend(video_store.list_corrupted(owner_id=g.user.id, limit=capped))
            items.sort(key=lambda item: item.get("analyzed_at") or "", reverse=True)
            return jsonify(items=items[:capped])
        items = store.list_cleanup(kind=kind, limit=limit, owner_id=g.user.id)
        if kind in ("all", "low_quality"):
            capped = max(1, min(500, limit))
            corrupted = store.list_corrupted(owner_id=g.user.id, limit=capped)
            if video_store is not None:
                corrupted.extend(video_store.list_corrupted(owner_id=g.user.id, limit=capped))
            corrupted.sort(key=lambda item: item.get("analyzed_at") or "", reverse=True)
            seen = {i["asset_id"] for i in corrupted}
            items = [*corrupted, *(i for i in items if i["asset_id"] not in seen)][:capped]
        return jsonify(items=items)

    @app.route("/photo-insights/<asset_id>/dismiss", methods=["POST"])
    def photo_insights_dismiss(asset_id):
        if not UUID_RE.match(asset_id):
            return error("asset_id must be a UUID", 400)
        owner = store.owner_of(asset_id)
        if owner is not None:
            if owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            dismissed = store.dismiss(asset_id)
            if not dismissed:
                return error("Photo insight not found", 404)
            # Only the owner's key may untag it in Immich (T-104).
            owner_tagger = worker.tagger_for_asset(asset_id) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, dismissed.get("tags_applied"))
            return jsonify(status="dismissed", asset_id=asset_id)
        photo_fail_owner = store.failure_owner_of(asset_id)
        if photo_fail_owner is not None:
            if photo_fail_owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            store.dismiss_failure(asset_id)
            owner_tagger = worker.tagger_for_owner(photo_fail_owner) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, ["ai/cleanup/low-quality"])
            return jsonify(status="dismissed", asset_id=asset_id)
        video_fail_owner = video_store.failure_owner_of(asset_id) if video_store is not None else None
        if video_fail_owner is not None:
            if video_fail_owner != g.user.id:
                return error("Only the photo owner can dismiss this item", 403)
            video_store.dismiss_failure(asset_id)
            owner_tagger = worker.tagger_for_owner(video_fail_owner) if worker is not None else tagger
            if owner_tagger is not None:
                owner_tagger.remove_cleanup_tags(asset_id, ["ai/cleanup/low-quality"])
            return jsonify(status="dismissed", asset_id=asset_id)
        return error("Photo insight not found", 404)

    @app.route("/photo-insights/<asset_id>", methods=["DELETE"])
    def photo_insights_delete(asset_id):
        if not UUID_RE.match(asset_id):
            return error("asset_id must be a UUID", 400)
        owner = store.owner_of(asset_id)
        if owner is None:
            owner = store.failure_owner_of(asset_id)
        if owner is None and video_store is not None:
            owner = video_store.failure_owner_of(asset_id)
        if owner is not None and owner != g.user.id:
            return error("Only the photo owner can delete this item", 403)
        store.delete(asset_id)
        store.delete_failure(asset_id)
        store.remove_asset_from_similar_groups(asset_id)
        if video_store is not None:
            video_store.delete_failure(asset_id)
        return "", 204

    @app.route("/photo-insights/delete-batch", methods=["POST"])
    def photo_insights_delete_batch():
        """Like DELETE /photo-insights/<id> for up to DELETE_BATCH_MAX ids in one call (T-109):
        Clean up trashing many photos at once. Others' photos are skipped and listed, not fatal."""
        ids = json_body().get("asset_ids")
        if not isinstance(ids, list) or not all(isinstance(i, str) and UUID_RE.match(i) for i in ids):
            return error("asset_ids must be a list of UUIDs", 400)
        if len(ids) > DELETE_BATCH_MAX:
            return error(f"at most {DELETE_BATCH_MAX} asset_ids per call", 400)
        ids = list(dict.fromkeys(ids))
        owners = store.owners_of(ids)
        for asset_id, owner in store.failure_owners_of(ids).items():
            owners.setdefault(asset_id, owner)
        if video_store is not None:
            for asset_id, owner in video_store.failure_owners_of(ids).items():
                owners.setdefault(asset_id, owner)
        forbidden = [i for i in ids if i in owners and owners[i] != g.user.id]
        deleted = [i for i in ids if i not in forbidden]
        for asset_id in deleted:
            store.delete(asset_id)
            store.delete_failure(asset_id)
            store.remove_asset_from_similar_groups(asset_id)
            if video_store is not None:
                video_store.delete_failure(asset_id)
        return jsonify(deleted=len(deleted), forbidden=forbidden)

    @app.route("/photo-insights/similar", methods=["GET"])
    def photo_insights_similar():
        try:
            limit = int(request.args.get("limit", "50"))
        except ValueError:
            return error("limit must be an integer", 400)
        return jsonify(items=store.list_similar_groups(owner_id=g.user.id, limit=limit))

    @app.route("/photo-insights/similar/<group_key>/dismiss", methods=["POST"])
    def photo_insights_dismiss_similar(group_key):
        owner = store.similar_group_owner(group_key)
        if owner is None:
            return error("Similar group not found", 404)
        if owner != g.user.id:
            return error("Only the owner can dismiss this group", 403)
        store.set_similar_group_status(group_key, "dismissed", owner_id=g.user.id)
        return jsonify(status="dismissed", group_key=group_key)

    @app.route("/photo-insights/similar/<group_key>/resolve", methods=["POST"])
    def photo_insights_resolve_similar(group_key):
        owner = store.similar_group_owner(group_key)
        if owner is None:
            return error("Similar group not found", 404)
        if owner != g.user.id:
            return error("Only the owner can update this group", 403)
        store.set_similar_group_status(group_key, "resolved", owner_id=g.user.id)
        return jsonify(status="resolved", group_key=group_key)

    @app.route("/photo-insights/album-suggestions", methods=["GET"])
    def photo_insights_album_suggestions():
        if worker is not None:
            server_uid = worker.server_user_id()
            if server_uid:
                store.claim_unowned_album_suggestions(server_uid)
        return jsonify(items=store.list_album_suggestions(owner_id=g.user.id))

    @app.route("/photo-insights/album-suggestions/<path:cluster_key>/dismiss", methods=["POST"])
    def photo_insights_dismiss_album(cluster_key):
        owner = store.album_suggestion_owner(cluster_key)
        if owner is None:
            return error("Album suggestion not found", 404)
        if owner != g.user.id:
            return error("Only the owner can dismiss this album suggestion", 403)
        store.set_album_suggestion_status(cluster_key, "dismissed", owner_id=g.user.id)
        return jsonify(status="dismissed", cluster_key=cluster_key)

    @app.route("/photo-insights/album-suggestions/<path:cluster_key>/created", methods=["POST"])
    def photo_insights_created_album(cluster_key):
        owner = store.album_suggestion_owner(cluster_key)
        if owner is None:
            return error("Album suggestion not found", 404)
        if owner != g.user.id:
            return error("Only the owner can update this album suggestion", 403)
        store.set_album_suggestion_status(cluster_key, "created", owner_id=g.user.id)
        return jsonify(status="created", cluster_key=cluster_key)


def register_crashes(app: Flask, crashes: CrashStore):
    @app.route("/crashes", methods=["POST"])
    def post_crashes():
        body = json_body()
        accepted = crashes.add_batch(g.user.id, body.get("reports"))
        return jsonify(accepted=accepted), 201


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
    crash_store = CrashStore(os.environ.get("CRASHES_DB_PATH", "crashes.db"))
    wall_auth = Authenticator(immich_lookup(config.immich_url))
    api_key = os.environ.get("PICFORT_API_KEY", "").strip()
    if not api_key:
        log.info("PICFORT_API_KEY is not set: anyone who can reach this server can use it.")
    app = create_app(frame_controller, show_slideshow, immich_client, family_wall, wall_auth, api_key,
                     shopping_store, family_store, event_store, school_store,
                     photo_ai_store, photo_ai_worker, photo_ai_tagger,
                     partner_lookup=immich_partners(config.immich_url), crashes=crash_store,
                     video_ai=video_ai_store, video_ai_worker=video_ai_worker, invites=InviteStore())
    port = int(os.environ.get("PORT", "5000"))
    log.info("Listening on port %s", port)
    # waitress, not Flask's development server: made for long-running use, and it handles
    # slow or broken clients without tying up the server.
    serve(app, host="0.0.0.0", port=port, threads=8, ident="picfort")
