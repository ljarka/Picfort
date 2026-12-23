"""Optional video transcription and descriptions (ADR 0022, T-122, T-124).

Speech is transcribed by a **local** model in the family's own Ollama (`gemma4:e4b`, through its
OpenAI-compatible `/v1/audio/transcriptions`), never by a cloud service: a transcription or Ollama
URL that resolves to a public address is refused. `ffmpeg` (in the image) pulls 16 kHz mono audio
and a few keyframes out of Immich's playback stream. The audio is cut at pauses into pieces of a
few seconds, so each transcribed piece is a caption with its own start and end. When `OLLAMA_MODEL`
is set too, keyframes + transcript become a title and a short description, written into the asset's
empty **Immich** description — Immich is the only place descriptions live (T-124). Transcripts and
captions live in `video_ai.db` and are served on `/video-insights/*`.
"""

import base64
import ipaddress
import json
import logging
import os
import re
import shutil
import socket
import subprocess
import tempfile
import threading
import wave
from contextlib import closing
from dataclasses import dataclass
from datetime import datetime
from urllib.parse import urlparse

import requests

from photo_ai import MAX_ATTEMPTS, SERVER_LIBRARY, _chunks, _env_int, _marks, in_active_hours, parse_active_hours
from face_match import decode_embedding, encode_embedding, match_video_people
from immich import MissingPermission, MissingPermissions, forbidden
from store import SqliteStore

log = logging.getLogger("video_ai")

STATUSES = ("done", "no_audio", "too_long")
# Pages of 100 the worker reads per batch while looking for unanalyzed videos.
MAX_SCAN_PAGES = 20
# Transcript characters sent to Ollama; keeps the prompt within a small model's context.
PROMPT_TRANSCRIPT_CHARS = 6000
# Longest description written back to Immich when there is no Ollama summary.
IMMICH_DESCRIPTION_CHARS = 2000
# Keyframes for the description (T-139): one per KEYFRAME_EVERY_SECONDS of video, at least
# KEYFRAME_MIN (short clips) and at most KEYFRAME_MAX (keeps the vision prompt small).
KEYFRAME_MIN = 3
KEYFRAME_MAX = 8
KEYFRAME_EVERY_SECONDS = 15
KEYFRAME_MAX_SIDE = 512

# Caption pieces: cut at the pause closest to TARGET seconds, never shorter than MIN (unless the
# audio ends) and never longer than MAX (then cut hard; the model takes 30 s at most).
PIECE_MIN_SECONDS = 3.0
PIECE_TARGET_SECONDS = 7.0
PIECE_MAX_SECONDS = 15.0
# ffmpeg silencedetect: quieter than this for at least this long is a pause.
SILENCE_NOISE_DB = -35
SILENCE_MIN_SECONDS = 0.35
# A piece that is this silent is not sent to the model (it only invites made-up words).
SILENT_PIECE_SHARE = 0.9

# Best video scoring (T-125): selective LLM pick + minimum visual quality, interest and duration.
BEST_VIDEO_TAG = "ai/best/video"
BEST_MIN_QUALITY = 4
BEST_MIN_INTEREST = 4
BEST_MIN_DURATION_SEC = 2.0

DESCRIPTION_SCHEMA = {
    "type": "object",
    "properties": {
        "summary": {"type": "string"},
        "description": {"type": "string"},
        "has_face": {"type": "boolean"},
        "quality": {"type": "integer", "minimum": 1, "maximum": 5},
        "interest": {"type": "integer", "minimum": 1, "maximum": 5},
        "is_best": {"type": "boolean"},
    },
    "required": ["summary", "description", "has_face", "quality", "interest", "is_best"],
}

DESCRIPTION_PROMPT = """You describe and score a family video for the family's private photo library.
You get frames spread evenly over the video, in order, and a transcript of what is said in it (it may be
empty or imperfect). Answer in JSON:
- "summary": a short title, at most 8 words, no quotes or emoji;
- "description": 2-3 warm, factual sentences: what is seen, what happens, what is said;
- "has_face": true when a human face is clearly visible in any frame, else false;
- "quality": integer 1-5 for visual quality of the frames (1 = dark, blurry or pocket recording;
  5 = crisp, well-lit, clear framing);
- "interest": integer 1-5 for how memorable and worth replaying this moment is for a family
  (1 = accidental, mundane or screen recording; 5 = genuine highlight such as milestones,
  celebrations, funny lines or scenic moments);
- "is_best": true ONLY for standout, memorable family videos worth replaying (both good visual
  quality AND an interesting moment); be selective — most videos should be false.
Do not invent names that are not in the transcript. Write in {language}.

Transcript:
{transcript}"""


def _clamp_score(value) -> int:
    """Coerce an LLM 1..5 score to int; returns 0 when missing or invalid."""
    if isinstance(value, bool):
        return 0
    try:
        n = int(value)
    except (TypeError, ValueError):
        return 0
    return max(1, min(5, n)) if n > 0 else 0


def is_best_video(quality: int, interest: int, best_flag: bool, duration_sec: float | None) -> bool:
    """Strict gate for ai/best/video (T-125): LLM must pick it, both scores >= 4, and not a tiny clip."""
    if not best_flag or quality < BEST_MIN_QUALITY or interest < BEST_MIN_INTEREST:
        return False
    return duration_sec is None or duration_sec >= BEST_MIN_DURATION_SEC

LANGUAGE_NAMES = {
    "pl": "Polish", "en": "English", "de": "German", "fr": "French", "es": "Spanish", "it": "Italian",
    "uk": "Ukrainian", "ru": "Russian", "cs": "Czech", "sk": "Slovak", "nl": "Dutch", "pt": "Portuguese",
    "sv": "Swedish", "no": "Norwegian", "da": "Danish", "fi": "Finnish", "lt": "Lithuanian",
    "hu": "Hungarian", "ro": "Romanian", "tr": "Turkish",
}

# Hostnames that only ever name a machine in the home network (or the Docker host).
LOCAL_SUFFIXES = (".local", ".lan", ".home.arpa", ".internal", ".localdomain")


def local_url_problem(name: str, url: str, resolve=socket.getaddrinfo) -> str | None:
    """Why `url` (setting `name`) is not on the family's own network, or None when it is.

    Family audio and frames must not leave home (owner decision, ADR 0022): loopback, private,
    link-local and CGNAT addresses are fine, and so are single-label and home-network names;
    anything that resolves to a public address is refused.
    """
    parsed = urlparse(url or "")
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return f"{name} must be an http(s) URL, got {url!r}"
    host = parsed.hostname.lower()
    try:
        addresses = [ipaddress.ip_address(host)]
    except ValueError:
        if host == "localhost" or "." not in host or host.endswith(LOCAL_SUFFIXES):
            return None
        try:
            addresses = [ipaddress.ip_address(info[4][0].split("%")[0]) for info in resolve(host, None)]
        except (OSError, ValueError) as e:
            return f"{name} host {host} does not resolve ({e})"
    public = [str(a) for a in addresses if a.is_global]
    if public:
        return (f"{name} {host} is a public address ({public[0]}): video AI runs only on the family's "
                "own machines, not a cloud service")
    return None


