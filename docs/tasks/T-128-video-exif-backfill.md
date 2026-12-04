# T-128 — Bug: Videos feed shows no location/description for older videos (EXIF backfill)

**Status:** in-progress  
**Priority:** HIGH — the T-124/T-127 card text is empty for most of the library  
**Component:** Android (`:feature:timeline`, `:core:database`)  
**Origin:** owner report (2026-12-05) on v0.9.55: Details shows the place, the feed card does not  
**Depends on:** T-124 (place columns, Immich-only descriptions), T-088/T-123 (EXIF cache)

## Problem

Immich **checkpoints `AssetExifV1`** in the sync stream (`syncAssetExifsV1` reads
`upsertQuery(..., ack)`): only EXIF rows changed after the session's last ack are sent. The
T-088/T-124 migration comments assumed the opposite ("no checkpoint yet"), so:

- `city`/`state`/`country` (new columns in Room v29) stay NULL for every asset whose EXIF was
  synced before the upgrade — the stream never re-sends those rows;
- `description` written by the video AI (or the family) before the last ack never arrives either,
  so the T-124 "Immich only" description shows nothing for older videos.

Details reads `GET /api/assets/{id}` live, which is why it shows the place while the feed does not.

## Fix

A **one-time EXIF backfill over REST** for remote videos, in the optional-signal pattern
(T-109): `OptionalSignal.VideoExif` (interval effectively forever) runs once per server + login
inside `SyncTimelineSource.refresh()`:

- `RemoteAssetsDao.videoIds()` (non-deleted remote videos) → `GET /api/assets/{id}` four at a
  time → `videoExifOf(id, exifInfo)` → `upsertExifs` (place, description, camera flag, size).
- 404/403 per asset: skipped (gone, or a partner's asset this key cannot read). Network/other
  errors: the signal stays due, the next sync retries. Success marks it fetched forever.
- New and changed EXIF keeps arriving through the sync stream as before; only the stale
  pre-upgrade rows need this pass.

## Acceptance criteria

- [x] After one sync on v0.9.56+, feed cards show location and Immich description for older videos.
- [x] Backfill runs once per server + login; failures retry on the next sync; no repeat traffic.
- [x] Unit tests for the EXIF mapping; module tests and boundaries green.
- [ ] Owner device check: open Videos after the update, place/description appear without Details.