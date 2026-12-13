"""One-time invites for joining the family from a QR code (T-148, ADR 0026).

A signed-in phone creates an invite with what only it knows: the Immich address it uses and the
addresses and keys of servers its features talk to on their own (`servers`, e.g. the school
journal; never read here). The QR carries the Picfort address and the code. The new phone, which
has no API key and no Immich token yet, redeems the code once at the open `POST /join` and gets
that payload plus this server's `PICFORT_API_KEY`.

Invites live in memory: the server is one process, and a restart only drops open invites.
"""

import secrets
import threading
import time
import urllib.parse
from datetime import datetime, timezone

from store import StoreError

INVITE_TTL_SECONDS = 15 * 60
MAX_SERVERS = 10
MAX_FIELD_LENGTH = 2048
# Wrong codes: like wrong API keys, MAX_WRONG_CODES per address within WRONG_CODE_WINDOW → 429.
MAX_WRONG_CODES = 10
WRONG_CODE_WINDOW = 15 * 60
MAX_TRACKED_ADDRESSES = 1024


class TooManyWrongCodes(StoreError):
    def __init__(self, retry_after: int):
        super().__init__("Too many wrong invite codes, try again later", status=429)
        self.retry_after = retry_after


def _iso(t: float) -> str:
    return datetime.fromtimestamp(t, timezone.utc).isoformat().replace("+00:00", "Z")


def _text(value, name: str, required: bool = True) -> str:
    if value is None and not required:
        return ""
    if not isinstance(value, str) or len(value) > MAX_FIELD_LENGTH or (required and not value.strip()):
        raise StoreError(f"`{name}` must be a non-empty string")
    return value.strip()


def _http_url(value, name: str) -> str:
    url = _text(value, name)
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise StoreError(f"`{name}` must be an http(s) address")
    return url


def validate_payload(body: dict) -> dict:
    """`{immich_url, immich_home_url?, servers: {id: {url, key}}}` as sent by the inviting phone."""
    servers = body.get("servers") or {}
    if not isinstance(servers, dict) or len(servers) > MAX_SERVERS:
        raise StoreError(f"`servers` must be an object with at most {MAX_SERVERS} entries")
    clean = {}
    for server_id, server in servers.items():
        if not isinstance(server, dict):
            raise StoreError("Each server must be an object {url, key}")
        clean[_text(server_id, "servers id")] = {
            "url": _http_url(server.get("url"), f"servers.{server_id}.url"),
            "key": _text(server.get("key"), f"servers.{server_id}.key", required=False),
        }
    raw_home = _text(body.get("immich_home_url"), "immich_home_url", required=False)
    home_url = _http_url(raw_home, "immich_home_url") if raw_home else ""
    return {
        "immich_url": _http_url(body.get("immich_url"), "immich_url"),
        "immich_home_url": home_url,
        "servers": clean,
    }


class InviteStore:
    def __init__(self, clock=time.time):
        self.clock = clock
        self._lock = threading.Lock()
        self._invites = {}  # code -> (expires_at, user_id, payload)
        self._wrong = {}  # address -> times of wrong codes within the window

    def create(self, user_id: str, body: dict) -> dict:
        """A new invite for [user_id]; their previous open invite stops working."""
        payload = validate_payload(body)
        now = self.clock()
        code = secrets.token_urlsafe(24)
        with self._lock:
            self._drop_expired(now)
            for old in [c for c, (_, uid, _) in self._invites.items() if uid == user_id]:
                del self._invites[old]
            self._invites[code] = (now + INVITE_TTL_SECONDS, user_id, payload)
        return {"code": code, "expires_at": _iso(now + INVITE_TTL_SECONDS), "ttl_seconds": INVITE_TTL_SECONDS}

    def withdraw(self, user_id: str) -> None:
        with self._lock:
            for code in [c for c, (_, uid, _) in self._invites.items() if uid == user_id]:
                del self._invites[code]

    def redeem(self, code, address: str) -> dict:
        """The invite's payload, once; a wrong, used or expired code counts against [address]."""
        now = self.clock()
        with self._lock:
            recent = [t for t in self._wrong.get(address, []) if now - t < WRONG_CODE_WINDOW]
            if len(recent) >= MAX_WRONG_CODES:
                raise TooManyWrongCodes(int(WRONG_CODE_WINDOW - (now - recent[0])) + 1)
            self._drop_expired(now)
            invite = self._invites.pop(code, None) if isinstance(code, str) else None
            if invite is None:
                if address not in self._wrong and len(self._wrong) >= MAX_TRACKED_ADDRESSES:
                    self._wrong.pop(min(self._wrong, key=lambda a: self._wrong[a][-1]), None)
                self._wrong[address] = recent + [now]
                raise StoreError("This invite is unknown, used or expired: ask for a new QR code", status=404)
            return invite[2]

    def _drop_expired(self, now: float) -> None:
        for code in [c for c, (expires, _, _) in self._invites.items() if expires <= now]:
            del self._invites[code]
