"""Optional Ollama Vision-LLM photo insights, Immich ai/* tagging, and cleanup store (ADR 0019, T-089)."""

import base64
import hashlib
import io
import json
import logging
import os
import threading
import time
from contextlib import closing
from dataclasses import dataclass
from datetime import date, datetime

import requests
from PIL import Image

from store import SqliteStore, utc_now

log = logging.getLogger("photo_ai")

ALBUM_NAME_SCHEMA = {
    "type": "object",
    "properties": {
        "title": {"type": "string"},
        "worth_album": {"type": "boolean"},
    },
    "required": ["title", "worth_album"],
}

ALBUM_MIN_PHOTOS = 12
ALBUM_MAX_GAP_DAYS = 3

SIMILAR_MAX_GAP_SECONDS = 180
SIMILAR_MAX_DHASH_DIST = 14
SIMILAR_MAX_GROUP_SIZE = 6

SIMILAR_PICK_SCHEMA = {
    "type": "object",
    "properties": {
        "same_moment": {"type": "boolean"},
        "best_index": {"type": "integer", "minimum": 0},
        "reason": {"type": "string"},
    },
    "required": ["same_moment", "best_index", "reason"],
}


def compute_dhash(image_bytes: bytes) -> str:
    """64-bit difference hash (16 hex chars) for fast near-duplicate detection; '' on unreadable bytes."""
    if not image_bytes:
        return ""
    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            gray = img.convert("L").resize((9, 8), Image.Resampling.LANCZOS)
            pixels = gray.tobytes()
    except Exception:
        return ""
    bits = 0
    for y in range(8):
        row = y * 9
        for x in range(8):
            bits = (bits << 1) | (1 if pixels[row + x] > pixels[row + x + 1] else 0)
    return f"{bits:016x}"


def dhash_distance(a: str, b: str) -> int:
    """Hamming distance (0..64) between two 16-char hex dHashes; 64 if either is invalid."""
    if not a or not b or len(a) != 16 or len(b) != 16:
        return 64
    try:
        return (int(a, 16) ^ int(b, 16)).bit_count()
    except ValueError:
        return 64


def downscale_for_compare(image_bytes: bytes, max_side: int = 512) -> bytes:
    """Resize a preview to max_side px JPEG for fast multi-image Vision-LLM comparison."""
    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            rgb = img.convert("RGB")
            rgb.thumbnail((max_side, max_side), Image.Resampling.LANCZOS)
            out = io.BytesIO()
            rgb.save(out, format="JPEG", quality=80)
            return out.getvalue()
    except Exception:
        return image_bytes


def _parse_iso_timestamp(value: str | None) -> datetime | None:
    if not value:
        return None
    try:
        return datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None


def _similar_group_key(owner_id: str, asset_ids: list[str]) -> str:
    raw = f"{owner_id}:{','.join(sorted(asset_ids))}".encode("utf-8")
    return hashlib.sha256(raw).hexdigest()[:16]


def _fallback_best_asset(rows: list[dict]) -> str:
    """Deterministic best-shot pick from stored photo_insights when Ollama comparison is unavailable."""
    def score(r: dict):
        issues = r.get("issues")
        if isinstance(issues, str):
            try:
                issues = json.loads(issues)
            except ValueError:
                issues = []
        return (
            1 if r.get("frame_worthy") else 0,
            int(r.get("quality") or 3),
            -len(issues or ()),
        )

    return max(rows, key=score)["asset_id"]


def cluster_similar_photos(
    rows: list[dict],
    max_gap_seconds: int = SIMILAR_MAX_GAP_SECONDS,
    max_dhash_dist: int = SIMILAR_MAX_DHASH_DIST,
    max_group_size: int = SIMILAR_MAX_GROUP_SIZE,
) -> list[dict]:
    """Group consecutive photos taken close in time with similar perceptual hashes into burst groups."""
    parsed: list[tuple[datetime, dict]] = []
    for r in rows:
        ts = _parse_iso_timestamp(r.get("taken_at"))
        if ts is None or not r.get("dhash") or not r.get("asset_id"):
            continue
        parsed.append((ts, r))
    parsed.sort(key=lambda x: (x[0], x[1]["asset_id"]))

    groups: list[list[tuple[datetime, dict]]] = []
    cur: list[tuple[datetime, dict]] = []

    def flush():
        if len(cur) >= 2:
            for i in range(0, len(cur), max_group_size):
                chunk = cur[i:i + max_group_size]
                if len(chunk) >= 2:
                    groups.append(chunk)

    for ts, row in parsed:
        if cur:
            prev_ts, prev_row = cur[-1]
            gap = abs((ts - prev_ts).total_seconds())
            dist = dhash_distance(prev_row["dhash"], row["dhash"])
            anchor_dist = dhash_distance(cur[0][1]["dhash"], row["dhash"])
            if gap <= max_gap_seconds and (dist <= max_dhash_dist or anchor_dist <= max_dhash_dist):
                cur.append((ts, row))
                continue
        flush()
        cur = [(ts, row)]
    flush()

    result = []
    for g in groups:
        items = [r for _, r in g]
        owner_id = items[0].get("owner_id") or ""
        asset_ids = [r["asset_id"] for r in items]
        result.append({
            "group_key": _similar_group_key(owner_id, asset_ids),
            "owner_id": owner_id,
            "asset_ids": asset_ids,
            "rows": items,
            "taken_at": items[-1]["taken_at"],
        })
    result.sort(key=lambda g: g["taken_at"], reverse=True)
    return result


def _parse_iso_day(value: str | None) -> date | None:
    if not value or len(value) < 10:
        return None
    try:
        return date.fromisoformat(value[:10])
    except ValueError:
        return None


def _format_date_range(start: date, end: date) -> str:
    if start == end:
        return start.strftime("%d %b %Y").lstrip("0")
    if start.year == end.year and start.month == end.month:
        return f"{start.day}–{end.day} {end.strftime('%b %Y')}"
    if start.year == end.year:
        return f"{start.day} {start.strftime('%b')} – {end.day} {end.strftime('%b %Y')}"
    return f"{start.strftime('%d %b %Y').lstrip('0')} – {end.strftime('%d %b %Y').lstrip('0')}"


def cluster_album_candidates(
    items: list[dict],
    min_photos: int = ALBUM_MIN_PHOTOS,
    max_gap_days: int = ALBUM_MAX_GAP_DAYS,
) -> list[dict]:
    """Group unassigned camera photos by location + date proximity into album candidates (T-098)."""
    parsed = []
    for a in items:
        aid = a.get("id")
        if not aid:
            continue
        name = (a.get("originalFileName") or "").lower()
        if "screenshot" in name:
            continue
        exif = a.get("exifInfo") or {}
        if not (exif.get("make") or exif.get("model")):
            continue
        day = _parse_iso_day(a.get("localDateTime") or a.get("fileCreatedAt"))
        if day is None:
            continue
        city = (exif.get("city") or "").strip()
        country = (exif.get("country") or "").strip()
        parsed.append((day, aid, city, country))

    parsed.sort(key=lambda x: (x[0], x[1]))
    clusters: list[dict] = []
    cur: dict | None = None

    def flush():
        if cur and len(cur["asset_ids"]) >= min_photos:
            start, end = cur["start"], cur["end"]
            city, country = cur["city"], cur["country"]
            slug = (city or "day").lower().replace(" ", "-")
            key = f"{start.isoformat()}..{end.isoformat()}|{slug}"
            date_label = _format_date_range(start, end)
            fallback_title = f"{city} — {start.strftime('%b %Y')}" if city else f"Photos · {date_label}"
            clusters.append({
                "cluster_key": key,
                "fallback_title": fallback_title,
                "subtitle": f"{len(cur['asset_ids'])} photos · {date_label}",
                "asset_ids": list(cur["asset_ids"]),
                "start_date": start.isoformat(),
                "end_date": end.isoformat(),
                "city": city,
                "country": country,
            })

    for day, aid, city, country in parsed:
        same_cluster = False
        if cur is not None:
            gap = (day - cur["end"]).days
            if city and cur["city"] and city.lower() == cur["city"].lower() and gap <= max_gap_days:
                same_cluster = True
            elif not city and not cur["city"] and gap == 0:
                same_cluster = True
        if same_cluster:
            cur["end"] = day
            cur["asset_ids"].append(aid)
        else:
            flush()
            cur = {"start": day, "end": day, "city": city, "country": country, "asset_ids": [aid]}
    flush()
    clusters.sort(key=lambda c: c["end_date"], reverse=True)
    return clusters

CATEGORIES = ("photo", "screenshot", "document", "receipt", "meme", "accidental", "kids_art")
# Categories that are camera photos for the "hide screenshots & documents" filters (T-099);
# the others (screenshot, document, receipt, meme) are what those filters hide.
AI_PHOTO_CATEGORIES = ("photo", "accidental", "kids_art")
ISSUES = ("blurry", "dark", "overexposed", "closed_eyes", "cut_off", "cluttered", "accidental")

CLEANUP_TAGS = (
    "ai/cleanup/low-quality",
    "ai/cleanup/blurry",
    "ai/cleanup/accidental",
    "ai/cleanup/closed-eyes",
)
TYPE_TAG_MAP = {
    "screenshot": "ai/type/screenshot",
    "document": "ai/type/document",
    "receipt": "ai/type/receipt",
    "meme": "ai/type/meme",
    "kids_art": "ai/type/kids-art",
}
NATURE_TAG = "ai/type/nature"
SENSITIVE_TAG = "ai/privacy/sensitive"
FRAME_WORTHY_TAG = "ai/best/frame-worthy"
# "Best" (frame-worthy) needs the top quality score: at >= 4 the model marked ~60% of photos
# (owner review 2026-11-28, T-103).
BEST_MIN_QUALITY = 5
ALL_AI_TAGS = list(CLEANUP_TAGS) + list(TYPE_TAG_MAP.values()) + [NATURE_TAG, SENSITIVE_TAG, FRAME_WORTHY_TAG]

