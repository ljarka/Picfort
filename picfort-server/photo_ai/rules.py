"""Tagging rules, LLM prompt/schema, and active-hours helpers for Photo AI."""

import logging
import os
from datetime import datetime

log = logging.getLogger("photo_ai")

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
        # Bounded: without maxItems the model can repeat one issue until the request times out.
        "issues": {"type": "array", "items": {"type": "string", "enum": list(ISSUES)}, "maxItems": len(ISSUES)},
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


