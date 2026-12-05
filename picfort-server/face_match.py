"""Matches video keyframe faces to the family's Immich people (T-131, ADR 0025).

The describing LLM first gates face presence (`has_face`); only those videos reach the family's
Immich machine-learning service (`POST /predict`, facial-recognition detection+recognition) —
the same insightface model Immich clusters people with. Face embeddings are compared by cosine
distance against reference embeddings computed from each person's Immich face thumbnail, cached
in `video_ai.db`. Everything stays on the home network; the URL is checked like Ollama's.
"""

import base64
import json
import logging
import math
import struct
from datetime import datetime, timedelta

import requests

from immich import MissingPermission, forbidden

log = logging.getLogger("face_match")

# Immich's own clustering distance for faces; a match must be at least this close.
DEFAULT_MAX_DISTANCE = 0.5
DEFAULT_MIN_SCORE = 0.7
REFERENCE_TTL = timedelta(hours=24)


def decode_embedding(encoded: str) -> list[float]:
    """Immich ML sends float32 little-endian, base64."""
    raw = base64.b64decode(encoded)
    return list(struct.unpack(f"<{len(raw) // 4}f", raw))


def encode_embedding(values: list[float]) -> str:
    return base64.b64encode(struct.pack(f"<{len(values)}f", *values)).decode("ascii")


def cosine_distance(a: list[float], b: list[float]) -> float:
    """1 - cosine similarity of L2-normalized vectors; 0 = identical, 2 = opposite."""
    if not a or not b or len(a) != len(b):
        return 2.0
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(x * x for x in b))
    if na == 0 or nb == 0:
        return 2.0
    dot = sum(x * y for x, y in zip(a, b)) / (na * nb)
    return 1.0 - max(-1.0, min(1.0, dot))


class FaceMatcher:
    """One Immich ML endpoint: faces (embedding + score) out of a JPEG."""

    def __init__(self, ml_url: str, model: str = "buffalo_l", max_distance: float = DEFAULT_MAX_DISTANCE,
                 min_score: float = DEFAULT_MIN_SCORE, session=None):
        self.base = ml_url.rstrip("/")
        self.url = self.base + "/predict"
        self.model = model
        self.max_distance = max_distance
        self.min_score = min_score
        self.session = session or requests.Session()

    def ping(self) -> None:
        """Raises when the ML service is unreachable; used for the startup hint (T-133)."""
        r = self.session.get(self.base + "/ping", timeout=5)
        r.raise_for_status()

    def faces(self, jpeg: bytes) -> list[dict]:
        """[{"embedding": [...], "score": float, "area": int}] for one image; [] without faces."""
        entries = {
            "facial-recognition": {
                "detection": {"modelName": self.model, "options": {"minScore": self.min_score}},
                "recognition": {"modelName": self.model},
            },
        }
        r = self.session.post(
            self.url,
            files={"image": ("frame.jpg", jpeg, "image/jpeg")},
            data={"entries": json.dumps(entries)},
            timeout=(10, 60),
        )
        r.raise_for_status()
        out = []
        for face in r.json().get("facial-recognition") or []:
            box = face.get("boundingBox") or {}
            area = max(0, box.get("x2", 0) - box.get("x1", 0)) * max(0, box.get("y2", 0) - box.get("y1", 0))
            out.append({
                "embedding": decode_embedding(face["embedding"]),
                "score": float(face.get("score") or 0.0),
                "area": area,
            })
        return out

    def match(self, embedding: list[float], references: list[dict]) -> dict | None:
        """The nearest reference person within [max_distance], or None."""
        best, best_distance = None, self.max_distance
        for ref in references:
            distance = cosine_distance(embedding, ref["embedding"])
            if distance <= best_distance:
                best, best_distance = ref, distance
        return best


class PersonFaceIndex:
    """Reference embeddings per library owner, cached in VideoAiStore for [REFERENCE_TTL]."""

    def __init__(self, matcher: FaceMatcher, store, now=datetime.now):
        self.matcher = matcher
        self.store = store
        self.now = now

    def for_library(self, lib) -> list[dict]:
        """[{"person_id", "name", "embedding"}] of the library owner's people; refreshes when stale."""
        owner = lib.user_id or lib.key
        rows = self.store.person_faces(owner)
        cutoff = (self.now() - REFERENCE_TTL).isoformat()
        if rows and all(row["fetched_at"] >= cutoff for row in rows):
            return rows
        try:
            people = lib.immich.people()
        except requests.HTTPError as e:
            if forbidden(e):
                raise MissingPermission("person.read") from e
            raise
        refs = []
        for person in people:
            try:
                faces = self.matcher.faces(lib.immich.person_thumbnail(person["id"]))
            except requests.HTTPError as e:
                log.info("Face reference of %s skipped (%s)", person["id"], e)
                continue
            if not faces:
                continue
            biggest = max(faces, key=lambda f: f["area"])
            refs.append({
                "person_id": person["id"],
                "name": person["name"],
                "embedding": biggest["embedding"],
                "fetched_at": self.now().isoformat(),
            })
        self.store.replace_person_faces(owner, refs)
        return refs


def person_tag(name: str) -> str:
    """`ai/person/<name>` with a path-safe, trimmed name."""
    clean = " ".join(name.replace("/", " ").split())
    return f"ai/person/{clean}" if clean else ""


def match_video_people(matcher: FaceMatcher, frames: list[bytes], references: list[dict]) -> list[str]:
    """Distinct person tag values seen on any keyframe; a person needs one close face."""
    found: dict[str, str] = {}
    for frame in frames:
        for face in matcher.faces(frame):
            if face["score"] < matcher.min_score:
                continue
            ref = matcher.match(face["embedding"], references)
            if ref and ref["name"]:
                tag = person_tag(ref["name"])
                if tag:
                    found[ref["person_id"]] = tag
    return list(found.values())