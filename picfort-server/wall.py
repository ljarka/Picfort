"""Family Wall: posts (text and/or a photo) stored in SQLite (`wall.db`), photos as files (ADR 0002).

Schema changes use `SqliteStore` migrations (ADR 0016) so wall posts survive updates.

Reactions (T-084): anyone reacts to any post with one of `REACTIONS`, once per emoji. The first
reaction by someone other than the author is remembered on the post (`first_reaction_*`, never
reset) so the author's phone can notify about it once (`first_reactions`).

Comments (T-146): flat, anyone comments on any post; the comment's author or the post's author
deletes it. `new_comments` feeds the author's phone notifications (comments by others).

Links (T-147): the first URL of a new post's text is previewed once by `unfurl` (`wall_links`),
its image stored next to the photos as `link_image`. GIFs are stored unchanged (memes).

Places (T-154, ADR 0027): a post can say where it was written (`lat`, `lon`, `place`); those posts are
also the notes on the family map. Coordinates never go to the log or into error messages.
"""

import os
import uuid
from contextlib import closing

from photos import MAX_PHOTO_BYTES, PHOTO_FORMATS, PHOTO_NAME_RE, inspect_photo
from store import SqliteStore, StoreError, utc_now

DEFAULT_LIMIT = 20
MAX_LIMIT = 100
PHOTO_URL_PREFIX = "/wall/photo/"
# Slack-like quick reactions; the app shows them in this order.
REACTIONS = ("\u2764\ufe0f", "\U0001f44d", "\U0001f602", "\U0001f62e", "\U0001f622", "\U0001f389")
FIRST_REACTIONS_LIMIT = 50
MAX_COMMENT_LENGTH = 1000
COMMENTS_PREVIEW = 1
NEW_COMMENTS_LIMIT = 50
MAX_PLACE_LENGTH = 100

REACTIONS_TABLE = """
CREATE TABLE reactions (
  post_id   INTEGER NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
  user_id   TEXT    NOT NULL,
  user_name TEXT    NOT NULL,
  emoji     TEXT    NOT NULL,
  created   TEXT    NOT NULL,
  PRIMARY KEY (post_id, user_id, emoji)
)
"""

COMMENTS_TABLE = """
CREATE TABLE comments (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  post_id   INTEGER NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
  author_id TEXT    NOT NULL,
  author    TEXT    NOT NULL,
  text      TEXT    NOT NULL,
  created   TEXT    NOT NULL
)
"""
COMMENTS_INDEX = "CREATE INDEX comments_post ON comments(post_id, created)"

WallError = StoreError