# `scene` is FIRST so the vision model describes the image before committing to category/quality.
PHOTO_AI_SCHEMA = {
    "type": "object",
    "properties": {
        "scene": {"type": "string"},
        "category": {"type": "string", "enum": list(CATEGORIES)},
        "is_nature": {"type": "boolean"},
        "is_sensitive": {"type": "boolean"},
        "quality": {"type": "integer", "minimum": 1, "maximum": 5},
        "issues": {"type": "array", "items": {"type": "string", "enum": list(ISSUES)}},
        "frame_worthy": {"type": "boolean"},
        "cleanup_candidate": {"type": "boolean"},
        "cleanup_reason": {"type": "string"},
    },
    "required": [
        "scene", "category", "is_nature", "is_sensitive", "quality", "issues",
        "frame_worthy", "cleanup_candidate", "cleanup_reason",
    ],
}

PHOTO_AI_PROMPT = (
    "Analyze this image for a family photo library. Return strict JSON matching the schema in exact key order. "
    "1) scene: short 3-6 word description of what is in the image (no personal names). "
    "2) category: 'photo' for normal camera photos, 'screenshot' for phone/PC screenshots, "
    "'document' for pages/notes/signs, 'receipt' for store receipts/invoices, 'meme' for graphics/memes, "
    "'kids_art' for children's drawings/crafts, 'accidental' ONLY for unintentional pocket/floor/completely blurred shots. "
    "3) is_nature: true for landscapes, mountains, forests, sea, sky, sunsets, flowers or wildlife. "
    "4) is_sensitive: true if the image shows sensitive personal data (ID card, passport, PESEL, bank/card numbers, "
    "home address, medical records, passwords) or nudity / intimate private moments that should stay private. "
    "5) quality: 1=unusable, 2=poor/blurry, 3=ordinary, 4=good, 5=great sharp photo. "
    "6) issues: technical flaws present (empty array if none). "
    "7) frame_worthy: true only for exceptional photos worth hanging on the family's wall: sharp, well composed, "
    "with a strong moment, face or view. Be selective: most good photos are NOT frame-worthy, about 1 in 10 is. "
    "8) cleanup_candidate: true for blurry, accidental, unusable shots, screenshots, receipts or temporary documents "
    "(never mark kids_art as cleanup_candidate). "
    "9) cleanup_reason: empty string if cleanup_candidate is false, else short reason (<=6 words)."
)


def tags_for_insight(insight: dict) -> list[str]:
    """Hierarchical Immich `ai/*` tags derived from a structured insight. Ordinary photos get []."""
    tags: list[str] = []
    category = insight.get("category", "photo")
    quality = int(insight.get("quality", 3))
    issues = set(insight.get("issues") or ())
    is_sensitive = bool(insight.get("is_sensitive"))
    if quality <= 2:
        tags.append("ai/cleanup/low-quality")
    if "blurry" in issues:
        tags.append("ai/cleanup/blurry")
    if category == "accidental" or "accidental" in issues:
        tags.append("ai/cleanup/accidental")
    if "closed_eyes" in issues:
        tags.append("ai/cleanup/closed-eyes")
    if category in TYPE_TAG_MAP:
        tags.append(TYPE_TAG_MAP[category])
    if insight.get("is_nature"):
        tags.append(NATURE_TAG)
    if is_sensitive:
        tags.append(SENSITIVE_TAG)
    if insight.get("frame_worthy") and not is_sensitive and category == "photo" and quality >= BEST_MIN_QUALITY:
        tags.append(FRAME_WORTHY_TAG)
    return tags


# The library analyzed with the server's own IMMICH_API_KEY; members' libraries use their user id (T-104).
SERVER_LIBRARY = "server"
# owner_id of an analyzed asset Immich no longer has (T-104 owner backfill).
GONE_OWNER = "-"

# An asset whose analysis failed this many times is skipped for good (no poison pill, T-093).
MAX_ATTEMPTS = 3
# Pages of 100 the worker reads per batch while looking for unanalyzed photos (T-093).
MAX_SCAN_PAGES = 20


def parse_active_hours(spec: str) -> tuple[int, int] | None:
    """Parse '23-7' into (23, 7); None (always active) if empty or invalid."""
    spec = (spec or "").strip()
    if not spec:
        return None
    parts = spec.split("-", 1)
    try:
        start, end = int(parts[0]), int(parts[1])
    except (IndexError, ValueError):
        log.warning("Ignoring invalid OLLAMA_ACTIVE_HOURS=%r (expected e.g. 23-7)", spec)
        return None
    if not (0 <= start <= 23 and 0 <= end <= 23):
        log.warning("Ignoring invalid OLLAMA_ACTIVE_HOURS=%r (hours must be 0-23)", spec)
        return None
    return start, end


def _env_int(name: str, default: int) -> int:
    """Positive int from the environment; a bad value logs and falls back instead of crashing startup."""
    raw = os.environ.get(name, "").strip()
    if not raw:
        return default
    try:
        return max(1, int(raw))
    except ValueError:
        log.warning("Ignoring invalid %s=%r, using %s", name, raw, default)
        return default


def in_active_hours(window: tuple[int, int] | None, now: datetime) -> bool:
    if window is None or window[0] == window[1]:
        return True
    start, end = window
    h = now.hour
    if start < end:
        return start <= h < end
    return h >= start or h < end  # wraps midnight, e.g. 23 -> 7


# Max ids per `IN (?, ...)`: SQLite's bound-variable limit is 999 before 3.32 (32766 after).
SQL_IN_CHUNK = 500


def _chunks(ids: list[str], size: int = SQL_IN_CHUNK):
    ids = list(ids)
    for i in range(0, len(ids), size):
        yield ids[i:i + size]


def _marks(ids: list[str]) -> str:
    return ",".join("?" for _ in ids)


