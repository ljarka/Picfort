# T-136 — Videos feed: location/description never arrive (backfill blocked by sync)

**Status:** done (45a87d2)  
**Component:** `:feature:timeline` (`SyncTimelineSource.kt`, `VideosViewModel.kt`)  
**Origin:** owner report (2026-12-05, v0.9.61): feed cards show no location and no description,
while Immich has place names for 531 videos (verified over the API with `withExif: true`)

## Root cause

- The T-128 EXIF backfill ran **after** `engine.sync()` inside `refresh()`: a sync that throws
  (network/HTTP) skipped every optional signal, backfill included.
- `refresh()` lives in the calling ViewModel's scope: leaving Photos for Videos cancels a
  long-running sync/backfill mid-flight, and the Videos screen never asked for a refresh itself —
  it only read the cached copy. Place names therefore never landed on the phone.

## Design

- `SyncTimelineSource.refresh()`: due optional signals launch **beside** the sync in a
  `supervisorScope`; the sync runs as an `async` child whose failure is rethrown after the signals
  finish. A sync reset still clears the schedule afterwards.
- `VideosViewModel.init`: quiet `timelineRepository.refresh()` on visit, so sync and backfill
  progress while the feed is watched (the screen people actually stay on).

## Acceptance criteria

- [x] Backfill no longer depends on sync success; cancellation of one does not kill the other.
- [x] Videos visit triggers sync + backfill.
- [x] `:feature:timeline:testDebugUnitTest`, `ktlintCheck`, boundaries green.
- [ ] Owner device check: locations appear under feed cards after update (closes T-128 too).