class WallStore(SqliteStore):
    SCHEMA_VERSION = 5
    NAME = "wall"
    SCHEMA = """
    CREATE TABLE posts (
      id           INTEGER PRIMARY KEY AUTOINCREMENT,
      author_id    TEXT    NOT NULL,
      author       TEXT    NOT NULL,
      text         TEXT,
      photo        TEXT,
      photo_width  INTEGER,
      photo_height INTEGER,
      pinned       INTEGER NOT NULL DEFAULT 0,
      created      TEXT    NOT NULL,
      first_reaction_at    TEXT,
      first_reaction_by    TEXT,
      first_reaction_emoji TEXT,
      link_url   TEXT,
      link_title TEXT,
      link_site  TEXT,
      link_kind  TEXT,
      link_image TEXT,
      lat   REAL,
      lon   REAL,
      place TEXT
    );
    """ + REACTIONS_TABLE + ";" + COMMENTS_TABLE + ";" + COMMENTS_INDEX + ";"
    MIGRATIONS = {
        1: [
            "ALTER TABLE posts ADD COLUMN first_reaction_at TEXT",
            "ALTER TABLE posts ADD COLUMN first_reaction_by TEXT",
            "ALTER TABLE posts ADD COLUMN first_reaction_emoji TEXT",
            REACTIONS_TABLE,
        ],
        2: [COMMENTS_TABLE, COMMENTS_INDEX],
        3: [f"ALTER TABLE posts ADD COLUMN {c} TEXT" for c in
            ("link_url", "link_title", "link_site", "link_kind", "link_image")],
        4: [f"ALTER TABLE posts ADD COLUMN {c}" for c in ("lat REAL", "lon REAL", "place TEXT")],
    }

    def __init__(self, db_path: str, photo_dir: str, clock=utc_now, unfurl=None):
        self.photo_dir = photo_dir
        # text -> {"url", "title", "site", "kind", "image": (jpeg, w, h) | None} or None (T-147).
        self.unfurl = unfurl
        os.makedirs(photo_dir, exist_ok=True)
        super().__init__(db_path, clock=clock)

    # Reading

    def list(self, limit: int = DEFAULT_LIMIT) -> list:
        """Pinned posts first, then newest first."""
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT * FROM posts ORDER BY pinned DESC, created DESC, id DESC LIMIT ?", (limit,)
            ).fetchall()
            ids = [r["id"] for r in rows]
            reactions = self._reactions(conn, ids)
            comments = self._comment_summaries(conn, ids)
        return [self._json(r, reactions.get(r["id"], []), comments.get(r["id"])) for r in rows]

    def places(self) -> list:
        """Every post with a place, newest first: the notes on the family map (T-154)."""
        where = "lat IS NOT NULL AND lon IS NOT NULL"
        with closing(self.connect()) as conn:
            rows = conn.execute(f"SELECT * FROM posts WHERE {where} ORDER BY created DESC, id DESC").fetchall()
        return [
            {
                "id": r["id"],
                "author_id": r["author_id"],
                "author": r["author"],
                "text": r["text"],
                "photo_url": PHOTO_URL_PREFIX + r["photo"] if r["photo"] else None,
                "created": r["created"],
                "location": self._location_json(r),
            }
            for r in rows
        ]

    def get(self, post_id: int):
        with closing(self.connect()) as conn:
            row = conn.execute("SELECT * FROM posts WHERE id = ?", (post_id,)).fetchone()
            if row is None:
                return None
            reactions = self._reactions(conn, [post_id])
            comments = self._comment_summaries(conn, [post_id])
        return self._json(row, reactions.get(post_id, []), comments.get(post_id))

    def first_reactions(self, author_id: str, since: str) -> list:
        """The caller's posts whose first reaction (by someone else) came after `since`, oldest first."""
        if not isinstance(since, str) or not since.strip():
            raise WallError("since is required (ISO time, e.g. 2026-11-18T12:00:00Z)", 400)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT id, text, photo, first_reaction_at, first_reaction_by, first_reaction_emoji FROM posts"
                " WHERE author_id = ? AND first_reaction_at > ? ORDER BY first_reaction_at, id LIMIT ?",
                (author_id, since.strip(), FIRST_REACTIONS_LIMIT),
            ).fetchall()
        return [
            {
                "post_id": r["id"],
                "text": r["text"],
                "has_photo": r["photo"] is not None,
                "at": r["first_reaction_at"],
                "by": r["first_reaction_by"],
                "emoji": r["first_reaction_emoji"],
            }
            for r in rows
        ]

    def comments(self, post_id: int):
        """All comments on a post, oldest first; None when the post doesn't exist."""
        with closing(self.connect()) as conn:
            if conn.execute("SELECT 1 FROM posts WHERE id = ?", (post_id,)).fetchone() is None:
                return None
            rows = conn.execute(
                "SELECT * FROM comments WHERE post_id = ? ORDER BY created, id", (post_id,)
            ).fetchall()
        return [self._comment_json(r) for r in rows]

    def new_comments(self, author_id: str, since: str) -> list:
        """Comments by others on the caller's posts made after `since`, oldest first."""
        if not isinstance(since, str) or not since.strip():
            raise WallError("since is required (ISO time, e.g. 2026-11-18T12:00:00Z)", 400)
        with closing(self.connect()) as conn:
            rows = conn.execute(
                "SELECT c.id, c.post_id, c.author, c.text, c.created, p.text AS post_text, p.photo"
                " FROM comments c JOIN posts p ON p.id = c.post_id"
                " WHERE p.author_id = ? AND c.author_id != ? AND c.created > ?"
                " ORDER BY c.created, c.id LIMIT ?",
                (author_id, author_id, since.strip(), NEW_COMMENTS_LIMIT),
            ).fetchall()
        return [
            {
                "id": r["id"],
                "post_id": r["post_id"],
                "post_text": r["post_text"],
                "has_photo": r["photo"] is not None,
                "by": r["author"],
                "text": r["text"],
                "at": r["created"],
            }
            for r in rows
        ]

    def photo_path(self, filename: str):
        """Path of a stored photo, or None for names that aren't ours or files that are gone."""
        self.require_ready()
        if not PHOTO_NAME_RE.match(filename):
            return None
        path = os.path.join(self.photo_dir, filename)
        return path if os.path.isfile(path) else None

    # Writing

    def create(self, author_id: str, author: str, text, photo: bytes = None, lat=None, lon=None, place=None) -> dict:
        author_id = (author_id or "").strip()
        author = (author or "").strip()
        text = (text or "").strip() or None
        if not author_id or not author:
            raise WallError("author_id and author are required", 400)
        if text is None and not photo:
            raise WallError("A post needs text or a photo", 400)
        lat, lon, place = self._location(lat, lon, place)

        filename = width = height = None
        if photo:
            ext, width, height = self._inspect_photo(photo)
        link = self.unfurl(text) if self.unfurl and text else None
        written = []
        try:
            if photo:
                filename = self._write(photo, ext)
                written.append(filename)
            link_image = None
            if link and link.get("image"):
                link_image = self._write(link["image"][0], "jpg")
                written.append(link_image)
            with closing(self.connect()) as conn, conn:
                cur = conn.execute(
                    "INSERT INTO posts (author_id, author, text, photo, photo_width, photo_height, created,"
                    " link_url, link_title, link_site, link_kind, link_image, lat, lon, place)"
                    " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    (author_id, author, text, filename, width, height, self.clock(),
                     link and link["url"], link and link.get("title"), link and link.get("site"),
                     link and link.get("kind"), link_image, lat, lon, place),
                )
                post_id = cur.lastrowid
        except Exception:
            for name in written:
                os.remove(os.path.join(self.photo_dir, name))
            raise
        return self.get(post_id)

    def _write(self, data: bytes, ext: str) -> str:
        name = f"{uuid.uuid4().hex}.{ext}"
        with open(os.path.join(self.photo_dir, name), "wb") as f:
            f.write(data)
        return name

    def delete(self, post_id: int) -> bool:
        with closing(self.connect()) as conn, conn:
            row = conn.execute("SELECT photo, link_image FROM posts WHERE id = ?", (post_id,)).fetchone()
            if row is None:
                return False
            conn.execute("DELETE FROM comments WHERE post_id = ?", (post_id,))
            conn.execute("DELETE FROM posts WHERE id = ?", (post_id,))
        for name in (row["photo"], row["link_image"]):
            if name:
                try:
                    os.remove(os.path.join(self.photo_dir, name))
                except FileNotFoundError:
                    pass
        return True

    def react(self, post_id: int, user_id: str, user_name: str, emoji) -> dict | None:
        """Adds the caller's [emoji] (idempotent); None when the post doesn't exist."""
        emoji = self._emoji(emoji)
        now = self.clock()
        with closing(self.connect()) as conn, conn:
            post = conn.execute("SELECT author_id, first_reaction_at FROM posts WHERE id = ?", (post_id,)).fetchone()
            if post is None:
                return None
            conn.execute(
                "INSERT OR IGNORE INTO reactions (post_id, user_id, user_name, emoji, created) VALUES (?, ?, ?, ?, ?)",
                (post_id, user_id, user_name, emoji, now),
            )
            if post["first_reaction_at"] is None and post["author_id"] != user_id:
                conn.execute(
                    "UPDATE posts SET first_reaction_at = ?, first_reaction_by = ?, first_reaction_emoji = ?"
                    " WHERE id = ?",
                    (now, user_name, emoji, post_id),
                )
        return self.get(post_id)

    def unreact(self, post_id: int, user_id: str, emoji) -> dict | None:
        """Removes the caller's [emoji]; the first-reaction record stays (one notification per post)."""
        emoji = self._emoji(emoji)
        with closing(self.connect()) as conn, conn:
            if conn.execute("SELECT 1 FROM posts WHERE id = ?", (post_id,)).fetchone() is None:
                return None
            conn.execute(
                "DELETE FROM reactions WHERE post_id = ? AND user_id = ? AND emoji = ?", (post_id, user_id, emoji)
            )
        return self.get(post_id)

    def add_comment(self, post_id: int, author_id: str, author: str, text) -> dict | None:
        """The new comment; None when the post doesn't exist."""
        text = text.strip() if isinstance(text, str) else ""
        if not text:
            raise WallError("text is required", 400)
        if len(text) > MAX_COMMENT_LENGTH:
            raise WallError(f"A comment is at most {MAX_COMMENT_LENGTH} characters", 400)
        with closing(self.connect()) as conn, conn:
            if conn.execute("SELECT 1 FROM posts WHERE id = ?", (post_id,)).fetchone() is None:
                return None
            cur = conn.execute(
                "INSERT INTO comments (post_id, author_id, author, text, created) VALUES (?, ?, ?, ?, ?)",
                (post_id, author_id, author, text, self.clock()),
            )
            row = conn.execute("SELECT * FROM comments WHERE id = ?", (cur.lastrowid,)).fetchone()
        return self._comment_json(row)

    def delete_comment(self, post_id: int, comment_id: int, user_id: str):
        """Deletes it if the caller wrote the comment or the post. Raises 404/403 otherwise."""
        with closing(self.connect()) as conn, conn:
            row = conn.execute(
                "SELECT c.author_id, p.author_id AS post_author FROM comments c"
                " JOIN posts p ON p.id = c.post_id WHERE c.id = ? AND c.post_id = ?",
                (comment_id, post_id),
            ).fetchone()
            if row is None:
                raise WallError("Comment not found", 404)
            if user_id not in (row["author_id"], row["post_author"]):
                raise WallError("Only the comment's or the post's author can delete it", 403)
            conn.execute("DELETE FROM comments WHERE id = ?", (comment_id,))

    def toggle_pin(self, post_id: int):
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("UPDATE posts SET pinned = 1 - pinned WHERE id = ?", (post_id,))
            if cur.rowcount == 0:
                return None
        return self.get(post_id)

    def remove_place(self, post_id: int):
        """The post without its place; None when it doesn't exist."""
        with closing(self.connect()) as conn, conn:
            cur = conn.execute("UPDATE posts SET lat = NULL, lon = NULL, place = NULL WHERE id = ?", (post_id,))
            if cur.rowcount == 0:
                return None
        return self.get(post_id)

    # Helpers

    @staticmethod
    def _location(lat, lon, place) -> tuple:
        """Checked (lat, lon, place) of a new post, from form fields; all None without a place."""
        place = (place or "").strip() or None
        if lat is None and lon is None:
            if place:
                raise WallError("place needs lat and lon", 400)
            return None, None, None
        if lat is None or lon is None:
            raise WallError("lat and lon only go together", 400)
        if place and len(place) > MAX_PLACE_LENGTH:
            raise WallError(f"place is at most {MAX_PLACE_LENGTH} characters", 400)
        return WallStore._degrees(lat, "lat", 90), WallStore._degrees(lon, "lon", 180), place

    @staticmethod
    def _degrees(value, name: str, limit: int) -> float:
        try:
            degrees = float(value)
        except (TypeError, ValueError):
            degrees = None
        # The range check also refuses NaN and infinity.
        if degrees is None or not -limit <= degrees <= limit:
            raise WallError(f"{name} must be a number from -{limit} to {limit}", 400)
        return degrees

    @staticmethod
    def _location_json(row):
        if row["lat"] is None or row["lon"] is None:
            return None
        return {"lat": row["lat"], "lon": row["lon"], "place": row["place"]}

    @staticmethod
    def _emoji(value) -> str:
        if value not in REACTIONS:
            raise WallError("emoji must be one of " + " ".join(REACTIONS), 400)
        return value

    @staticmethod
    def _reactions(conn, post_ids: list) -> dict:
        """{post id: [{emoji, count, user_ids, names}]}, emojis in `REACTIONS` order, people by time."""
        if not post_ids:
            return {}
        marks = ",".join("?" * len(post_ids))
        rows = conn.execute(
            f"SELECT post_id, user_id, user_name, emoji FROM reactions WHERE post_id IN ({marks})"
            " ORDER BY created, user_id",
            post_ids,
        ).fetchall()
        grouped: dict = {}
        for r in rows:
            entry = grouped.setdefault(r["post_id"], {}).setdefault(
                r["emoji"], {"emoji": r["emoji"], "count": 0, "user_ids": [], "names": []}
            )
            entry["count"] += 1
            entry["user_ids"].append(r["user_id"])
            entry["names"].append(r["user_name"])
        return {
            post_id: [by_emoji[e] for e in REACTIONS if e in by_emoji]
            for post_id, by_emoji in grouped.items()
        }

    @classmethod
    def _comment_summaries(cls, conn, post_ids: list) -> dict:
        """{post id: (count, last `COMMENTS_PREVIEW` comments oldest first)} for posts with comments."""
        if not post_ids:
            return {}
        marks = ",".join("?" * len(post_ids))
        rows = conn.execute(
            f"SELECT * FROM (SELECT *, ROW_NUMBER() OVER (PARTITION BY post_id ORDER BY created DESC, id DESC) AS rn,"
            f" COUNT(*) OVER (PARTITION BY post_id) AS total FROM comments WHERE post_id IN ({marks}))"
            " WHERE rn <= ? ORDER BY post_id, created, id",
            [*post_ids, COMMENTS_PREVIEW],
        ).fetchall()
        out: dict = {}
        for r in rows:
            entry = out.setdefault(r["post_id"], (r["total"], []))
            entry[1].append(cls._comment_json(r))
        return out

    @staticmethod
    def _comment_json(row) -> dict:
        return {
            "id": row["id"],
            "post_id": row["post_id"],
            "author_id": row["author_id"],
            "author": row["author"],
            "text": row["text"],
            "created": row["created"],
        }

    @staticmethod
    def _inspect_photo(data: bytes):
        return inspect_photo(data, error_cls=WallError, allow_gif=True)

    @staticmethod
    def _json(row, reactions=(), comments=None) -> dict:
        count, preview = comments or (0, [])
        return {
            "id": row["id"],
            "author_id": row["author_id"],
            "author": row["author"],
            "text": row["text"],
            "photo_url": PHOTO_URL_PREFIX + row["photo"] if row["photo"] else None,
            "photo_width": row["photo_width"],
            "photo_height": row["photo_height"],
            "pinned": bool(row["pinned"]),
            "created": row["created"],
            "reactions": list(reactions),
            "comment_count": count,
            "comments_preview": preview,
            "link": {
                "url": row["link_url"],
                "title": row["link_title"],
                "site": row["link_site"],
                "kind": row["link_kind"] or "page",
                "image_url": PHOTO_URL_PREFIX + row["link_image"] if row["link_image"] else None,
            } if row["link_url"] else None,
            "location": WallStore._location_json(row),
        }