class PhotoAiStore(SqliteStore):
    SCHEMA_VERSION = 8
    NAME = "photo_ai"
    FILE_MODE = 0o600
    MIGRATIONS = {
        1: ["ALTER TABLE photo_insights ADD COLUMN is_sensitive INTEGER NOT NULL DEFAULT 0"],
        2: [
            """CREATE TABLE photo_failures (
                asset_id   TEXT PRIMARY KEY,
                attempts   INTEGER NOT NULL DEFAULT 0,
                last_error TEXT NOT NULL DEFAULT '',
                failed_at  TEXT NOT NULL
            )""",
            "CREATE TABLE worker_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        ],
        3: [
            """CREATE TABLE album_suggestions (
                cluster_key    TEXT PRIMARY KEY,
                title          TEXT NOT NULL,
                subtitle       TEXT NOT NULL DEFAULT '',
                cover_asset_id TEXT NOT NULL,
                asset_ids      TEXT NOT NULL,
                start_date     TEXT NOT NULL,
                end_date       TEXT NOT NULL,
                city           TEXT NOT NULL DEFAULT '',
                country        TEXT NOT NULL DEFAULT '',
                status         TEXT NOT NULL DEFAULT 'pending',
                created_at     TEXT NOT NULL
            )""",
            "CREATE INDEX idx_album_suggestions_status ON album_suggestions(status, end_date DESC)",
        ],
        4: [
            "ALTER TABLE photo_insights ADD COLUMN owner_id TEXT NOT NULL DEFAULT ''",
            "CREATE INDEX idx_photo_insights_owner ON photo_insights(owner_id)",
            """CREATE TABLE library_keys (
                user_id    TEXT PRIMARY KEY,
                user_name  TEXT NOT NULL DEFAULT '',
                api_key    TEXT NOT NULL,
                key_id     TEXT NOT NULL DEFAULT '',
                created_at TEXT NOT NULL,
                last_error TEXT NOT NULL DEFAULT ''
            )""",
        ],
        5: [
            "ALTER TABLE album_suggestions ADD COLUMN owner_id TEXT NOT NULL DEFAULT ''",
            "CREATE INDEX idx_album_suggestions_owner ON album_suggestions(owner_id, status, end_date DESC)",
        ],
        6: [
            "ALTER TABLE photo_insights ADD COLUMN dhash TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE photo_insights ADD COLUMN taken_at TEXT NOT NULL DEFAULT ''",
            """CREATE TABLE similar_groups (
                group_key     TEXT PRIMARY KEY,
                owner_id      TEXT NOT NULL DEFAULT '',
                asset_ids     TEXT NOT NULL,
                best_asset_id TEXT NOT NULL,
                reason        TEXT NOT NULL DEFAULT '',
                taken_at      TEXT NOT NULL DEFAULT '',
                status        TEXT NOT NULL DEFAULT 'pending',
                created_at    TEXT NOT NULL
            )""",
            "CREATE INDEX idx_similar_groups_owner ON similar_groups(owner_id, status, taken_at DESC)",
        ],
        7: [
            "ALTER TABLE photo_failures ADD COLUMN owner_id TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE photo_failures ADD COLUMN corrupted INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE photo_failures ADD COLUMN dismissed INTEGER NOT NULL DEFAULT 0",
        ],
    }
    SCHEMA = """
    CREATE TABLE photo_insights (
        asset_id          TEXT PRIMARY KEY,
        model             TEXT NOT NULL,
        scene             TEXT NOT NULL DEFAULT '',
        category          TEXT NOT NULL DEFAULT 'photo',
        is_nature         INTEGER NOT NULL DEFAULT 0,
        is_sensitive      INTEGER NOT NULL DEFAULT 0,
        quality           INTEGER NOT NULL DEFAULT 3,
        issues            TEXT NOT NULL DEFAULT '[]',
        frame_worthy      INTEGER NOT NULL DEFAULT 0,
        cleanup_candidate INTEGER NOT NULL DEFAULT 0,
        cleanup_reason    TEXT NOT NULL DEFAULT '',
        dismissed         INTEGER NOT NULL DEFAULT 0,
        tags_applied      TEXT NOT NULL DEFAULT '[]',
        analyzed_at       TEXT NOT NULL,
        owner_id          TEXT NOT NULL DEFAULT '',
        dhash             TEXT NOT NULL DEFAULT '',
        taken_at          TEXT NOT NULL DEFAULT ''
    );
    CREATE INDEX idx_photo_insights_cleanup ON photo_insights(cleanup_candidate, dismissed, quality);
    CREATE INDEX idx_photo_insights_owner ON photo_insights(owner_id);
    -- Family members' own Immich API keys, so their libraries are analyzed and tagged too (T-104).
    -- Write-only through the API: never returned.
    CREATE TABLE library_keys (
        user_id    TEXT PRIMARY KEY,
        user_name  TEXT NOT NULL DEFAULT '',
        api_key    TEXT NOT NULL,
        key_id     TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL,
        last_error TEXT NOT NULL DEFAULT ''
    );
    -- Assets whose analysis failed (bad preview, invalid model JSON); skipped after MAX_ATTEMPTS.
    CREATE TABLE photo_failures (
        asset_id   TEXT PRIMARY KEY,
        owner_id   TEXT NOT NULL DEFAULT '',
        attempts   INTEGER NOT NULL DEFAULT 0,
        last_error TEXT NOT NULL DEFAULT '',
        corrupted  INTEGER NOT NULL DEFAULT 0,
        dismissed  INTEGER NOT NULL DEFAULT 0,
        failed_at  TEXT NOT NULL
    );
    -- Worker bookkeeping, e.g. the library page the deep scan resumes from.
    CREATE TABLE worker_state (key TEXT PRIMARY KEY, value TEXT NOT NULL);
    -- Suggested albums built from unassigned location/date clusters (T-098).
    CREATE TABLE album_suggestions (
        cluster_key    TEXT PRIMARY KEY,
        title          TEXT NOT NULL,
        subtitle       TEXT NOT NULL DEFAULT '',
        cover_asset_id TEXT NOT NULL,
        asset_ids      TEXT NOT NULL,
        start_date     TEXT NOT NULL,
        end_date       TEXT NOT NULL,
        city           TEXT NOT NULL DEFAULT '',
        country        TEXT NOT NULL DEFAULT '',
        status         TEXT NOT NULL DEFAULT 'pending',
        created_at     TEXT NOT NULL,
        owner_id       TEXT NOT NULL DEFAULT ''
    );
    CREATE INDEX idx_album_suggestions_status ON album_suggestions(status, end_date DESC);
    CREATE INDEX idx_album_suggestions_owner ON album_suggestions(owner_id, status, end_date DESC);
    -- Near-duplicate burst groups with AI-selected best shot.
    CREATE TABLE similar_groups (
        group_key     TEXT PRIMARY KEY,
        owner_id      TEXT NOT NULL DEFAULT '',
        asset_ids     TEXT NOT NULL,
        best_asset_id TEXT NOT NULL,
        reason        TEXT NOT NULL DEFAULT '',
        taken_at      TEXT NOT NULL DEFAULT '',
        status        TEXT NOT NULL DEFAULT 'pending',
        created_at    TEXT NOT NULL
    );
    CREATE INDEX idx_similar_groups_owner ON similar_groups(owner_id, status, taken_at DESC);
    """

    def save(self, asset_id: str, model: str, insight: dict, tags_applied: list[str] | None = None,
             owner_id: str = "", dhash: str = "", taken_at: str = ""):
        now = self.clock()
        issues = [i for i in (insight.get("issues") or []) if i in ISSUES]
        category = insight.get("category", "photo")
        if category not in CATEGORIES:
            category = "photo"
        quality = max(1, min(5, int(insight.get("quality", 3))))
        is_sensitive = bool(insight.get("is_sensitive"))
        cleanup = bool(insight.get("cleanup_candidate")) and category != "kids_art"
        frame_worthy = bool(insight.get("frame_worthy")) and not is_sensitive
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO photo_insights (
                    asset_id, model, scene, category, is_nature, is_sensitive, quality, issues,
                    frame_worthy, cleanup_candidate, cleanup_reason, dismissed, tags_applied,
                    analyzed_at, owner_id, dhash, taken_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?)
                ON CONFLICT(asset_id) DO UPDATE SET
                    model = excluded.model,
                    scene = excluded.scene,
                    category = excluded.category,
                    is_nature = excluded.is_nature,
                    is_sensitive = excluded.is_sensitive,
                    quality = excluded.quality,
                    issues = excluded.issues,
                    frame_worthy = excluded.frame_worthy,
                    cleanup_candidate = excluded.cleanup_candidate,
                    cleanup_reason = excluded.cleanup_reason,
                    tags_applied = excluded.tags_applied,
                    analyzed_at = excluded.analyzed_at,
                    owner_id = CASE WHEN excluded.owner_id != '' THEN excluded.owner_id ELSE owner_id END,
                    dhash = CASE WHEN excluded.dhash != '' THEN excluded.dhash ELSE dhash END,
                    taken_at = CASE WHEN excluded.taken_at != '' THEN excluded.taken_at ELSE taken_at END
                """,
                (
                    asset_id,
                    model,
                    str(insight.get("scene") or "")[:200],
                    category,
                    1 if insight.get("is_nature") else 0,
                    1 if is_sensitive else 0,
                    quality,
                    json.dumps(issues),
                    1 if frame_worthy else 0,
                    1 if cleanup else 0,
                    str(insight.get("cleanup_reason") or "")[:120] if cleanup else "",
                    json.dumps(list(tags_applied or ())),
                    now,
                    owner_id or "",
                    dhash or "",
                    taken_at or "",
                ),
            )
            conn.execute("DELETE FROM photo_failures WHERE asset_id = ?", (asset_id,))

    def existing_ids(self, asset_ids: list[str]) -> set[str]:
        """Ids the worker should not pick: analyzed, or failed MAX_ATTEMPTS times."""
        if not asset_ids:
            return set()
        found: set[str] = set()
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"""
                    SELECT asset_id FROM photo_insights WHERE asset_id IN ({_marks(chunk)})
                    UNION
                    SELECT asset_id FROM photo_failures WHERE asset_id IN ({_marks(chunk)}) AND attempts >= ?
                    """,
                    [*chunk, *chunk, MAX_ATTEMPTS],
                ).fetchall()
                found.update(r["asset_id"] for r in rows)
        return found

    def record_failure(self, asset_id: str, error: str, *, owner_id: str = "", corrupted: bool = False) -> int:
        """Counts a failed analysis of one asset; returns its attempts so far."""
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO photo_failures (asset_id, owner_id, attempts, last_error, corrupted, failed_at)
                VALUES (?, ?, 1, ?, ?, ?)
                ON CONFLICT(asset_id) DO UPDATE SET
                    owner_id = CASE WHEN excluded.owner_id != '' THEN excluded.owner_id ELSE photo_failures.owner_id END,
                    attempts = attempts + 1,
                    last_error = excluded.last_error,
                    corrupted = CASE WHEN excluded.corrupted = 1 THEN 1 ELSE photo_failures.corrupted END,
                    failed_at = excluded.failed_at
                """,
                (asset_id, owner_id or "", error[:500], 1 if corrupted else 0, self.clock()),
            )
            row = conn.execute("SELECT attempts FROM photo_failures WHERE asset_id = ?", (asset_id,)).fetchone()
        return row["attempts"]

    def list_corrupted(self, owner_id: str | None = None, limit: int = 100) -> list[dict]:
        """Unreadable photos that hit MAX_ATTEMPTS and haven't been kept in Clean up (T-142)."""
        limit = max(1, min(500, int(limit)))
        where = "corrupted = 1 AND dismissed = 0 AND attempts >= ?"
        params: list = [MAX_ATTEMPTS]
        if owner_id is not None:
            where += " AND owner_id = ?"
            params.append(owner_id)
        params.append(limit)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"SELECT asset_id, last_error, failed_at FROM photo_failures WHERE {where} "
                "ORDER BY failed_at DESC LIMIT ?",
                params,
            ).fetchall()
        return [
            {
                "asset_id": r["asset_id"],
                "scene": "Corrupted photo",
                "category": "corrupted",
                "is_nature": False,
                "quality": 0,
                "issues": ["corrupted"],
                "cleanup_reason": "Corrupted or unreadable photo",
                "analyzed_at": r["failed_at"],
                "is_sensitive": False,
                "is_video": False,
            }
            for r in rows
        ]

    def corrupted_count(self, owner_id: str | None = None) -> int:
        where = "corrupted = 1 AND dismissed = 0 AND attempts >= ?"
        params: list = [MAX_ATTEMPTS]
        if owner_id is not None:
            where += " AND owner_id = ?"
            params.append(owner_id)
        with closing(self.connect()) as conn:
            return conn.execute(f"SELECT COUNT(*) FROM photo_failures WHERE {where}", params).fetchone()[0]

    def failure_owner_of(self, asset_id: str) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT owner_id FROM photo_failures WHERE asset_id = ?", (asset_id,)).fetchone()
        return row["owner_id"] if row is not None else None

    def failure_owners_of(self, asset_ids: list[str]) -> dict[str, str]:
        if not asset_ids:
            return {}
        owners: dict[str, str] = {}
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"SELECT asset_id, owner_id FROM photo_failures WHERE asset_id IN ({_marks(chunk)})", chunk
                ).fetchall()
                owners.update((r["asset_id"], r["owner_id"]) for r in rows)
        return owners

    def dismiss_failure(self, asset_id: str) -> bool:
        """Marks a corrupted photo as kept so it leaves Clean up (T-142)."""
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("UPDATE photo_failures SET dismissed = 1 WHERE asset_id = ?", (asset_id,))
            return cur.rowcount > 0

    def delete_failure(self, asset_id: str) -> bool:
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("DELETE FROM photo_failures WHERE asset_id = ?", (asset_id,))
            return cur.rowcount > 0

    @staticmethod
    def _scan_key(library: str) -> str:
        return "scan_page" if library == SERVER_LIBRARY else f"scan_page:{library}"

    def scan_page(self, library: str = "server") -> int:
        """Library page (newest first, 100 per page) the worker's deep scan resumes from."""
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT value FROM worker_state WHERE key = ?", (self._scan_key(library),)).fetchone()
        try:
            return max(1, int(row["value"])) if row else 1
        except ValueError:
            return 1

    def set_scan_page(self, page: int, library: str = "server"):
        with closing(self.connect()) as conn, conn:
            conn.execute(
                "INSERT INTO worker_state (key, value) VALUES (?, ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                (self._scan_key(library), str(page)),
            )

    # --- Family members' libraries (T-104) ------------------------------------------------

    def set_library_key(self, user_id: str, user_name: str, api_key: str, key_id: str = ""):
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO library_keys (user_id, user_name, api_key, key_id, created_at) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET user_name = excluded.user_name, api_key = excluded.api_key,
                    key_id = excluded.key_id, created_at = excluded.created_at, last_error = ''
                """,
                (user_id, user_name, api_key, key_id, self.clock()),
            )

    def delete_library_key(self, user_id: str) -> str | None:
        """Forgets a member's key; returns its Immich key id ('' if unknown) or None if there was none."""
        with closing(self.connect()) as conn, conn:
            row = conn.execute("SELECT key_id FROM library_keys WHERE user_id = ?", (user_id,)).fetchone()
            if row is None:
                return None
            conn.execute("DELETE FROM library_keys WHERE user_id = ?", (user_id,))
        return row["key_id"]

    def library_keys(self) -> list[dict]:
        """Every member library: user_id, user_name, api_key, key_id, last_error. Server-side use only."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT user_id, user_name, api_key, key_id, last_error FROM library_keys ORDER BY created_at"
            ).fetchall()
        return [dict(r) for r in rows]

    def set_library_error(self, user_id: str, error: str):
        with closing(self.connect()) as conn, conn:
            conn.execute("UPDATE library_keys SET last_error = ? WHERE user_id = ?", (error[:300], user_id))

    def fill_owners(self, owners: dict[str, str]):
        """Records who owns already-analyzed assets (rows from before T-104 have no owner)."""
        pairs = [(owner, aid) for aid, owner in owners.items() if owner]
        if not pairs:
            return
        with closing(self.connect()) as conn, conn:
            conn.executemany("UPDATE photo_insights SET owner_id = ? WHERE asset_id = ? AND owner_id = ''", pairs)

    def unknown_owner_ids(self, limit: int = 50) -> list[str]:
        with closing(self.connect()) as conn:
            rows = conn.execute("SELECT asset_id FROM photo_insights WHERE owner_id = '' LIMIT ?", (limit,)).fetchall()
        return [r["asset_id"] for r in rows]

    def owned_counts(self) -> dict[str, int]:
        with closing(self.connect()) as conn:
            rows = conn.execute("SELECT owner_id, COUNT(*) AS n FROM photo_insights GROUP BY owner_id").fetchall()
        return {r["owner_id"]: r["n"] for r in rows}

    def untagged_for_owner(self, owner_id: str, limit: int = 60) -> list[dict]:
        """Analyzed assets of [owner_id] with no tags in Immich yet although they should have some:
        a partner's photos analyzed through someone else's key, tagged once their own key arrives."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT asset_id, category, quality, issues, is_nature, is_sensitive, frame_worthy
                FROM photo_insights
                WHERE owner_id = ? AND tags_applied = '[]' AND (
                    quality <= 2 OR issues != '[]' OR category != 'photo' OR is_nature = 1
                    OR is_sensitive = 1 OR (frame_worthy = 1 AND quality >= ?))
                LIMIT ?
                """,
                (owner_id, BEST_MIN_QUALITY, limit),
            ).fetchall()
        return [
            {
                "asset_id": r["asset_id"],
                "category": r["category"],
                "quality": r["quality"],
                "issues": json.loads(r["issues"] or "[]"),
                "is_nature": bool(r["is_nature"]),
                "is_sensitive": bool(r["is_sensitive"]),
                "frame_worthy": bool(r["frame_worthy"]),
            }
            for r in rows
        ]

    def owners_of(self, asset_ids: list[str]) -> dict[str, str]:
        if not asset_ids:
            return {}
        owners: dict[str, str] = {}
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"SELECT asset_id, owner_id FROM photo_insights WHERE asset_id IN ({_marks(chunk)})", chunk
                ).fetchall()
                owners.update((r["asset_id"], r["owner_id"]) for r in rows)
        return owners

    def labels_for_owners(self, owners: set[str]) -> list[tuple[str, str, bool]]:
        """Like [labels], only for assets of [owners] (plus rows whose owner is not known yet)."""
        wanted = set(owners) | {""}
        placeholders = ",".join("?" for _ in wanted)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"SELECT asset_id, category, is_sensitive FROM photo_insights WHERE owner_id IN ({placeholders})",
                list(wanted),
            ).fetchall()
        return [(r["asset_id"], r["category"], bool(r["is_sensitive"])) for r in rows]

    def owner_of(self, asset_id: str) -> str | None:
        """Owner id of one analyzed asset, or None if the asset is not in the store."""
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT owner_id FROM photo_insights WHERE asset_id = ?", (asset_id,)).fetchone()
        return row["owner_id"] if row is not None else None

    def list_cleanup(self, kind: str = "all", limit: int = 100, owner_id: str | None = None) -> list[dict]:
        limit = max(1, min(500, int(limit)))
        # Sensitive photos (ID cards, bank or medical papers) show whatever their quality: better
        # not to keep them in the library at all.
        where = "is_sensitive = 1 AND dismissed = 0" if kind == "sensitive" else "cleanup_candidate = 1 AND dismissed = 0"
        params: list = []
        if owner_id is not None:
            where += " AND owner_id = ?"
            params.append(owner_id)
        if kind == "low_quality":
            where += " AND (quality <= 2 OR category = 'accidental' OR issues != '[]')"
        elif kind == "documents":
            where += " AND category IN ('screenshot', 'document', 'receipt', 'meme')"
        params.append(limit)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"""
                SELECT asset_id, scene, category, is_nature, quality, issues,
                       cleanup_reason, analyzed_at, is_sensitive
                FROM photo_insights
                WHERE {where}
                ORDER BY {"analyzed_at DESC" if kind == "sensitive" else "quality ASC, analyzed_at DESC"}
                LIMIT ?
                """,
                params,
            ).fetchall()
        return [
            {
                "asset_id": r["asset_id"],
                "scene": r["scene"],
                "category": r["category"],
                "is_nature": bool(r["is_nature"]),
                "quality": r["quality"],
                "issues": json.loads(r["issues"] or "[]"),
                "cleanup_reason": r["cleanup_reason"],
                "analyzed_at": r["analyzed_at"],
                "is_sensitive": bool(r["is_sensitive"]),
            }
            for r in rows
        ]

    def dismiss(self, asset_id: str) -> dict | None:
        with closing(self.connect()) as conn, conn:
            row = conn.execute(
                "SELECT asset_id, tags_applied FROM photo_insights WHERE asset_id = ?",
                (asset_id,),
            ).fetchone()
            if not row:
                return None
            conn.execute("UPDATE photo_insights SET dismissed = 1 WHERE asset_id = ?", (asset_id,))
        return {"asset_id": row["asset_id"], "tags_applied": json.loads(row["tags_applied"] or "[]")}

    def delete(self, asset_id: str) -> bool:
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("DELETE FROM photo_insights WHERE asset_id = ?", (asset_id,))
            return cur.rowcount > 0

    def stats(self, owner_id: str | None = None) -> dict:
        where = " WHERE owner_id = ?" if owner_id is not None else ""
        params = (owner_id,) if owner_id is not None else ()
        with closing(self.connect()) as conn:
            row = conn.execute(
                f"""
                SELECT COUNT(*) AS analyzed,
                       SUM(CASE WHEN cleanup_candidate = 1 AND dismissed = 0 THEN 1 ELSE 0 END) AS cleanup
                FROM photo_insights{where}
                """,
                params,
            ).fetchone()
        return {"analyzed_count": row["analyzed"] or 0, "cleanup_count": row["cleanup"] or 0}

    def slideshow_excluded_ids(self) -> set[str]:
        """Asset ids the frame slideshow skips when filter_photos is on.

        Non-photos (screenshots, documents...) stay out even when kept; a photo the family kept
        ("Keep" in Clean up) comes back despite a low score.
        """
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT asset_id FROM photo_insights
                WHERE category != 'photo' OR is_sensitive = 1
                   OR (dismissed = 0 AND (cleanup_candidate = 1 OR quality <= 2))
                """
            ).fetchall()
        return {r["asset_id"] for r in rows}

    def dashboard_stats(self) -> dict:
        """Counts for the server dashboard (T-095); no scenes or ids."""
        with closing(self.connect()) as conn:
            row = conn.execute(
                """
                SELECT COUNT(*) AS analyzed,
                       SUM(CASE WHEN cleanup_candidate = 1 AND dismissed = 0 THEN 1 ELSE 0 END) AS cleanup,
                       SUM(CASE WHEN dismissed = 1 THEN 1 ELSE 0 END) AS kept,
                       SUM(CASE WHEN frame_worthy = 1 AND is_sensitive = 0 AND category = 'photo'
                                 AND quality >= ? AND dismissed = 0 THEN 1 ELSE 0 END) AS frame_worthy,
                       SUM(is_sensitive) AS sensitive,
                       MAX(analyzed_at) AS last_analyzed_at
                FROM photo_insights
                """,
                (BEST_MIN_QUALITY,),
            ).fetchone()
            categories = {
                r["category"]: r["n"]
                for r in conn.execute(
                    "SELECT category, COUNT(*) AS n FROM photo_insights GROUP BY category ORDER BY n DESC"
                )
            }
            failures = conn.execute(
                """
                SELECT SUM(CASE WHEN attempts >= ? THEN 1 ELSE 0 END) AS skipped,
                       SUM(CASE WHEN attempts < ? THEN 1 ELSE 0 END) AS retrying
                FROM photo_failures
                """,
                (MAX_ATTEMPTS, MAX_ATTEMPTS),
            ).fetchone()
        return {
            "analyzed": row["analyzed"] or 0,
            "cleanup": row["cleanup"] or 0,
            "kept": row["kept"] or 0,
            "frame_worthy": row["frame_worthy"] or 0,
            "sensitive": row["sensitive"] or 0,
            "last_analyzed_at": row["last_analyzed_at"],
            "categories": categories,
            "failed_skipped": failures["skipped"] or 0,
            "failed_retrying": failures["retrying"] or 0,
            "scan_page": self.scan_page(),
        }

    def labels(self) -> list[tuple[str, str, bool]]:
        """(asset_id, category, is_sensitive) for every analyzed asset (T-102, T-099)."""
        with closing(self.connect()) as conn:
            rows = conn.execute("SELECT asset_id, category, is_sensitive FROM photo_insights").fetchall()
        return [(r["asset_id"], r["category"], bool(r["is_sensitive"])) for r in rows]

    def analyzed_photo_ids(self) -> set[str]:
        """Assets the AI saw as real photos: they pass the frame's screenshot/document guesses (T-099)."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT asset_id FROM photo_insights WHERE category IN (?, ?, ?)", AI_PHOTO_CATEGORIES
            ).fetchall()
        return {r["asset_id"] for r in rows}

    def stale_best_tags(self) -> list[tuple[str, list[str]]]:
        """(asset_id, tags_applied) of assets tagged "Best" in Immich that no longer qualify (T-103)."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT asset_id, tags_applied FROM photo_insights
                WHERE tags_applied LIKE ?
                  AND NOT (frame_worthy = 1 AND is_sensitive = 0 AND category = 'photo' AND quality >= ?)
                """,
                (f'%"{FRAME_WORTHY_TAG}"%', BEST_MIN_QUALITY),
            ).fetchall()
        return [(r["asset_id"], json.loads(r["tags_applied"] or "[]")) for r in rows]

    def set_tags_applied(self, asset_id: str, tags: list[str]):
        with closing(self.connect()) as conn, conn:
            conn.execute("UPDATE photo_insights SET tags_applied = ? WHERE asset_id = ?", (json.dumps(tags), asset_id))

    def sensitive_ids(self) -> set[str]:
        """Assets with private data or intimate moments: never shown on the frame, in any mode."""
        with closing(self.connect()) as conn:
            rows = conn.execute("SELECT asset_id FROM photo_insights WHERE is_sensitive = 1").fetchall()
        return {r["asset_id"] for r in rows}

    def frame_worthy_ids(self, owners: set[str] | None = None) -> list[str]:
        """AI-picked sharp, pleasant, non-sensitive photos suitable for a wall frame (T-090, T-108)."""
        where = "frame_worthy = 1 AND is_sensitive = 0 AND category = 'photo' AND quality >= ? AND dismissed = 0"
        params: list = [BEST_MIN_QUALITY]
        if owners is not None:
            wanted = set(owners) | {""}
            placeholders = ",".join("?" for _ in wanted)
            where += f" AND owner_id IN ({placeholders})"
            params.extend(wanted)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"SELECT asset_id FROM photo_insights WHERE {where}",
                params,
            ).fetchall()
        return [r["asset_id"] for r in rows]

    def known_album_keys(self, owner_id: str | None = None) -> set[str]:
        with closing(self.connect()) as conn:
            if owner_id is not None:
                rows = conn.execute(
                    "SELECT cluster_key FROM album_suggestions WHERE owner_id = ?", (owner_id,)
                ).fetchall()
            else:
                rows = conn.execute("SELECT cluster_key FROM album_suggestions").fetchall()
        return {r["cluster_key"] for r in rows}

    def claim_unowned_album_suggestions(self, owner_id: str) -> int:
        """Assigns legacy pre-T-108 album suggestions (owner_id = '') to the server's Immich user."""
        if not owner_id:
            return 0
        with closing(self.connect()) as conn, conn:
            cur = conn.execute(
                "UPDATE album_suggestions SET owner_id = ? WHERE owner_id = ''",
                (owner_id,),
            )
            return cur.rowcount

    def save_album_suggestion(self, cluster: dict, title: str, cover_asset_id: str, owner_id: str = ""):
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO album_suggestions (
                    cluster_key, title, subtitle, cover_asset_id, asset_ids,
                    start_date, end_date, city, country, status, created_at, owner_id
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)
                ON CONFLICT(cluster_key) DO UPDATE SET owner_id = excluded.owner_id
                WHERE album_suggestions.owner_id = '' AND excluded.owner_id != ''
                """,
                (
                    cluster["cluster_key"],
                    title.strip()[:80] or cluster["fallback_title"],
                    cluster["subtitle"],
                    cover_asset_id,
                    json.dumps(cluster["asset_ids"]),
                    cluster["start_date"],
                    cluster["end_date"],
                    cluster.get("city", ""),
                    cluster.get("country", ""),
                    self.clock(),
                    owner_id or "",
                ),
            )

    def list_album_suggestions(self, limit: int = 20, owner_id: str | None = None) -> list[dict]:
        limit = max(1, min(100, int(limit)))
        where = "status = 'pending'"
        params: list = []
        if owner_id is not None:
            where += " AND owner_id = ?"
            params.append(owner_id)
        params.append(limit)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"""
                SELECT cluster_key, title, subtitle, cover_asset_id, asset_ids, start_date, end_date
                FROM album_suggestions
                WHERE {where}
                ORDER BY end_date DESC
                LIMIT ?
                """,
                params,
            ).fetchall()
        return [
            {
                "cluster_key": r["cluster_key"],
                "title": r["title"],
                "subtitle": r["subtitle"],
                "cover_asset_id": r["cover_asset_id"],
                "asset_ids": json.loads(r["asset_ids"] or "[]"),
                "start_date": r["start_date"],
                "end_date": r["end_date"],
            }
            for r in rows
        ]

    def album_suggestion_owner(self, cluster_key: str) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute(
                "SELECT owner_id FROM album_suggestions WHERE cluster_key = ?", (cluster_key,)
            ).fetchone()
        return row["owner_id"] if row is not None else None

    def set_album_suggestion_status(self, cluster_key: str, status: str, owner_id: str | None = None) -> bool:
        with closing(self.connect()) as conn, conn:
            if owner_id is not None:
                cur = conn.execute(
                    "UPDATE album_suggestions SET status = ? WHERE cluster_key = ? AND owner_id = ?",
                    (status, cluster_key, owner_id),
                )
            else:
                cur = conn.execute(
                    "UPDATE album_suggestions SET status = ? WHERE cluster_key = ?",
                    (status, cluster_key),
                )
            return cur.rowcount > 0

    def recent_hashed_photos(self, owner_id: str, limit: int = 1000) -> list[dict]:
        """Recent camera photos with dHash + taken_at for near-duplicate burst detection."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT asset_id, owner_id, dhash, taken_at, quality, issues, frame_worthy, scene
                FROM photo_insights
                WHERE owner_id = ? AND category = 'photo' AND dhash != '' AND dhash != '-' AND taken_at != ''
                ORDER BY taken_at DESC
                LIMIT ?
                """,
                (owner_id, max(1, min(5000, int(limit)))),
            ).fetchall()
        return [dict(r) for r in rows]

    def has_unhashed(self, owner_id: str) -> bool:
        """Whether any analyzed camera photo of owner_id still lacks a dHash (backfill has work to do)."""
        with closing(self.connect()) as conn:
            row = conn.execute(
                "SELECT 1 FROM photo_insights WHERE owner_id = ? AND category = 'photo' AND dhash = '' LIMIT 1",
                (owner_id,),
            ).fetchone()
        return row is not None

    def unhashed_ids(self, owner_id: str, asset_ids: list[str]) -> set[str]:
        """Analyzed camera photos for owner_id that still lack dhash or taken_at."""
        if not asset_ids:
            return set()
        found: set[str] = set()
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"""
                    SELECT asset_id FROM photo_insights
                    WHERE owner_id = ? AND category = 'photo'
                      AND (dhash = '' OR taken_at = '')
                      AND asset_id IN ({_marks(chunk)})
                    """,
                    [owner_id, *chunk],
                ).fetchall()
                found.update(r["asset_id"] for r in rows)
        return found

    def fill_dhash(self, asset_id: str, dhash: str, taken_at: str) -> None:
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                UPDATE photo_insights
                SET dhash = CASE WHEN ? != '' THEN ? ELSE dhash END,
                    taken_at = CASE WHEN ? != '' THEN ? ELSE taken_at END
                WHERE asset_id = ?
                """,
                (dhash, dhash, taken_at, taken_at, asset_id),
            )

    def dhash_scan_page(self, lib_key: str = SERVER_LIBRARY) -> int:
        key = f"dhash_page:{lib_key}"
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT value FROM worker_state WHERE key = ?", (key,)).fetchone()
        try:
            return max(1, int(row["value"])) if row else 1
        except (TypeError, ValueError):
            return 1

    def set_dhash_scan_page(self, page: int, lib_key: str = SERVER_LIBRARY) -> None:
        key = f"dhash_page:{lib_key}"
        with closing(self.connect()) as conn, conn:
            conn.execute(
                "INSERT INTO worker_state (key, value) VALUES (?, ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                (key, str(max(1, int(page)))),
            )

    def known_similar_group_keys(self, owner_id: str) -> set[str]:
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT group_key FROM similar_groups WHERE owner_id = ?",
                (owner_id,),
            ).fetchall()
        return {r["group_key"] for r in rows}

    def save_similar_group(
        self,
        group_key: str,
        owner_id: str,
        asset_ids: list[str],
        best_asset_id: str,
        reason: str = "",
        taken_at: str = "",
        status: str = "pending",
    ) -> None:
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT OR IGNORE INTO similar_groups (
                    group_key, owner_id, asset_ids, best_asset_id, reason, taken_at, status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    group_key,
                    owner_id or "",
                    json.dumps(list(asset_ids)),
                    best_asset_id,
                    str(reason or "")[:160],
                    taken_at or "",
                    status,
                    self.clock(),
                ),
            )

    def list_similar_groups(self, owner_id: str, limit: int = 50) -> list[dict]:
        limit = max(1, min(100, int(limit)))
        with closing(self.connect()) as conn:
            rows = conn.execute(
                """
                SELECT group_key, asset_ids, best_asset_id, reason, taken_at
                FROM similar_groups
                WHERE owner_id = ? AND status = 'pending'
                ORDER BY taken_at DESC
                LIMIT ?
                """,
                (owner_id, limit),
            ).fetchall()
        return [
            {
                "group_key": r["group_key"],
                "asset_ids": json.loads(r["asset_ids"] or "[]"),
                "best_asset_id": r["best_asset_id"],
                "reason": r["reason"],
                "taken_at": r["taken_at"],
            }
            for r in rows
        ]

    def similar_group_owner(self, group_key: str) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute(
                "SELECT owner_id FROM similar_groups WHERE group_key = ?",
                (group_key,),
            ).fetchone()
        return row["owner_id"] if row else None

    def set_similar_group_status(self, group_key: str, status: str, owner_id: str | None = None) -> bool:
        with closing(self.connect()) as conn, conn:
            if owner_id is not None:
                cur = conn.execute(
                    "UPDATE similar_groups SET status = ? WHERE group_key = ? AND owner_id = ?",
                    (status, group_key, owner_id),
                )
            else:
                cur = conn.execute(
                    "UPDATE similar_groups SET status = ? WHERE group_key = ?",
                    (status, group_key),
                )
            return cur.rowcount > 0

    def remove_asset_from_similar_groups(self, asset_id: str) -> int:
        """Prunes a deleted asset from pending similar groups; resolves groups left with < 2 photos."""
        updated = 0
        with closing(self.connect()) as conn, conn:
            rows = conn.execute(
                "SELECT group_key, asset_ids, best_asset_id FROM similar_groups WHERE status = 'pending'"
            ).fetchall()
            for r in rows:
                ids = json.loads(r["asset_ids"] or "[]")
                if asset_id not in ids:
                    continue
                remaining = [aid for aid in ids if aid != asset_id]
                if len(remaining) < 2:
                    conn.execute(
                        "UPDATE similar_groups SET asset_ids = ?, status = 'resolved' WHERE group_key = ?",
                        (json.dumps(remaining), r["group_key"]),
                    )
                else:
                    best = r["best_asset_id"] if r["best_asset_id"] in remaining else remaining[0]
                    conn.execute(
                        "UPDATE similar_groups SET asset_ids = ?, best_asset_id = ? WHERE group_key = ?",
                        (json.dumps(remaining), best, r["group_key"]),
                    )
                updated += 1
        return updated

    def scenes_for(self, asset_ids: list[str], limit: int = 10) -> list[str]:
        if not asset_ids:
            return []
        scenes: list[str] = []
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"SELECT scene FROM photo_insights WHERE asset_id IN ({_marks(chunk)}) AND scene != '' LIMIT ?",
                    [*chunk, limit - len(scenes)],
                ).fetchall()
                scenes.extend(r["scene"] for r in rows)
                if len(scenes) >= limit:
                    break
        return scenes

    def best_cover(self, asset_ids: list[str]) -> str | None:
        if not asset_ids:
            return None
        best = None  # (frame_worthy, quality, asset_id): first chunk wins ties, as one query would
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                row = conn.execute(
                    f"""
                    SELECT asset_id, frame_worthy, quality FROM photo_insights
                    WHERE asset_id IN ({_marks(chunk)}) AND is_sensitive = 0 AND category = 'photo'
                    ORDER BY frame_worthy DESC, quality DESC
                    LIMIT 1
                    """,
                    chunk,
                ).fetchone()
                if row and (best is None or (row["frame_worthy"], row["quality"]) > best[:2]):
                    best = (row["frame_worthy"], row["quality"], row["asset_id"])
        return best[2] if best else asset_ids[len(asset_ids) // 2]

    def last_album_scan_date(self) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT value FROM worker_state WHERE key = 'album_scan_date'").fetchone()
        return row["value"] if row else None

    def set_last_album_scan_date(self, day: str):
        with closing(self.connect()) as conn, conn:
            conn.execute(
                "INSERT INTO worker_state (key, value) VALUES ('album_scan_date', ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                (day,),
            )


class OllamaAnalyzer:
    """Calls local Ollama /api/chat with a vision model and strict JSON schema."""

    def __init__(self, base_url: str, model: str, timeout: float = 180.0):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout
        self.session = requests.Session()

    def analyze(self, image_bytes: bytes) -> dict:
        img_b64 = base64.b64encode(image_bytes).decode("ascii")
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": PHOTO_AI_SCHEMA,
                "messages": [{"role": "user", "content": PHOTO_AI_PROMPT, "images": [img_b64]}],
            },
            timeout=self.timeout,
        )
        r.raise_for_status()
        content = r.json()["message"]["content"]
        return json.loads(content)

    def name_album(self, cluster: dict, scenes: list[str]) -> tuple[str, bool]:
        """Suggest a short, natural album title for a photo cluster (text-only, T-098)."""
        location = ", ".join(p for p in (cluster.get("city"), cluster.get("country")) if p) or "unknown location"
        scenes_text = "; ".join(scenes[:8]) if scenes else "no scene captions yet"
        prompt = (
            "Suggest a short, warm photo album title (2-5 words) for this cluster of family photos. "
            f"Location: {location}. Dates: {cluster['start_date']} to {cluster['end_date']}. "
            f"Photo count: {len(cluster['asset_ids'])}. Sample scenes: {scenes_text}. "
            "Set worth_album=true for trips, outings, holidays, birthdays or events; "
            "set worth_album=false only if it clearly looks like random mundane clutter."
        )
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": ALBUM_NAME_SCHEMA,
                "messages": [{"role": "user", "content": prompt}],
            },
            timeout=60.0,
        )
        r.raise_for_status()
        parsed = json.loads(r.json()["message"]["content"])
        return str(parsed.get("title") or "").strip(), bool(parsed.get("worth_album", True))

    def pick_best_similar(self, previews: list[bytes], meta: list[dict] | None = None) -> tuple[bool, int, str]:
        """Compare 2..6 near-duplicate burst photos in one multi-image call and pick the best shot."""
        encoded = [base64.b64encode(downscale_for_compare(p)).decode("ascii") for p in previews]
        prompt = (
            f"You are shown {len(encoded)} family photos taken moments apart, indexed 0 to {len(encoded) - 1} in order. "
            "First decide if they are near-duplicate variants of the same shot/moment (same_moment=true) "
            "or genuinely different scenes/moments that should all be kept separately (same_moment=false). "
            "If same_moment is true, pick best_index (0-based): prefer sharp focus, open eyes, genuine smiles, "
            "better framing, and no cut-off faces. "
            "Give a short, helpful reason (<= 100 chars) explaining why that shot is best."
        )
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={
                "model": self.model,
                "stream": False,
                "think": False,
                "format": SIMILAR_PICK_SCHEMA,
                "messages": [{"role": "user", "content": prompt, "images": encoded}],
            },
            timeout=self.timeout,
        )
        r.raise_for_status()
        parsed = json.loads(r.json()["message"]["content"])
        same_moment = bool(parsed.get("same_moment", False))
        idx = int(parsed.get("best_index", 0))
        if idx < 0 or idx >= len(encoded):
            idx = 0
        reason = str(parsed.get("reason") or "").strip()[:160]
        return same_moment, idx, reason


