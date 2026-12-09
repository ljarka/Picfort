# T-145 — Memories refresh when the day rolls over

**Status:** in-progress  
**Component:** app (`:feature:timeline`)  
**Origin:** Owner: Immich web shows memories for Dec 8–10, Picfort kept showing Dec 7 until the
manual Refresh. Two causes, one bug:

- **Bug:** `MemoriesViewModel` fetched only in `init`. The ViewModel lives as long as its
  navigation entry (tab switches with saved state, screen left open, app in background), so a
  fetch from yesterday stayed on screen — Immich generates memories overnight.
- **Not a bug:** Immich pre-generates memories ±3 days (`DAYS = 3`, `showAt`/`hideAt` windows);
  the web UI previews upcoming ones, Picfort asks `isUpcoming=false` (T-096: showing now), so
  Dec 9–10 appear on their own days.

## Design

- `MemoriesViewModel.onForeground()`: refresh when the day changed since the last fetch, or the
  last fetch is older than a minute (`memoriesNeedRefresh`, pure + unit-tested).
- `MemoriesScreen`: `LifecycleEventEffect(ON_START)` calls it — covers returning from background,
  from the viewer, and from another tab; the throttle keeps tab hops from re-fetching.
- `refresh()` records the fetch time and day.

## Acceptance criteria

- [x] Unit test (`MemoriesRefreshTest`: new day, never fetched, within/after a minute).
- [x] `./scripts/check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
  `verifyPaparazziDebug`, `lintDebug` green.
- [ ] Owner: after a night with the app in background, Memories shows the new day without Refresh.
