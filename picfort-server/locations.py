"""Where each family member is now (T-150, ADR 0027): the last position only, never a history.

Coordinates never go to the log or into error messages.
"""

from contextlib import closing
from datetime import datetime, timedelta, timezone

from store import SqliteStore, StoreError

KEEP = timedelta(days=7)
MAX_ACCURACY_M = 10_000_000
TIME_FORMAT = "%Y-%m-%dT%H:%M:%SZ"

SCHEMA = """
CREATE TABLE locations (
  user_id      TEXT PRIMARY KEY,
  lat          REAL NOT NULL,
  lon          REAL NOT NULL,
  accuracy_m   REAL,
  recorded_at  TEXT NOT NULL
);
"""


def _number(value, name: str, low: float, high: float) -> float:
    # The range check also refuses NaN and infinity, which Python's JSON parser lets through.
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not low <= value <= high:
        raise StoreError(f"{name} must be a number from {low} to {high}")
    return float(value)


def _recorded_at(value, now: str) -> str:
    """In UTC with whole seconds, so times compare as text. A phone clock ahead of ours gives `now`."""
    try:
        parsed = datetime.fromisoformat(value)
        if parsed.tzinfo is None:
            raise ValueError
        utc = parsed.astimezone(timezone.utc).isoformat(timespec="seconds")
        return min(utc.replace("+00:00", "Z"), now)
    except (TypeError, ValueError, OverflowError):
        raise StoreError("recorded_at must be an ISO 8601 time with a time zone") from None


class LocationStore(SqliteStore):
    SCHEMA = SCHEMA
    NAME = "locations"
    FILE_MODE = 0o600

    def _raw_connect(self):
        conn = super()._raw_connect()
        # Overwrite deleted rows with zeros instead of leaving them in free pages.
        conn.execute("PRAGMA secure_delete = ON")
        return conn

    def put(self, user_id: str, body: dict):
        """Replaces the user's position. One older than the saved one is ignored (a late retry)."""
        now = self.clock()
        row = (
            user_id,
            _number(body.get("lat"), "lat", -90, 90),
            _number(body.get("lon"), "lon", -180, 180),
            None if body.get("accuracy_m") is None else _number(body["accuracy_m"], "accuracy_m", 0, MAX_ACCURACY_M),
            _recorded_at(body.get("recorded_at"), now),
        )
        with closing(self.connect()) as conn:
            with conn:
                conn.execute(
                    "INSERT INTO locations (user_id, lat, lon, accuracy_m, recorded_at) VALUES (?, ?, ?, ?, ?)"
                    " ON CONFLICT(user_id) DO UPDATE SET lat = excluded.lat, lon = excluded.lon,"
                    " accuracy_m = excluded.accuracy_m, recorded_at = excluded.recorded_at"
                    " WHERE excluded.recorded_at >= locations.recorded_at",
                    row,
                )
                self._delete_expired(conn, now)
            self._forget_wal(conn)

    def delete(self, user_id: str):
        with closing(self.connect()) as conn:
            with conn:
                conn.execute("DELETE FROM locations WHERE user_id = ?", (user_id,))
            self._forget_wal(conn)

    def all(self) -> list[dict]:
        with closing(self.connect()) as conn:
            with conn:
                expired = self._delete_expired(conn, self.clock())
                rows = conn.execute(
                    "SELECT user_id, lat, lon, accuracy_m, recorded_at FROM locations ORDER BY user_id"
                ).fetchall()
            if expired:
                self._forget_wal(conn)
        return [dict(r) for r in rows]

    @staticmethod
    def _delete_expired(conn, now: str) -> int:
        oldest = datetime.strptime(now, TIME_FORMAT) - KEEP
        return conn.execute("DELETE FROM locations WHERE recorded_at < ?", (oldest.strftime(TIME_FORMAT),)).rowcount

    @staticmethod
    def _forget_wal(conn):
        """Empties the WAL file: it would otherwise still hold the previous positions."""
        conn.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