class ImmichTagger:
    """Mirrors `ai/*` tags to Immich; degrades gracefully if API key lacks tag.* permissions."""

    def __init__(self, immich, enabled: bool = True):
        self.immich = immich
        self.enabled = enabled
        self._tag_ids: dict[str, str] | None = None
        self._disabled_reason: str | None = None

    def _ensure_tags(self, extra: tuple[str, ...] = ()) -> dict[str, str] | None:
        if not self.enabled or self._disabled_reason:
            return None
        if self._tag_ids is not None and all(name in self._tag_ids for name in extra):
            return self._tag_ids
        try:
            names = list(dict.fromkeys([*ALL_AI_TAGS, *extra]))
            self._tag_ids = {**(self._tag_ids or {}), **self.immich.upsert_tags(names)}
            return self._tag_ids
        except requests.HTTPError as e:
            if e.response is not None and e.response.status_code in (401, 403):
                self._disabled_reason = "missing tag permissions"
                log.warning(
                    "Immich tagging disabled: IMMICH_API_KEY lacks tag.read, tag.create or tag.asset. "
                    "Insights are still saved locally in photo_ai.db."
                )
            else:
                log.warning("Immich tag setup failed: %s", e)
            return None
        except requests.RequestException as e:
            log.warning("Immich tag setup failed: %s", e)
            return None

    def _call_with_fresh_ids(self, action, extra: tuple[str, ...] = ()):
        """Runs `action(tag_map)`; if Immich rejects a cached tag id (someone deleted the tag,
        e.g. in Settings -> Timeline), re-creates the tags once and retries (T-093)."""
        tag_map = self._ensure_tags(extra)
        if not tag_map:
            return None
        try:
            return action(tag_map)
        except requests.HTTPError as e:
            if e.response is None or e.response.status_code not in (400, 404):
                raise
            log.info("Immich rejected a cached ai/* tag id (%s): re-creating tags", e.response.status_code)
            self._tag_ids = None
            tag_map = self._ensure_tags(extra)
            if not tag_map:
                return None
            return action(tag_map)

    def apply(self, asset_id: str, tag_names: list[str]) -> list[str]:
        if not tag_names:
            return []

        def tag(tag_map: dict[str, str]) -> list[str]:
            known = [name for name in tag_names if name in tag_map]
            if known:
                self.immich.tag_assets([tag_map[name] for name in known], [asset_id])
            return known

        try:
            # `extra` lets dynamic names (ai/person/<name>, T-131) be created on demand.
            return self._call_with_fresh_ids(tag, extra=tuple(tag_names)) or []
        except requests.RequestException as e:
            log.warning("Immich tagging failed for %s: %s", asset_id, e)
            return []

    def remove_named(self, asset_id: str, names: list[str]) -> bool:
        """Removes tags by value using the asset's current tag ids; never creates tags (T-131)."""
        if not self.enabled or not names:
            return False
        try:
            current = {t.get("value"): t.get("id") for t in self.immich.asset_info(asset_id).get("tags") or []}
            for name in names:
                tag_id = current.get(name)
                if tag_id:
                    self.immich.untag_asset(tag_id, asset_id)
            return True
        except requests.RequestException as e:
            log.warning("Immich untagging failed for %s: %s", asset_id, e)
            return False

    def remove_tag(self, asset_id: str, name: str) -> bool:
        """Takes one `ai/*` tag off an asset in Immich; True when done (or the tag doesn't exist)."""

        def untag(tag_map: dict[str, str]):
            if name in tag_map:
                self.immich.untag_asset(tag_map[name], asset_id)
            return True

        try:
            return bool(self._call_with_fresh_ids(untag))
        except requests.RequestException as e:
            log.warning("Immich untag %s failed for %s: %s", name, asset_id, e)
            return False

    def remove_cleanup_tags(self, asset_id: str, applied: list[str] | None = None) -> None:
        targets = [t for t in (applied or CLEANUP_TAGS) if t in CLEANUP_TAGS]
        for name in targets:
            def untag(tag_map: dict[str, str], name=name):
                if name in tag_map:
                    self.immich.untag_asset(tag_map[name], asset_id)

            try:
                self._call_with_fresh_ids(untag)
            except requests.RequestException as e:
                log.warning("Immich untag %s failed for %s: %s", name, asset_id, e)


