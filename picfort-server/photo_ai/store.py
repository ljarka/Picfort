"""SQLite persistence for Photo AI insights, album/similar suggestions, and member keys."""

import json
import logging
import threading
from contextlib import closing

from store import SqliteStore, utc_now

from .rules import (
    AI_PHOTO_CATEGORIES,
    BEST_MIN_QUALITY,
    CATEGORIES,
    FRAME_WORTHY_TAG,
    ISSUES,
    MAX_ATTEMPTS,
    SERVER_LIBRARY,
)

log = logging.getLogger("photo_ai")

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

