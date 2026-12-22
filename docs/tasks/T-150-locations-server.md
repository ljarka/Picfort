# T-150 — Family map: last positions on the server

**Status:** done (f6c5e45)
**Component:** server (`picfort-server/locations.py`, `routes/locations.py`)
**Decisions:** [ADR 0027](../decisions/0027-family-map.md)
**Next:** T-151, T-152

## Goal

The server keeps each member's last position and gives it to the family.

## API

All calls need the Immich token: add `/locations` to `AUTH_PREFIXES` in `app.py`.

| Call | Does |
|---|---|
| `PUT /locations/me` | Body `{"lat", "lon", "accuracy_m", "recorded_at"}`; replaces my row; 204 |
| `DELETE /locations/me` | Deletes my row; 204 also when there is none |
| `GET /locations` | `{"locations": [{"user_id", "lat", "lon", "accuracy_m", "recorded_at"}]}` |

- The user always comes from `g.user.id`, never from the body.
- `lat` −90..90 and `lon` −180..180, finite numbers (not booleans); `accuracy_m` ≥ 0 or null;
  `recorded_at` ISO 8601 with a time zone, saved in UTC. Otherwise 400.
- A `recorded_at` in the future (phone clock) is saved as the server's time.
- An update older than the saved position is ignored (204), so a late retry can't move a pin back.

## Storage

- `LocationStore(SqliteStore)`, schema v1, `LOCATIONS_DB_PATH` (Dockerfile: `/data/locations.db`).
- One row per user: `user_id` primary key. No history table.
- `PRAGMA secure_delete = ON`, so old positions are not left in free pages.
- Rows with `recorded_at` older than 7 days are not returned, and are deleted on the next read or write.

## Privacy

No coordinates in logs, error messages or the dashboard.

## Done when

- [x] `python -m unittest discover -s tests -t tests` green, with a new `test_locations.py`: overwrite,
  delete, validation, future and older `recorded_at`, 7-day expiry, 401 without a token, one user
  can't write another's row.
- [x] `LocationStore` added to `test_migrations.py`; the API contract test covers the new calls.
- [x] `API.md` describes the calls; the Definition of Done in the root `AGENTS.md` is met.