def plan_pieces(duration: float, silences: list[tuple[float, float]]) -> list[tuple[float, float]]:
    """Cuts `duration` seconds of audio into caption pieces at pauses (middle of each silence)."""
    if duration <= 0:
        return []
    cuts = sorted((a + b) / 2 for a, b in silences if 0 < (a + b) / 2 < duration)
    pieces = []
    start = 0.0
    while duration - start > PIECE_MAX_SECONDS:
        options = [c for c in cuts if start + PIECE_MIN_SECONDS <= c <= start + PIECE_MAX_SECONDS]
        cut = min(options, key=lambda c: abs(c - start - PIECE_TARGET_SECONDS)) if options \
            else start + PIECE_MAX_SECONDS
        pieces.append((round(start, 2), round(cut, 2)))
        start = cut
    pieces.append((round(start, 2), round(duration, 2)))
    return pieces


def silent_share(start: float, end: float, silences: list[tuple[float, float]]) -> float:
    """How much of [start, end] is silence, 0..1."""
    if end <= start:
        return 1.0
    quiet = sum(max(0.0, min(end, b) - max(start, a)) for a, b in silences)
    return min(1.0, quiet / (end - start))


def slice_wav(src: str, dst: str, start: float, end: float):
    """Copies [start, end] seconds of a PCM WAV into `dst` (no re-encoding)."""
    with closing(wave.open(src, "rb")) as w:
        rate = w.getframerate()
        w.setpos(min(w.getnframes(), int(start * rate)))
        frames = w.readframes(max(0, int((end - start) * rate)))
        with closing(wave.open(dst, "wb")) as out:
            out.setparams(w.getparams())
            out.writeframes(frames)


def keyframe_positions(duration: float | None) -> list[float]:
    """Seconds to take keyframes at (T-139): one per KEYFRAME_EVERY_SECONDS, KEYFRAME_MIN..MAX,
    each in the middle of an equal slice, so the start and the very end (often black) are skipped."""
    if not duration:
        return [0.0]
    count = max(KEYFRAME_MIN, min(KEYFRAME_MAX, round(duration / KEYFRAME_EVERY_SECONDS)))
    return [duration * (i + 0.5) / count for i in range(count)]


def parse_duration(value) -> float | None:
    """Immich's "H:MM:SS.ffffff" or v3+ integer milliseconds (and ffprobe's seconds string) into seconds."""
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return (float(value) / 1000.0) or None
    try:
        parts = [float(p) for p in str(value).strip().split(":")]
    except ValueError:
        return None
    seconds = 0.0
    for p in parts:
        seconds = seconds * 60 + p
    return seconds or None


def _shorten(text: str, limit: int) -> str:
    text = " ".join(text.split())
    if len(text) <= limit:
        return text
    cut = text[:limit - 1].rsplit(" ", 1)[0]
    return cut + "…"


def immich_description(summary: str, description: str, transcript: str) -> str:
    """Text written into an empty Immich description: the AI title and description, else the transcript."""
    if summary or description:
        return "\n\n".join(p for p in (summary.strip(), description.strip()) if p)
    return _shorten(transcript, IMMICH_DESCRIPTION_CHARS) if transcript.strip() else ""


@dataclass
class VideoAiConfig:
    # Off unless a speech model is named: an audio-capable model in the family's Ollama.
    transcribe_model: str = ""
    # Ollama (or another local OpenAI-compatible speech server); defaults to OLLAMA_URL.
    transcribe_url: str = ""
    language: str = ""
    transcribe_timeout: int = 120
    ollama_url: str = ""
    ollama_model: str = ""
    batch_size: int = 5
    interval_minutes: int = 30
    active_hours: tuple[int, int] | None = None
    max_duration_seconds: int = 600
    write_immich_description: bool = True
    # Staggered start after boot: the photo AI owns the first Ollama slot (T-130).
    start_delay_minutes: int = 15
    # Immich machine-learning URL for face matching (T-131); empty = matching off.
    ml_url: str = ""
    face_model: str = "buffalo_l"
    face_max_distance: float = 0.5

    @property
    def enabled(self) -> bool:
        return bool(self.transcribe_model and self.transcribe_url)

    @property
    def ollama_configured(self) -> bool:
        return bool(self.ollama_url and self.ollama_model)

    @staticmethod
    def from_env() -> "VideoAiConfig":
        hours = os.environ.get("VIDEO_AI_ACTIVE_HOURS", "").strip() or os.environ.get("OLLAMA_ACTIVE_HOURS", "")
        ollama_url = os.environ.get("OLLAMA_URL", "").strip().rstrip("/")
        return VideoAiConfig(
            transcribe_model=os.environ.get("VIDEO_AI_TRANSCRIBE_MODEL", "").strip(),
            transcribe_url=os.environ.get("VIDEO_AI_TRANSCRIBE_URL", "").strip().rstrip("/") or ollama_url,
            language=os.environ.get("VIDEO_AI_LANGUAGE", "").strip().lower(),
            transcribe_timeout=_env_int("VIDEO_AI_TRANSCRIBE_TIMEOUT_SECONDS", 120),
            ollama_url=ollama_url,
            ollama_model=os.environ.get("OLLAMA_MODEL", "").strip(),
            batch_size=_env_int("VIDEO_AI_BATCH_SIZE", 5),
            interval_minutes=_env_int("VIDEO_AI_INTERVAL_MINUTES", 30),
            active_hours=parse_active_hours(hours),
            max_duration_seconds=_env_int("VIDEO_AI_MAX_DURATION_SECONDS", 600),
            write_immich_description=os.environ.get("VIDEO_AI_WRITE_IMMICH_DESCRIPTION", "true").strip().lower()
            not in ("0", "false", "no"),
            start_delay_minutes=_env_int("VIDEO_AI_START_DELAY_MINUTES", 15),
            ml_url=os.environ.get("IMMICH_ML_URL", "").strip().rstrip("/"),
            face_model=os.environ.get("IMMICH_ML_FACE_MODEL", "buffalo_l").strip() or "buffalo_l",
            face_max_distance=float(os.environ.get("VIDEO_AI_FACE_MAX_DISTANCE", "0.5") or 0.5),
        )


