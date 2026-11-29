# T-117 — Device flows green again; flows for albums, Trash and Clean up

**Status:** done (`2d67e4c`, `5960bdf`)  
**Component:** `maestro/`, `scripts/`, `:app`, `:feature:family`, `:feature:frame`, `:feature:school-journal`  
**Origin:** owner asked why changes were no longer checked on the emulator (2026-11-29)

## Problem

No task since mid-November ran the Maestro flows: the Definition of Done does not ask for a device
check. On 2026-11-29 only 5 of 15 flows passed, for reasons that had piled up:

- Test server image from 2026-11-18 (no T-108/T-109 server code) with a revoked Immich key.
- `permissions: all: allow` stopped at the merged aicore `BIND_SERVICE` permission, so
  notifications and photos stayed denied and the system dialog covered the app.
- Exact alarms off after a clean install: the T-039 reminder came too late, the shade stayed
  open and every later flow failed.
- Flows behind the UI (School empty text, Family quick action, Best strip, Settings layout) and
  test data left by earlier runs (past T054 events, old Wall posts).

## Bugs found in the app

- Address fields: Gboard autocorrect turned a typed `http://` into `https://` (LAN server never
  connected). Autocorrect is off in all four address fields.
- Family: "Add person" stayed hidden after the first setup until restart (`canAddMembers` was
  set once at creation). Unit test added.

## Changes

- `scripts/test-server.sh` (+ `--status`) rebuilds and recreates `picfort_test` from
  `picfort-server/` with the key from `test.env`.
- Explicit permissions in flows; `maestro-smoke.sh` allows exact alarms; reminder flow closes
  the shade on completion; `test-data.js` cleans old data (`WALL_CLEAN`, past T054 events) and
  checks an emptied album (`ALBUM_EMPTY`).
- New flows: `album-photos.yaml` (filters, share sheet, remove from album; never trash),
  `settings-trash-cleanup.yaml` (Trash, Clean up filters incl. Large files; read only).
- Not covered on device (visual only, Paparazzi has them): portrait frame photo on the Wall,
  timeline tile badges.

## Verification

```bash
./scripts/test-server.sh --status
./scripts/maestro-smoke.sh $(ls maestro/*.yaml | grep -v school-offline)   # 17/17, ~19 min
./scripts/maestro-smoke.sh maestro/school-family.yaml
docker stop picfort_test; SKIP_SERVER_CHECK=1 ./scripts/maestro-smoke.sh maestro/school-offline.yaml; docker start picfort_test
```

## Follow-up (not done)

- Definition of Done / `picfort-finish-task`: device check for every UI change, not only when
  the criteria ask for it (owner to decide).
- The emulator backs up its own media (incl. screen recordings) to the test account in Immich.