@dataclass
class PhotoAiConfig:
    ollama_url: str = ""
    ollama_model: str = ""
    batch_size: int = 10
    interval_minutes: int = 30
    active_hours: tuple[int, int] | None = None
    tag_immich: bool = True

    @property
    def enabled(self) -> bool:
        return bool(self.ollama_url and self.ollama_model)

    @staticmethod
    def from_env() -> "PhotoAiConfig":
        return PhotoAiConfig(
            ollama_url=os.environ.get("OLLAMA_URL", "").strip(),
            ollama_model=os.environ.get("OLLAMA_MODEL", "").strip(),
            batch_size=_env_int("OLLAMA_BATCH_SIZE", 10),
            interval_minutes=_env_int("OLLAMA_INTERVAL_MINUTES", 30),
            active_hours=parse_active_hours(os.environ.get("OLLAMA_ACTIVE_HOURS", "")),
            tag_immich=os.environ.get("OLLAMA_TAG_IMMICH", "true").strip().lower() not in ("0", "false", "no"),
        )


@dataclass
class Library:
    """One Immich library the worker analyzes (T-104): the server's key, or a member's own key.

    `user_id` is None for the server library: it analyzes everything its key sees (its owner and
    partners in their timeline). A member library only picks assets that member owns.
    """

    key: str
    immich: object
    tagger: "ImmichTagger"
    user_id: str | None = None
    name: str = ""


