"""Matches video keyframe faces to the family's Immich people (T-131, ADR 0025).

The describing LLM first gates face presence (`has_face`); only those videos reach the family's
Immich machine-learning service (`POST /predict`, facial-recognition detection+recognition) —
the same insightface model Immich clusters people with. Face embeddings are compared by cosine
distance against reference embeddings from a few of the person's own photos (Immich's face thumbnails are cropped too
tightly for the detector), cached in `video_ai.db`. Everything stays on the home network; the URL is checked like Ollama's.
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
# Photos per person that go through ML to find their reference face.
REFERENCE_PHOTOS = 6
# How much Immich's face box and the detector's must overlap (IoU) to be the same face.
MIN_BOX_OVERLAP = 0.5


def parse_ml_embedding(value) -> list[float]:
    """Immich ML sends the vector as JSON text ("[0.01,-0.03,...]") inside its JSON answer."""
    vector = json.loads(value) if isinstance(value, str) else value
    if not isinstance(vector, list) or not vector:
        raise ValueError("Immich ML returned an unexpected face embedding format")
    return [float(x) for x in vector]


def decode_embedding(encoded: str) -> list[float]:
    """Our own storage format in `video_ai.db`: float32 little-endian, base64."""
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
        """[{"embedding", "score", "area", "box"}] for one image; [] without faces.

        "box" is (x1, y1, x2, y2) as fractions of the image, None when ML does not send its size.
        """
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
        body = r.json()
        width, height = body.get("imageWidth"), body.get("imageHeight")
        for face in body.get("facial-recognition") or []:
            box = face.get("boundingBox") or {}
            area = max(0, box.get("x2", 0) - box.get("x1", 0)) * max(0, box.get("y2", 0) - box.get("y1", 0))
            out.append({
                "embedding": parse_ml_embedding(face["embedding"]),
                "score": float(face.get("score") or 0.0),
                "area": area,
                "box": (box.get("x1", 0) / width, box.get("y1", 0) / height,
                        box.get("x2", 0) / width, box.get("y2", 0) / height) if width and height else None,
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


def box_overlap(a: tuple, b: tuple) -> float:
    """Intersection over union of two (x1, y1, x2, y2) boxes."""
    shared = max(0.0, min(a[2], b[2]) - max(a[0], b[0])) * max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - shared
    return shared / union if union > 0 else 0.0


def typical_face(embeddings: list[list[float]]) -> list[float] | None:
    """Of one person's faces, the one closest to all the others on average."""
    return min(embeddings, key=lambda e: sum(cosine_distance(e, o) for o in embeddings), default=None)


def recurring_face(photos: list[list[dict]], max_distance: float = DEFAULT_MAX_DISTANCE) -> list[float] | None:
    """The embedding of the face seen on most of one person's [photos] (faces per photo), or None.

    For keys without `face.read`: Immich says who is on a photo, but not which face is theirs. When
    another face recurs just as often (a couple always photographed together), nobody is picked: a
    missing reference only means no tag, a wrong one tags the wrong person.
    """
    photos = [faces for faces in photos if faces]
    if len(photos) == 1:
        return photos[0][0]["embedding"] if len(photos[0]) == 1 else None
    ranked = []
    for i, faces in enumerate(photos):
        for face in faces:
            nearest = [min(cosine_distance(face["embedding"], other["embedding"]) for other in others)
                       for j, others in enumerate(photos) if j != i]
            close = [d for d in nearest if d <= max_distance]
            if close:
                ranked.append((-len(close), sum(close) / len(close), face["embedding"]))
    if not ranked:
        return None
    ranked.sort(key=lambda r: r[:2])
    support, _, best = ranked[0]
    if any(r[0] == support and cosine_distance(best, r[2]) > max_distance for r in ranked[1:]):
        return None
    return best


class PersonFaceIndex:
    """Reference embeddings per library owner, cached in VideoAiStore for [REFERENCE_TTL]."""

    def __init__(self, matcher: FaceMatcher, store, now=datetime.now):
        self.matcher = matcher
        self.store = store
        self.now = now

    def _photos(self, immich, person_id: str, exact: bool) -> list[list[dict]]:
        """ML faces per photo of one person; [exact]: only the face in Immich's box for them."""
        photos = []
        for asset_id in immich.person_photos(person_id)[:REFERENCE_PHOTOS]:
            boxes = immich.face_boxes(asset_id, person_id) if exact else []
            if exact and not boxes:
                continue
            faces = self.matcher.faces(immich.preview_bytes(asset_id))
            if exact:
                overlap = [(max(box_overlap(f["box"], b) for b in boxes), f) for f in faces if f["box"]]
                best = max(overlap, key=lambda o: o[0], default=(0.0, None))
                faces = [best[1]] if best[0] >= MIN_BOX_OVERLAP else []
            photos.append(faces)
        return photos

    def for_library(self, lib) -> list[dict]:
        """[{"person_id", "name", "embedding"}] of the library owner's named people; refreshes when stale."""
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
        exact = True  # until the key turns out to have no `face.read`
        named = [p for p in people if person_tag(p["name"])]  # an unnamed match could not be tagged anyway
        for person in named:
            try:
                try:
                    photos = self._photos(lib.immich, person["id"], exact)
                except requests.HTTPError as e:
                    if not exact or not forbidden(e):
                        raise
                    log.info("The Immich key has no face.read: face references come from recurring faces")
                    exact = False
                    photos = self._photos(lib.immich, person["id"], exact)
            except requests.HTTPError as e:
                log.info("Face reference of %s skipped (%s)", person["id"], e)
                continue
            if exact:
                embedding = typical_face([face["embedding"] for faces in photos for face in faces])
            else:
                embedding = recurring_face(photos, self.matcher.max_distance)
            if embedding is None:
                continue
            refs.append({
                "person_id": person["id"],
                "name": person["name"],
                "embedding": embedding,
                "fetched_at": self.now().isoformat(),
            })
        log.info("Face references: %d of %d named people", len(refs), len(named))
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