class VideoAiStore(SqliteStore):
    SCHEMA_VERSION = 7
    NAME = "video_ai"
    # T-124: descriptions live only in Immich; the old copies stay in the .v1.bak backup.
    # T-131: face gate flag + reference face embeddings per library owner.
    # T-134: matched people names, for the dashboard statistics.
    # T-142: corrupted media failures surface in Clean up until kept or trashed.
    # v6: Immich v3+ returns duration in milliseconds; clear wrongly marked too_long rows and rescan.
    # T-125: quality & interest 1-5 scores + selective is_best flag (ai/best/video).
    MIGRATIONS = {
        1: [
            "ALTER TABLE video_insights DROP COLUMN summary",
            "ALTER TABLE video_insights DROP COLUMN description",
        ],
        2: [
            "ALTER TABLE video_insights ADD COLUMN has_face INTEGER NOT NULL DEFAULT 0",
            """
            CREATE TABLE person_faces (
                owner_id   TEXT NOT NULL,
                person_id  TEXT NOT NULL,
                name       TEXT NOT NULL DEFAULT '',
                embedding  TEXT NOT NULL,
                fetched_at TEXT NOT NULL,
                PRIMARY KEY (owner_id, person_id)
            )
            """,
        ],
        3: [
            "ALTER TABLE video_insights ADD COLUMN people_json TEXT NOT NULL DEFAULT '[]'",
        ],
        4: [
            "ALTER TABLE video_failures ADD COLUMN corrupted INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE video_failures ADD COLUMN dismissed INTEGER NOT NULL DEFAULT 0",
            "UPDATE video_failures SET corrupted = 1 "
            "WHERE attempts >= 3 AND (last_error LIKE 'ffprobe failed:%' OR last_error LIKE 'ffmpeg failed:%')",
        ],
        5: [
            "DELETE FROM video_insights WHERE status = 'too_long'",
            "DELETE FROM worker_state WHERE key LIKE 'scan_page:%'",
        ],
        6: [
            "ALTER TABLE video_insights ADD COLUMN quality INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE video_insights ADD COLUMN interest INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE video_insights ADD COLUMN is_best INTEGER NOT NULL DEFAULT 0",
        ],
    }
    SCHEMA = """
    CREATE TABLE video_insights (
        asset_id                   TEXT PRIMARY KEY,
        owner_id                   TEXT NOT NULL DEFAULT '',
        status                     TEXT NOT NULL,
        language                   TEXT NOT NULL DEFAULT '',
        transcript                 TEXT NOT NULL DEFAULT '',
        segments_json              TEXT NOT NULL DEFAULT '[]',
        duration_sec               REAL,
        model_transcribe           TEXT NOT NULL DEFAULT '',
        model_llm                  TEXT NOT NULL DEFAULT '',
        immich_description_written INTEGER NOT NULL DEFAULT 0,
        has_face                   INTEGER NOT NULL DEFAULT 0,
        people_json                TEXT NOT NULL DEFAULT '[]',
        quality                    INTEGER NOT NULL DEFAULT 0,
        interest                   INTEGER NOT NULL DEFAULT 0,
        is_best                    INTEGER NOT NULL DEFAULT 0,
        created_at                 TEXT NOT NULL,
        updated_at                 TEXT NOT NULL
    );
    CREATE INDEX idx_video_insights_owner ON video_insights(owner_id);
    -- Reference face embeddings of the owner's Immich people (T-131), refreshed every 24 h.
    CREATE TABLE person_faces (
        owner_id   TEXT NOT NULL,
        person_id  TEXT NOT NULL,
        name       TEXT NOT NULL DEFAULT '',
        embedding  TEXT NOT NULL,
        fetched_at TEXT NOT NULL,
        PRIMARY KEY (owner_id, person_id)
    );
    -- Videos whose analysis failed (download, ffmpeg, transcription error); skipped after MAX_ATTEMPTS.
    CREATE TABLE video_failures (
        asset_id   TEXT PRIMARY KEY,
        owner_id   TEXT NOT NULL DEFAULT '',
        attempts   INTEGER NOT NULL DEFAULT 0,
        last_error TEXT NOT NULL DEFAULT '',
        corrupted  INTEGER NOT NULL DEFAULT 0,
        dismissed  INTEGER NOT NULL DEFAULT 0,
        updated_at TEXT NOT NULL
    );
    -- Worker bookkeeping: the library page each deep scan resumes from.
    CREATE TABLE worker_state (key TEXT PRIMARY KEY, value TEXT NOT NULL);
    """

    def save(self, asset_id: str, owner_id: str, status: str, *, language: str = "", transcript: str = "",
             segments: list | None = None,
             duration_sec: float | None = None, model_transcribe: str = "", model_llm: str = "",
             has_face: bool = False, people: list | None = None,
             quality: int = 0, interest: int = 0, is_best: bool = False):
        if status not in STATUSES:
            raise ValueError(f"unknown status {status!r}")
        now = self.clock()
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO video_insights (asset_id, owner_id, status, language, transcript, segments_json,
                    duration_sec, model_transcribe, model_llm, has_face, people_json,
                    quality, interest, is_best, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(asset_id) DO UPDATE SET
                    owner_id = excluded.owner_id, status = excluded.status, language = excluded.language,
                    transcript = excluded.transcript, segments_json = excluded.segments_json,
                    duration_sec = excluded.duration_sec, model_transcribe = excluded.model_transcribe,
                    model_llm = excluded.model_llm, has_face = excluded.has_face,
                    people_json = excluded.people_json, quality = excluded.quality,
                    interest = excluded.interest, is_best = excluded.is_best,
                    updated_at = excluded.updated_at
                """,
                (asset_id, owner_id or "", status, language or "", transcript or "",
                 json.dumps(segments or [], ensure_ascii=False),
                 duration_sec, model_transcribe or "", model_llm or "", 1 if has_face else 0,
                 json.dumps(people or [], ensure_ascii=False),
                 int(quality), int(interest), 1 if is_best else 0, now, now),
            )
            conn.execute("DELETE FROM video_failures WHERE asset_id = ?", (asset_id,))

    def person_faces(self, owner_id: str) -> list[dict]:
        """Cached reference embeddings of one library owner's people (T-131)."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT person_id, name, embedding, fetched_at FROM person_faces WHERE owner_id = ?",
                (owner_id,),
            ).fetchall()
        return [{"person_id": r["person_id"], "name": r["name"],
                 "embedding": decode_embedding(r["embedding"]), "fetched_at": r["fetched_at"]} for r in rows]

    def replace_person_faces(self, owner_id: str, refs: list[dict]):
        with closing(self.connect()) as conn, conn:
            conn.execute("DELETE FROM person_faces WHERE owner_id = ?", (owner_id,))
            conn.executemany(
                "INSERT INTO person_faces (owner_id, person_id, name, embedding, fetched_at) VALUES (?, ?, ?, ?, ?)",
                [(owner_id, r["person_id"], r["name"], encode_embedding(r["embedding"]), r["fetched_at"])
                 for r in refs],
            )

    def mark_written(self, asset_id: str):
        with closing(self.connect()) as conn, conn:
            conn.execute("UPDATE video_insights SET immich_description_written = 1 WHERE asset_id = ?", (asset_id,))

    def existing_ids(self, asset_ids: list[str]) -> set[str]:
        """Ids the worker should not pick: analyzed, or failed MAX_ATTEMPTS times."""
        found: set[str] = set()
        if not asset_ids:
            return found
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"""
                    SELECT asset_id FROM video_insights WHERE asset_id IN ({_marks(chunk)})
                    UNION
                    SELECT asset_id FROM video_failures WHERE asset_id IN ({_marks(chunk)}) AND attempts >= ?
                    """,
                    [*chunk, *chunk, MAX_ATTEMPTS],
                ).fetchall()
                found.update(r["asset_id"] for r in rows)
        return found

    def record_failure(self, asset_id: str, owner_id: str, error: str, *, corrupted: bool = False) -> int:
        """Counts a failed analysis of one video; returns its attempts so far."""
        with closing(self.connect()) as conn, conn:
            conn.execute(
                """
                INSERT INTO video_failures (asset_id, owner_id, attempts, last_error, corrupted, updated_at)
                VALUES (?, ?, 1, ?, ?, ?)
                ON CONFLICT(asset_id) DO UPDATE SET
                    owner_id = CASE WHEN excluded.owner_id != '' THEN excluded.owner_id ELSE video_failures.owner_id END,
                    attempts = attempts + 1,
                    last_error = excluded.last_error,
                    corrupted = CASE WHEN excluded.corrupted = 1 THEN 1 ELSE video_failures.corrupted END,
                    updated_at = excluded.updated_at
                """,
                (asset_id, owner_id or "", error[:500], 1 if corrupted else 0, self.clock()),
            )
            row = conn.execute("SELECT attempts FROM video_failures WHERE asset_id = ?", (asset_id,)).fetchone()
        return row["attempts"]

    def list_corrupted(self, owner_id: str | None = None, limit: int = 100) -> list[dict]:
        """Unreadable videos that hit MAX_ATTEMPTS and haven't been kept in Clean up (T-142)."""
        limit = max(1, min(500, int(limit)))
        where = "corrupted = 1 AND dismissed = 0 AND attempts >= ?"
        params: list = [MAX_ATTEMPTS]
        if owner_id is not None:
            where += " AND owner_id = ?"
            params.append(owner_id)
        params.append(limit)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                f"SELECT asset_id, last_error, updated_at FROM video_failures WHERE {where} "
                "ORDER BY updated_at DESC LIMIT ?",
                params,
            ).fetchall()
        return [
            {
                "asset_id": r["asset_id"],
                "scene": "Corrupted video",
                "category": "corrupted",
                "is_nature": False,
                "quality": 0,
                "issues": ["corrupted"],
                "cleanup_reason": "Corrupted or unreadable video",
                "analyzed_at": r["updated_at"],
                "is_sensitive": False,
                "is_video": True,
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
            return conn.execute(f"SELECT COUNT(*) FROM video_failures WHERE {where}", params).fetchone()[0]

    def failure_owner_of(self, asset_id: str) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT owner_id FROM video_failures WHERE asset_id = ?", (asset_id,)).fetchone()
        return row["owner_id"] if row is not None else None

    def failure_owners_of(self, asset_ids: list[str]) -> dict[str, str]:
        if not asset_ids:
            return {}
        owners: dict[str, str] = {}
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"SELECT asset_id, owner_id FROM video_failures WHERE asset_id IN ({_marks(chunk)})", chunk
                ).fetchall()
                owners.update((r["asset_id"], r["owner_id"]) for r in rows)
        return owners

    def dismiss_failure(self, asset_id: str) -> bool:
        """Marks a corrupted video as kept so it leaves Clean up (T-142)."""
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("UPDATE video_failures SET dismissed = 1 WHERE asset_id = ?", (asset_id,))
            return cur.rowcount > 0

    def delete_failure(self, asset_id: str) -> bool:
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("DELETE FROM video_failures WHERE asset_id = ?", (asset_id,))
            return cur.rowcount > 0

    @staticmethod
    def _row_json(row) -> dict:
        try:
            segments = json.loads(row["segments_json"] or "[]")
        except ValueError:
            segments = []
        return {
            "asset_id": row["asset_id"],
            "status": row["status"],
            "language": row["language"],
            "transcript": row["transcript"],
            "segments": segments,
            "duration_sec": row["duration_sec"],
            "quality": row["quality"],
            "interest": row["interest"],
            "is_best": bool(row["is_best"]),
            "updated_at": row["updated_at"],
        }

    def get(self, asset_id: str, owners: set[str]) -> dict | None:
        """One analyzed video, if its owner is one of `owners` (the caller and their partners)."""
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT * FROM video_insights WHERE asset_id = ?", (asset_id,)).fetchone()
        if row is None or row["owner_id"] not in owners:
            return None
        return self._row_json(row)

    def batch(self, asset_ids: list[str], owners: set[str]) -> dict[str, dict]:
        out: dict[str, dict] = {}
        with closing(self.connect()) as conn:
            for chunk in _chunks(asset_ids):
                rows = conn.execute(
                    f"SELECT * FROM video_insights WHERE asset_id IN ({_marks(chunk)})", chunk
                ).fetchall()
                for row in rows:
                    if row["owner_id"] in owners:
                        out[row["asset_id"]] = self._row_json(row)
        return out

    def owner_of(self, asset_id: str) -> str | None:
        with closing(self.connect()) as conn:
            row = conn.execute(
                "SELECT owner_id FROM video_insights WHERE asset_id = ? "
                "UNION ALL SELECT owner_id FROM video_failures WHERE asset_id = ?",
                (asset_id, asset_id),
            ).fetchone()
        return row["owner_id"] if row else None

    def forget(self, asset_id: str):
        """Drops a video's result and failures, so the worker analyzes it again."""
        with closing(self.connect()) as conn, conn:
            conn.execute("DELETE FROM video_insights WHERE asset_id = ?", (asset_id,))
            conn.execute("DELETE FROM video_failures WHERE asset_id = ?", (asset_id,))

    def stats(self, owner_id: str | None = None) -> dict:
        where = " WHERE owner_id = ?" if owner_id is not None else ""
        params = (owner_id,) if owner_id is not None else ()
        with closing(self.connect()) as conn:
            analyzed = conn.execute(f"SELECT COUNT(*) FROM video_insights{where}", params).fetchone()[0]
            failed_where = (where + " AND" if where else " WHERE") + " attempts >= ?"
            failed = conn.execute(
                f"SELECT COUNT(*) FROM video_failures{failed_where}", (*params, MAX_ATTEMPTS)
            ).fetchone()[0]
        return {"analyzed_count": analyzed, "failed_count": failed}

    def dashboard_stats(self) -> dict:
        with closing(self.connect()) as conn:
            row = conn.execute(
                """
                SELECT COUNT(*) AS analyzed,
                       SUM(CASE WHEN status = 'done' AND transcript != '' THEN 1 ELSE 0 END) AS with_speech,
                       SUM(CASE WHEN status = 'no_audio' THEN 1 ELSE 0 END) AS no_audio,
                       SUM(CASE WHEN status = 'too_long' THEN 1 ELSE 0 END) AS too_long,
                       SUM(CASE WHEN model_llm != '' THEN 1 ELSE 0 END) AS described,
                       SUM(immich_description_written) AS written,
                       SUM(has_face) AS with_face,
                       SUM(CASE WHEN people_json != '[]' THEN 1 ELSE 0 END) AS with_people,
                       SUM(is_best) AS best,
                       MAX(updated_at) AS last_analyzed_at
                FROM video_insights
                """
            ).fetchone()
            failed = conn.execute(
                "SELECT SUM(CASE WHEN attempts >= ? THEN 1 ELSE 0 END) AS skipped, "
                "SUM(CASE WHEN attempts < ? THEN 1 ELSE 0 END) AS retrying FROM video_failures",
                (MAX_ATTEMPTS, MAX_ATTEMPTS),
            ).fetchone()
            refs = conn.execute(
                "SELECT COUNT(*) AS n, MAX(fetched_at) AS at FROM person_faces"
            ).fetchone()
        return {
            "analyzed": row["analyzed"] or 0,
            "with_speech": row["with_speech"] or 0,
            "no_audio": row["no_audio"] or 0,
            "too_long": row["too_long"] or 0,
            "described": row["described"] or 0,
            "written_to_immich": row["written"] or 0,
            "with_face": row["with_face"] or 0,
            "with_people": row["with_people"] or 0,
            "best": row["best"] or 0,
            "face_references": refs["n"] or 0,
            "face_references_at": refs["at"],
            "last_analyzed_at": row["last_analyzed_at"],
            "failed_skipped": failed["skipped"] or 0,
            "failed_retrying": failed["retrying"] or 0,
        }

    @staticmethod
    def _scan_key(library: str) -> str:
        return f"scan_page:{library}"

    def scan_page(self, library: str = SERVER_LIBRARY) -> int:
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT value FROM worker_state WHERE key = ?", (self._scan_key(library),)).fetchone()
        try:
            return max(1, int(row["value"])) if row else 1
        except ValueError:
            return 1

    def set_scan_page(self, page: int, library: str = SERVER_LIBRARY):
        with closing(self.connect()) as conn, conn:
            conn.execute(
                "INSERT INTO worker_state (key, value) VALUES (?, ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                (self._scan_key(library), str(page)),
            )


_SILENCE_RE = re.compile(r"silence_(start|end): (-?[0-9.]+)")


def parse_silences(log_text: str) -> list[tuple[float, float]]:
    """(start, end) pairs from silencedetect's log; a pause still open at the end runs to infinity."""
    out, start = [], None
    for kind, value in _SILENCE_RE.findall(log_text):
        if kind == "start":
            start = max(0.0, float(value))
        elif start is not None:
            out.append((start, float(value)))
            start = None
    if start is not None:
        out.append((start, float("inf")))
    return out


def _library_label(lib) -> str:
    return f"{getattr(lib, 'name', '') or lib.key} library"


def _member(lib) -> str:
    """The member's user id for a member library (their own key, T-141); "" for the server's key."""
    return getattr(lib, "user_id", None) or ""


class MediaError(Exception):
    """ffmpeg/ffprobe could not read this video: the video's fault, not the server's."""


class MediaTools:
    """Thin wrapper over the `ffmpeg` and `ffprobe` command-line tools (installed in the image)."""

    def __init__(self, run=subprocess.run, timeout: float = 300.0):
        self.run = run
        self.timeout = timeout

    @staticmethod
    def available() -> bool:
        return bool(shutil.which("ffmpeg") and shutil.which("ffprobe"))

    def _call(self, cmd: list[str]) -> bytes:
        try:
            result = self.run(cmd, capture_output=True, timeout=self.timeout, check=False)
        except subprocess.TimeoutExpired as e:
            raise MediaError(f"{cmd[0]} timed out") from e
        if result.returncode != 0:
            err = (result.stderr or b"").decode("utf-8", "replace").strip().splitlines()
            raise MediaError(f"{cmd[0]} failed: {err[-1] if err else result.returncode}")
        return result.stdout or b""

    def probe(self, path: str) -> dict:
        """{"duration": seconds | None, "has_audio": bool, "has_video": bool}."""
        out = self._call(["ffprobe", "-v", "error", "-show_entries", "format=duration:stream=codec_type",
                          "-of", "json", path])
        try:
            info = json.loads(out or b"{}")
        except ValueError as e:
            raise MediaError(f"ffprobe returned invalid JSON: {e}") from e
        kinds = {s.get("codec_type") for s in info.get("streams") or []}
        return {
            "duration": parse_duration((info.get("format") or {}).get("duration")),
            "has_audio": "audio" in kinds,
            "has_video": "video" in kinds,
        }

    def extract_audio(self, src: str, dst: str):
        """16 kHz mono 16-bit WAV, what speech models expect."""
        self._call(["ffmpeg", "-nostdin", "-y", "-v", "error", "-i", src, "-vn", "-ac", "1", "-ar", "16000",
                    "-c:a", "pcm_s16le", dst])

    def silences(self, wav: str) -> list[tuple[float, float]]:
        """Pauses in the audio as (start, end) seconds, from ffmpeg's silencedetect."""
        try:
            result = self.run(["ffmpeg", "-nostdin", "-v", "info", "-i", wav, "-af",
                               f"silencedetect=noise={SILENCE_NOISE_DB}dB:d={SILENCE_MIN_SECONDS}",
                               "-f", "null", "-"], capture_output=True, timeout=self.timeout, check=False)
        except subprocess.TimeoutExpired as e:
            raise MediaError("ffmpeg timed out") from e
        if result.returncode != 0:
            raise MediaError("ffmpeg silencedetect failed")
        return parse_silences((result.stderr or b"").decode("utf-8", "replace"))

    def keyframes(self, src: str, duration: float | None) -> list[bytes]:
        """JPEG frames (longest side ≤ 512 px) spread over the video, `keyframe_positions`."""
        frames = []
        scale = (f"scale='min({KEYFRAME_MAX_SIDE},iw)':'min({KEYFRAME_MAX_SIDE},ih)'"
                 ":force_original_aspect_ratio=decrease")
        for at in keyframe_positions(duration):
            try:
                jpeg = self._call(["ffmpeg", "-nostdin", "-v", "error", "-ss", f"{at:.2f}", "-i", src,
                                   "-frames:v", "1", "-vf", scale, "-f", "image2", "-c:v", "mjpeg",
                                   "-q:v", "4", "pipe:1"])
            except MediaError as e:
                log.debug("Keyframe at %.1fs failed: %s", at, e)
                continue
            if jpeg:
                frames.append(jpeg)
        return frames


class TranscribeTimeout(Exception):
    """The speech model took too long on one piece of a video: counted against that video."""


class TranscriberUnavailable(Exception):
    """The speech model is missing or can't take audio: the server's setup, not the video's fault."""


class Transcriber:
    """Ollama's OpenAI-compatible `POST /v1/audio/transcriptions` with an audio-capable model."""

    def __init__(self, base_url: str, model: str, language: str = "", timeout: float = 120.0):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.language = language
        self.timeout = timeout
        self.session = requests.Session()

    def transcribe(self, wav_path: str) -> str:
        data = {"model": self.model, "response_format": "json", "temperature": "0"}
        if self.language:
            data["language"] = self.language
        with open(wav_path, "rb") as f:
            try:
                r = self.session.post(f"{self.base_url}/v1/audio/transcriptions",
                                      files={"file": ("audio.wav", f, "audio/wav")}, data=data,
                                      timeout=(10, self.timeout))
            except requests.ReadTimeout as e:
                raise TranscribeTimeout(f"no transcript within {self.timeout:.0f} s") from e
        if r.status_code in (400, 404):
            message = _error_message(r)
            if r.status_code == 404 or "not support audio" in message or "not found" in message:
                raise TranscriberUnavailable(f"{self.model}: {message}")
        r.raise_for_status()
        return " ".join(str(r.json().get("text") or "").split())


def _error_message(r) -> str:
    try:
        err = r.json().get("error")
        return str(err.get("message") if isinstance(err, dict) else err or r.text)
    except ValueError:
        return r.text


class VideoDescriber:
    """Ollama `/api/chat` with keyframes + transcript, answering a title and a short description."""

    def __init__(self, base_url: str, model: str, timeout: float = 300.0):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = timeout
        self.session = requests.Session()

    def describe(self, frames: list[bytes], transcript: str, language: str) -> dict:
        name = LANGUAGE_NAMES.get(language, language) if language else ""
        prompt = DESCRIPTION_PROMPT.format(
            language=name or "the language of the transcript (English if there is none)",
            transcript=_shorten(transcript, PROMPT_TRANSCRIPT_CHARS) if transcript.strip() else "(no speech)",
        )
        message = {"role": "user", "content": prompt}
        if frames:
            message["images"] = [base64.b64encode(f).decode("ascii") for f in frames]
        r = self.session.post(
            f"{self.base_url}/api/chat",
            json={"model": self.model, "stream": False, "think": False, "format": DESCRIPTION_SCHEMA,
                  "messages": [message]},
            timeout=self.timeout,
        )
        r.raise_for_status()
        answer = json.loads(r.json()["message"]["content"])
        return {
            "summary": _shorten(str(answer.get("summary") or ""), 120),
            "description": _shorten(str(answer.get("description") or ""), 800),
            "has_face": answer.get("has_face") is True,
            "quality": _clamp_score(answer.get("quality")),
            "interest": _clamp_score(answer.get("interest")),
            "is_best": answer.get("is_best") is True,
        }


def owner_library(lib, owner_id: str, libs) -> object:
    """The library whose key may change this video. The server key also sees partners' videos,
    but Immich lets only the owner's key update them (description, tags): such a video is
    written, tagged and face-matched with its owner's own member key when they gave one."""
    if owner_id and getattr(lib, "user_id", None) != owner_id:
        for other in libs or ():
            if getattr(other, "user_id", None) == owner_id:
                return other
    return lib


class VideoAiWorker:
    """Periodically transcribes (and describes) unanalyzed Immich videos into VideoAiStore.

    `libraries()` returns the same libraries as the photo AI (the server key, then each member's
    own key, ADR 0020): objects with `key`, `immich`, `user_id` (None for the server) and `name`.
    """

    def __init__(self, config: VideoAiConfig, store: VideoAiStore, libraries, transcriber: Transcriber,
                 describer: VideoDescriber | None = None, media: MediaTools | None = None,
                 now=datetime.now, resolve=socket.getaddrinfo, media_available=MediaTools.available,
                 ollama_lock=None, face_index=None):
        self.config = config
        self.store = store
        self.libraries = libraries
        self.transcriber = transcriber
        self.describer = describer
        self.media = media or MediaTools()
        self.now = now
        self.resolve = resolve
        self.media_available = media_available
        # One Ollama, one analysis at a time: shared with the photo AI worker (T-130).
        self._ollama_lock = ollama_lock if ollama_lock is not None else threading.Lock()
        # Immich ML face matching (T-131); None = off.
        self.face_index = face_index
        self._lock = threading.Lock()
        self._running = False
        self._last_error: str | None = None
        self._problem: str | None = None
        # 403s from Immich (person.read, asset.update): one warning each and a dashboard line (T-140).
        self.permissions = MissingPermissions(log)
        self._stop = threading.Event()
        self._turn = 0

    @property
    def running(self) -> bool:
        with self._lock:
            return self._running

    @property
    def last_error(self) -> str | None:
        with self._lock:
            return self._last_error

    def _set(self, **values):
        with self._lock:
            for name, value in values.items():
                setattr(self, "_" + name, value)

    @property
    def problem(self) -> str | None:
        """Why a configured worker can't run (non-local URL, no ffmpeg); None when it can."""
        with self._lock:
            return self._problem

    def check(self) -> str | None:
        problem = None
        if self.config.enabled:
            urls = [("VIDEO_AI_TRANSCRIBE_URL", self.config.transcribe_url)]
            if self.describer is not None:
                urls.append(("OLLAMA_URL", self.config.ollama_url))
            if self.config.ml_url:
                urls.append(("IMMICH_ML_URL", self.config.ml_url))
            for name, url in urls:
                problem = problem or local_url_problem(name, url, self.resolve)
            if problem is None and not self.media_available():
                problem = "ffmpeg/ffprobe not found: install ffmpeg on the server"
        self._set(problem=problem)
        return problem

    @property
    def enabled(self) -> bool:
        return self.config.enabled and self.problem is None

    def run_batch(self) -> int:
        """Analyze up to config.batch_size new videos of one library. Returns how many were saved.

        A failure tied to one video (download 4xx, ffmpeg, transcription error or timeout) is
        recorded and the batch moves on; after MAX_ATTEMPTS the video is skipped. Ollama or Immich
        being unreachable, or the speech model missing, stops the batch without blaming the video.
        """
        if not self.config.enabled or self.check() is not None:
            return 0
        if not in_active_hours(self.config.active_hours, self.now()):
            return 0
        with self._ollama_lock:
            libs = self.libraries()
            if not libs:
                return 0
            lib = libs[self._turn % len(libs)]
            self._turn += 1
            self._set(running=True)
            saved = 0
            errors: list[str] = []
            try:
                for item in self._pick_unanalyzed(self.config.batch_size, lib):
                    if self._stop.is_set():
                        break
                    try:
                        self.process(lib, item, libs)
                    except (requests.ConnectionError, requests.Timeout, TranscriberUnavailable):
                        raise  # a service is down, overloaded or set up wrong: not this video's fault
                    except MediaError as e:
                        attempts = self.store.record_failure(
                            item["id"], item.get("ownerId") or lib.user_id or "", str(e), corrupted=True
                        )
                        tagger = getattr(owner_library(lib, item.get("ownerId") or "", libs), "tagger", None)
                        if attempts >= MAX_ATTEMPTS and tagger is not None:
                            try:
                                tagger.apply(item["id"], ["ai/cleanup/low-quality"])
                            except Exception as tag_err:
                                log.info("Video AI: could not tag corrupted video %s: %s", item["id"], tag_err)
                        log.warning("Video AI analysis of %s failed (attempt %s/%s): %s",
                                    item["id"], attempts, MAX_ATTEMPTS, e)
                        errors.append(f"{item['id']}: {e}")
                        continue
                    except Exception as e:
                        attempts = self.store.record_failure(
                            item["id"], item.get("ownerId") or lib.user_id or "", str(e)
                        )
                        log.warning("Video AI analysis of %s failed (attempt %s/%s): %s",
                                    item["id"], attempts, MAX_ATTEMPTS, e)
                        errors.append(f"{item['id']}: {e}")
                        continue
                    saved += 1
                self._set(last_error=errors[-1] if errors else None)
            except Exception as e:
                log.warning("Video AI batch failed (%s library): %s", lib.name or lib.key, e)
                self._set(last_error=str(e))
            finally:
                self._set(running=False)
        return saved

    def process(self, lib, item: dict, libs=None):
        """Download, transcribe and save one video's captions; the AI description goes to Immich only."""
        asset_id = item["id"]
        owner_id = item.get("ownerId") or lib.user_id or ""
        writer = owner_library(lib, owner_id, libs)
        max_duration = self.config.max_duration_seconds
        duration = parse_duration(item.get("duration"))
        if duration and duration > max_duration:
            self.store.save(asset_id, owner_id, "too_long", duration_sec=duration)
            return
        segments: list[dict] = []
        summary = description = model_llm = ""
        has_face = False
        quality = interest = 0
        is_best = False
        frames: list[bytes] = []
        with tempfile.TemporaryDirectory(prefix="picfort-video-") as tmp:
            video = os.path.join(tmp, "video")
            lib.immich.download_video(asset_id, video)
            try:
                info = self.media.probe(video)
            except MediaError as e:  # e.g. a failed Immich transcode: the original may still be fine
                log.info("Video AI: playback file of %s unreadable (%s), trying the original", asset_id, e)
                lib.immich.download_video(asset_id, video, original=True)
                info = self.media.probe(video)
            duration = info["duration"] or duration
            if duration and duration > max_duration:
                self.store.save(asset_id, owner_id, "too_long", duration_sec=duration)
                return
            status = "no_audio"
            if info["has_audio"]:
                wav = os.path.join(tmp, "audio.wav")
                self.media.extract_audio(video, wav)
                segments = self.transcribe(wav, duration, tmp)
                status = "done"
            text = " ".join(seg["text"] for seg in segments)
            language = self.config.language
            if self.describer is not None:
                frames = self.media.keyframes(video, duration) if info["has_video"] else []
                if frames or text:
                    try:
                        answer = self.describer.describe(frames, text, language)
                    except (requests.ConnectionError, requests.Timeout):
                        raise
                    except Exception as e:  # keep the transcript; the description is a bonus
                        log.warning("Video description of %s failed: %s", asset_id, e)
                    else:
                        summary, description = answer["summary"], answer["description"]
                        has_face = bool(answer.get("has_face"))
                        quality = _clamp_score(answer.get("quality"))
                        interest = _clamp_score(answer.get("interest"))
                        is_best = is_best_video(quality, interest, answer.get("is_best") is True, duration)
                        model_llm = self.describer.model
        people = self._match_faces(writer, asset_id, frames, has_face)
        if model_llm:
            self._tag_best(writer, asset_id, is_best)
        self.store.save(
            asset_id, owner_id, status, language=language, transcript=text,
            segments=segments,
            duration_sec=duration, model_transcribe=self.transcriber.model if info["has_audio"] else "",
            model_llm=model_llm, has_face=has_face, people=people,
            quality=quality, interest=interest, is_best=is_best,
        )
        if self.config.write_immich_description:
            self._write_description(writer, asset_id, immich_description(summary, description, text))

    def _tag_best(self, lib, asset_id: str, is_best: bool):
        """Applies or removes `ai/best/video` in Immich (T-125). Errors never fail the video's insight."""
        tagger = getattr(lib, "tagger", None)
        if tagger is None:
            return
        try:
            if is_best:
                tagger.apply(asset_id, [BEST_VIDEO_TAG])
            else:
                tagger.remove_named(asset_id, [BEST_VIDEO_TAG])
        except requests.RequestException as e:
            log.warning("Best video tag update for %s failed: %s", asset_id, e)

    def _match_faces(self, lib, asset_id: str, frames: list[bytes], has_face: bool) -> list[str]:
        """The LLM gate (T-131): only videos it saw a face on reach Immich ML; tags ai/face and
        ai/person/<name>. A false gate (or retry) takes the old face tags off. ML/Immich errors
        never blame the video — the transcript and description stay. Returns matched names (T-134)."""
        if self.face_index is None:
            return []
        try:
            current = [t.get("value") or "" for t in lib.immich.asset_info(asset_id).get("tags") or []]
            person_tags = [v for v in current if v.startswith("ai/person/")]
            if not has_face or not frames:
                lib.tagger.remove_named(asset_id, ["ai/face", *person_tags])
                return []
            try:
                refs = self.face_index.for_library(lib)
            except MissingPermission as e:
                self.permissions.report(e.permission, _library_label(lib), "face matching in videos is off",
                                        owner=_member(lib))
                return []
            self.permissions.resolved("person.read", _library_label(lib), owner=_member(lib))
            tags = match_video_people(self.face_index.matcher, frames, refs)
            stale = [v for v in person_tags if v not in tags]
            if stale:
                lib.tagger.remove_named(asset_id, stale)
            lib.tagger.apply(asset_id, ["ai/face", *tags])
            return [t.removeprefix("ai/person/") for t in tags]
        except Exception as e:  # keep the transcript and description; faces are a bonus
            log.warning("Face matching of %s failed: %s", asset_id, e)
            return []

    def transcribe(self, wav: str, duration: float | None, tmp: str) -> list[dict]:
        """Captions [{"start", "end", "text"}]: the audio cut at pauses, each piece transcribed alone."""
        with closing(wave.open(wav, "rb")) as w:
            total = w.getnframes() / float(w.getframerate() or 16000)
        silences = self.media.silences(wav)
        segments = []
        for i, (start, end) in enumerate(plan_pieces(total or duration or 0.0, silences)):
            if self._stop.is_set():
                raise InterruptedError("server stopping")
            if silent_share(start, end, silences) >= SILENT_PIECE_SHARE:
                continue
            piece = os.path.join(tmp, f"piece-{i}.wav")
            slice_wav(wav, piece, start, end)
            text = self.transcriber.transcribe(piece)
            os.remove(piece)
            if text:
                segments.append({"start": start, "end": end, "text": text})
        return segments

    def _write_description(self, lib, asset_id: str, text: str) -> bool:
        """Fills the Immich description only when it is empty: a family member's own text always wins."""
        if not text:
            return False
        try:
            current = (lib.immich.asset_info(asset_id).get("exifInfo") or {}).get("description") or ""
            if current.strip():
                return False
            lib.immich.set_description(asset_id, text)
        except requests.HTTPError as e:
            if forbidden(e):
                self.permissions.report("asset.update", _library_label(lib),
                                        "video descriptions are not saved (Immich is their only home)",
                                        owner=_member(lib))
            else:  # 400/404: not this key's asset (a partner's video) or gone
                log.info("Video AI: could not write the description of %s (%s)", asset_id, e)
            return False
        except requests.RequestException as e:
            log.info("Video AI: could not write the description of %s (%s)", asset_id, e)
            return False
        self.permissions.resolved("asset.update", _library_label(lib), owner=_member(lib))
        self.store.mark_written(asset_id)
        return True

    def _pick_unanalyzed(self, limit: int, lib) -> list[dict]:
        """Playable-length videos first (T-137): the newest pages are mostly over the duration
        limit, so a newest-first pick would mark them too_long batch after batch and never reach
        the short older ones. Scans the newest page plus a deep window, prefers unanalyzed videos
        within the limit, then fills leftover slots newest-first (long ones get their too_long
        mark). The deep window resumes from the stored page and stays on a page that filled the
        batch, so its remaining short videos come next (T-138)."""
        chosen: list[dict] = []
        chosen_ids: set[str] = set()
        pool: list[dict] = []
        max_duration = self.config.max_duration_seconds

        def fresh(page: int) -> tuple[list[dict], bool]:
            items, has_next = lib.immich.recent_videos(page=page, size=100)
            items = [a for a in items if "id" in a]
            # a page of someone else's videos is not the end of the library (T-138)
            has_next = has_next and bool(items)
            if lib.user_id:
                items = [a for a in items if a.get("ownerId") == lib.user_id]
            seen = self.store.existing_ids([a["id"] for a in items])
            new = [a for a in items if a["id"] not in seen and a["id"] not in chosen_ids]
            pool.extend(new)
            return new, has_next

        def add(items: list[dict]):
            for a in items:
                if len(chosen) >= limit:
                    break
                if a["id"] not in chosen_ids:
                    chosen.append(a)
                    chosen_ids.add(a["id"])

        def playable(items: list[dict]) -> list[dict]:
            return [a for a in items if (parse_duration(a.get("duration")) or 0) <= max_duration]

        newest, has_next = fresh(1)
        add(playable(newest))
        page = max(2, self.store.scan_page(lib.key))
        scanned = 1
        while has_next and len(chosen) < limit and scanned < MAX_SCAN_PAGES:
            items, has_next = fresh(page)
            add(playable(items))
            scanned += 1
            if len(chosen) >= limit:
                break
            page += 1
        add(pool)  # leftover slots, newest first
        self.store.set_scan_page(page if has_next else 2, lib.key)
        return chosen

    def stop(self):
        self._stop.set()

    def start(self):
        if not self.config.enabled:
            return
        problem = self.check()
        if problem:
            log.error("Video AI disabled: %s", problem)
            return
        log.info("Video AI worker enabled: speech=%s at %s, descriptions=%s, %s every %s min, first batch in %s min",
                 self.config.transcribe_model, self.config.transcribe_url,
                 self.config.ollama_model or "off", self.config.batch_size, self.config.interval_minutes,
                 self.config.start_delay_minutes)
        if self.face_index is not None:
            try:
                self.face_index.matcher.ping()
            except requests.RequestException as e:
                log.warning("IMMICH_ML_URL (%s) unreachable (%s): face matching needs the Picfort container "
                            "on Immich's Docker network (INSTALL.md, 'Face matching in videos'); "
                            "videos still transcribe and describe", self.config.ml_url, e)

        def loop():
            # Staggered against the photo AI (T-130): it starts at boot, this one waits its offset;
            # the shared Ollama lock still serializes any batches that drift into each other.
            if self._stop.wait(timeout=self.config.start_delay_minutes * 60):
                return
            while not self._stop.is_set():
                self.run_batch()
                self._stop.wait(timeout=self.config.interval_minutes * 60)

        threading.Thread(target=loop, daemon=True, name="video-ai").start()