SERVER_USER_RETRY_TTL = 60.0


class PhotoAiWorker:
    """Periodically analyzes unanalyzed Immich images via Ollama into PhotoAiStore."""

    def __init__(self, config: PhotoAiConfig, store: PhotoAiStore, immich, analyzer: OllamaAnalyzer,
                 tagger: ImmichTagger, now=datetime.now, client_factory=None, clock=time.monotonic,
                 ollama_lock=None):
        self.config = config
        self.store = store
        self.immich = immich
        self.analyzer = analyzer
        self.tagger = tagger
        self.now = now
        self.clock = clock
        # One Ollama, one analysis at a time: shared with the video AI worker (T-130).
        self._ollama_lock = ollama_lock if ollama_lock is not None else threading.Lock()
        # api_key -> Immich client for a member's library (T-104); None: members are not analyzed.
        self.client_factory = client_factory
        # Guards state shared with request threads (status, member keys, the server key's owner).
        self._lock = threading.Lock()
        self._running = False
        self._last_error: str | None = None
        self._stop = threading.Event()
        self._turn = 0
        self._member_clients: dict[str, tuple[object, ImmichTagger]] = {}
        self._server_user: dict | None = None
        self._server_user_resolved = False
        self._server_user_retry_at = 0.0

    @property
    def running(self) -> bool:
        with self._lock:
            return self._running

    @running.setter
    def running(self, value: bool):
        with self._lock:
            self._running = value

    @property
    def last_error(self) -> str | None:
        with self._lock:
            return self._last_error

    @last_error.setter
    def last_error(self, value: str | None):
        with self._lock:
            self._last_error = value

    def evict_member(self, user_id: str):
        """Drop cached client/tagger (holding the member's API key) from RAM when they opt out (T-108)."""
        with self._lock:
            self._member_clients.pop(user_id, None)

    def libraries(self) -> list[Library]:
        """The server library first, then every member who added a key in the app (T-104)."""
        libs = [Library(SERVER_LIBRARY, self.immich, self.tagger)]
        if self.client_factory is None:
            return libs
        for row in self.store.library_keys():
            with self._lock:
                cached = self._member_clients.get(row["user_id"])
                if cached is None or cached[0] is None or getattr(cached[0], "api_key", None) != row["api_key"]:
                    client = self.client_factory(row["api_key"])
                    cached = (client, ImmichTagger(client, enabled=self.config.tag_immich))
                    self._member_clients[row["user_id"]] = cached
            libs.append(Library(row["user_id"], cached[0], cached[1], row["user_id"], row["user_name"]))
        return libs

    def server_user(self) -> dict | None:
        """Whose library the server's own key is, {"id", "name"}.

        Cached permanently once resolved or on 401/403 (missing user.read); retried after
        SERVER_USER_RETRY_TTL on transient network/server errors (T-108).
        """
        now = self.clock()
        with self._lock:
            if self._server_user_resolved:
                return self._server_user
            if now < self._server_user_retry_at:
                return None
        # The network call runs outside the lock; a parallel caller at worst asks Immich twice.
        try:
            me = self.immich.me()
            user = me if isinstance(me, dict) and me.get("id") else None
            with self._lock:
                self._server_user = user
                self._server_user_resolved = True
            return user
        except requests.HTTPError as e:
            if e.response is not None and e.response.status_code in (401, 403):
                log.info("Can't tell whose library IMMICH_API_KEY is (%s); add user.read to see it", e)
                with self._lock:
                    self._server_user = None
                    self._server_user_resolved = True
            else:
                log.warning("Could not fetch IMMICH_API_KEY owner (%s); will retry", e)
                with self._lock:
                    self._server_user_retry_at = now + SERVER_USER_RETRY_TTL
            return None
        except Exception as e:
            log.warning("Could not fetch IMMICH_API_KEY owner (%s); will retry", e)
            with self._lock:
                self._server_user_retry_at = now + SERVER_USER_RETRY_TTL
            return None

    def server_user_id(self) -> str | None:
        user = self.server_user()
        return user["id"] if user else None

    def tagger_for_asset(self, asset_id: str) -> ImmichTagger:
        return self._tagger_for(self.store.owners_of([asset_id]).get(asset_id, ""), self.libraries())

    def tagger_for_owner(self, owner_id: str) -> ImmichTagger:
        return self._tagger_for(owner_id, self.libraries())

    def _tagger_for(self, owner_id: str, libs: list[Library]) -> ImmichTagger:
        """Only an asset's owner may tag it in Immich: their own key's tagger, else the server's."""
        for lib in libs:
            if lib.user_id and lib.user_id == owner_id:
                return lib.tagger
        return self.tagger

    def run_batch(self) -> int:
        """Analyze up to config.batch_size new images. Returns count analyzed.

        A failure tied to one photo (preview missing, invalid model JSON) is recorded and the
        batch moves on; after MAX_ATTEMPTS the photo is skipped. Ollama or Immich being
        unreachable stops the batch without blaming the photo (T-093). Waits for the shared
        Ollama lock so the video AI never analyzes at the same time (T-130).
        """
        if not self.config.enabled:
            return 0
        if not in_active_hours(self.config.active_hours, self.now()):
            return 0
        with self._ollama_lock:
            self.running = True
            analyzed = 0
            errors: list[str] = []
            libs = self.libraries()
            # One library per batch, in turn, so a second member doesn't wait for the first library (T-104).
            lib = libs[self._turn % len(libs)]
            self._turn += 1
            try:
                self.fill_unknown_owners()
                if lib.user_id:
                    self._tag_backlog(lib)
                todo = self._pick_unanalyzed(self.config.batch_size, lib)
                for asset_id, owner_id, taken_at in todo:
                    if self._stop.is_set():
                        break
                    preview_unreadable = False
                    try:
                        preview = lib.immich.preview_bytes(asset_id)
                        raw_dhash = compute_dhash(preview)
                        preview_unreadable = not raw_dhash
                        dhash = raw_dhash or "-"
                        insight = self.analyzer.analyze(preview)
                        tags = tags_for_insight(insight)
                    except (requests.ConnectionError, requests.Timeout):
                        raise  # the service is down, not this photo's fault
                    except Exception as e:
                        corrupted = preview_unreadable or (
                            isinstance(e, requests.HTTPError)
                            and e.response is not None
                            and e.response.status_code in (415, 422, 500)
                        )
                        attempts = self.store.record_failure(
                            asset_id, str(e), owner_id=owner_id or lib.user_id or "", corrupted=corrupted
                        )
                        if corrupted and attempts >= MAX_ATTEMPTS:
                            try:
                                self._tagger_for(owner_id or lib.user_id or "", libs).apply(
                                    asset_id, ["ai/cleanup/low-quality"]
                                )
                            except Exception as tag_err:
                                log.info("Photo AI: could not tag corrupted photo %s: %s", asset_id, tag_err)
                        log.warning("Photo AI analysis of %s failed (attempt %s/%s): %s",
                                    asset_id, attempts, MAX_ATTEMPTS, e)
                        errors.append(f"{asset_id}: {e}")
                        continue
                    applied = self._tagger_for(owner_id, libs).apply(asset_id, tags)
                    self.store.save(
                        asset_id, self.config.ollama_model, insight, applied,
                        owner_id=owner_id, dhash=dhash, taken_at=taken_at,
                    )
                    analyzed += 1
                if lib.user_id:
                    self.store.set_library_error(lib.user_id, errors[-1] if errors else "")
                try:
                    self.backfill_dhashes(lib)
                except Exception as e:  # never let the backfill cost this cycle its Similar groups or albums
                    log.warning("dHash backfill failed (%s library): %s", lib.name or lib.key, e)
                self.refresh_similar_groups(lib)
                today = self.now().date().isoformat()
                if self.store.last_album_scan_date() != today:
                    self.refresh_album_suggestions()
                    self.store.set_last_album_scan_date(today)
                self.last_error = errors[-1] if errors else None
            except Exception as e:
                log.warning("Photo AI batch failed (%s library): %s", lib.name or lib.key, e)
                self.last_error = str(e)
                if lib.user_id:
                    self.store.set_library_error(lib.user_id, str(e))
            finally:
                self.running = False
        return analyzed

    def fill_unknown_owners(self, limit: int = 50) -> int:
        """Asks Immich who owns photos analyzed before T-104 recorded owners, a few at a time."""
        if not hasattr(self.immich, "asset_owner"):
            return 0
        owners: dict[str, str] = {}
        for asset_id in self.store.unknown_owner_ids(limit):
            try:
                owners[asset_id] = self.immich.asset_owner(asset_id) or GONE_OWNER
            except requests.HTTPError as e:
                if e.response is None or e.response.status_code not in (400, 404):
                    raise
                # Gone from Immich (deleted): marked so the queue moves on instead of asking forever.
                owners[asset_id] = GONE_OWNER
        self.store.fill_owners(owners)
        return len(owners)

    def _tag_backlog(self, lib: Library, limit: int = 60) -> int:
        """Tags a member's photos analyzed before their key arrived (through a partner's key)."""
        done = 0
        for row in self.store.untagged_for_owner(lib.user_id, limit):
            tags = tags_for_insight(row)
            applied = lib.tagger.apply(row["asset_id"], tags) if tags else []
            if applied:
                self.store.set_tags_applied(row["asset_id"], applied)
                done += 1
        return done

    def refresh_album_suggestions(self, max_pages: int = 5) -> int:
        """Cluster unassigned Immich photos by location/date and name new clusters via Ollama (T-098, T-108)."""
        if not hasattr(self.immich, "unassigned_images"):
            return 0
        owner_id = self.server_user_id() or ""
        if owner_id:
            self.store.claim_unowned_album_suggestions(owner_id)
        items: list[dict] = []
        for page in range(1, max_pages + 1):
            batch, has_next = self.immich.unassigned_images(page=page, size=100)
            items.extend(batch)
            if not has_next or not batch:
                break
        if owner_id:
            items = [a for a in items if a.get("ownerId") in (None, "", owner_id)]
        clusters = cluster_album_candidates(items)
        known = self.store.known_album_keys(owner_id=owner_id)
        added = 0
        for cluster in clusters:
            if cluster["cluster_key"] in known:
                continue
            scenes = self.store.scenes_for(cluster["asset_ids"])
            title, worth = cluster["fallback_title"], True
            if hasattr(self.analyzer, "name_album"):
                try:
                    suggested, worth = self.analyzer.name_album(cluster, scenes)
                    if suggested:
                        title = suggested
                except Exception as e:
                    log.warning("Album naming failed for %s: %s", cluster["cluster_key"], e)
            if not worth:
                continue
            cover = self.store.best_cover(cluster["asset_ids"]) or cluster["asset_ids"][0]
            self.store.save_album_suggestion(cluster, title, cover, owner_id=owner_id)
            added += 1
        return added

    def backfill_dhashes(self, lib: Library | None = None, limit: int = 80, max_pages: int = 10) -> int:
        """Compute dHash + taken_at for already-analyzed photos (no Ollama call) so Similar works retroactively."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        owner_id = lib.user_id or self.server_user_id() or ""
        if not owner_id or not hasattr(lib.immich, "preview_bytes"):
            return 0
        if not self.store.has_unhashed(owner_id):
            return 0  # everything already hashed: don't page through Immich every cycle
        filled = 0
        page = self.store.dhash_scan_page(lib.key)
        scanned = 0
        has_next = True
        while has_next and filled < limit and scanned < max_pages and not self._stop.is_set():
            items, has_next = lib.immich.recent_images(page=page, size=100)
            scanned += 1
            if not items:
                break
            taken = {
                a["id"]: (a.get("localDateTime") or a.get("fileCreatedAt") or "")
                for a in items
                if "id" in a
                and (a.get("localDateTime") or a.get("fileCreatedAt"))
                and (a.get("ownerId") in (None, "", owner_id))
            }
            missing = self.store.unhashed_ids(owner_id, list(taken))
            for aid in taken:
                if filled >= limit or self._stop.is_set():
                    break
                if aid not in missing:
                    continue
                try:
                    preview = lib.immich.preview_bytes(aid)
                    dhash = compute_dhash(preview) or "-"
                except requests.HTTPError as e:
                    if e.response is not None and e.response.status_code in (400, 404):
                        dhash = "-"
                    else:
                        raise
                except Exception:
                    dhash = "-"
                self.store.fill_dhash(aid, dhash, taken.get(aid, ""))
                filled += 1
            if filled >= limit:
                break
            page += 1
        self.store.set_dhash_scan_page(page if has_next else 1, lib.key)
        return filled

    def refresh_similar_groups(self, lib: Library | None = None, max_new: int = 10) -> int:
        """Detect near-duplicate bursts for one library and pick each group's best shot via Vision LLM."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        owner_id = lib.user_id or self.server_user_id() or ""
        if not owner_id:
            return 0
        rows = self.store.recent_hashed_photos(owner_id)
        if len(rows) < 2:
            return 0
        groups = cluster_similar_photos(rows)
        known = self.store.known_similar_group_keys(owner_id)
        added = 0
        for group in groups:
            if self._stop.is_set() or added >= max_new:
                break
            if group["group_key"] in known:
                continue
            asset_ids = group["asset_ids"]
            same_moment = True
            best_asset_id = _fallback_best_asset(group["rows"])
            reason = "Highest photo quality in this burst"
            if hasattr(self.analyzer, "pick_best_similar") and hasattr(lib.immich, "preview_bytes"):
                try:
                    previews = [lib.immich.preview_bytes(aid) for aid in asset_ids]
                    same_moment, best_idx, ai_reason = self.analyzer.pick_best_similar(previews, group["rows"])
                    best_asset_id = asset_ids[best_idx]
                    if ai_reason:
                        reason = ai_reason
                except Exception as e:
                    log.warning("Similar-photo AI comparison failed for %s: %s", group["group_key"], e)
            self.store.save_similar_group(
                group_key=group["group_key"],
                owner_id=owner_id,
                asset_ids=asset_ids,
                best_asset_id=best_asset_id,
                reason=reason if same_moment else "",
                taken_at=group["taken_at"],
                status="pending" if same_moment else "not_similar",
            )
            if same_moment:
                added += 1
        return added

    def _pick_unanalyzed(self, limit: int, lib: Library | None = None) -> list[tuple[str, str, str]]:
        """(asset_id, owner_id, taken_at) to analyze. Newest page first (fresh uploads), then a deep scan
        resumed from the stored page, so libraries larger than MAX_SCAN_PAGES pages are covered
        over several batches (T-093). A member library only takes that member's assets (T-104)."""
        lib = lib or Library(SERVER_LIBRARY, self.immich, self.tagger)
        chosen: list[tuple[str, str, str]] = []
        chosen_ids: set[str] = set()

        def take(page: int) -> bool:
            items, has_next = lib.immich.recent_images(page=page, size=100)
            owners = {a["id"]: a.get("ownerId") or "" for a in items if "id" in a}
            taken = {a["id"]: (a.get("localDateTime") or a.get("fileCreatedAt") or "") for a in items if "id" in a}
            if lib.user_id:
                owners = {aid: o for aid, o in owners.items() if o == lib.user_id}
            ids = list(owners)
            seen = self.store.existing_ids(ids)
            # Rows analyzed before T-104 learn their owner, so the right key can tag them.
            self.store.fill_owners({aid: owners[aid] for aid in seen if owners[aid]})
            for aid in ids:
                if len(chosen) >= limit:
                    break
                if aid not in seen and aid not in chosen_ids:
                    chosen.append((aid, owners[aid], taken.get(aid, "")))
                    chosen_ids.add(aid)
            return has_next and bool(items)

        has_next = take(1)
        page = max(2, self.store.scan_page(lib.key))
        scanned = 1
        while has_next and len(chosen) < limit and scanned < MAX_SCAN_PAGES:
            has_next = take(page)
            scanned += 1
            if len(chosen) >= limit:
                break  # resume on this page: it may hold more unanalyzed photos
            page += 1
        # At the end of the library the next deep scan starts over from page 2.
        self.store.set_scan_page(page if has_next else 2, lib.key)
        return chosen

    def reconcile_best_tags(self) -> int:
        """Takes "Best" off photos tagged under an older, looser rule (T-103). Returns how many."""
        fixed = 0
        libs = self.libraries()
        stale = self.store.stale_best_tags()
        owners = self.store.owners_of([aid for aid, _ in stale])
        for asset_id, applied in stale:
            if self._tagger_for(owners.get(asset_id, ""), libs).remove_tag(asset_id, FRAME_WORTHY_TAG):
                self.store.set_tags_applied(asset_id, [t for t in applied if t != FRAME_WORTHY_TAG])
                fixed += 1
        if fixed:
            log.info("Photo AI: took ai/best/frame-worthy off %s photos that no longer qualify", fixed)
        return fixed

    def start(self):
        if not self.config.enabled:
            return
        log.info(
            "Photo AI worker enabled: model=%s batch=%s every %s min (Immich tagging=%s)",
            self.config.ollama_model, self.config.batch_size,
            self.config.interval_minutes, self.config.tag_immich,
        )

        def loop():
            # One bounded owner pass, so the Best clean-up below mostly untags with the right key;
            # the rest is backfilled a few per batch by run_batch(), so new photos are analyzed
            # right away instead of after a library-wide owner scan.
            try:
                self.fill_unknown_owners(limit=200)
            except Exception as e:
                log.warning("Photo AI owner backfill failed: %s", e)
            try:
                self.reconcile_best_tags()
            except Exception as e:
                log.warning("Photo AI best-tag cleanup failed: %s", e)
            while not self._stop.is_set():
                self.run_batch()
                self._stop.wait(timeout=self.config.interval_minutes * 60)

        threading.Thread(target=loop, daemon=True, name="photo-ai").start()
