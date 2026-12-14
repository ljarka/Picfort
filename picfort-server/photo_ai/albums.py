"""Perceptual hashing (dHash), similar-photo bursts, and album candidate clustering."""

import hashlib
import io
import json
from datetime import date, datetime

from PIL import Image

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

