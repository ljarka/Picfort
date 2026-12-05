# T-138 — Video EXIF backfill resumable and single-flight; video AI stays on a full page

**Status:** done (722b3cf)  
**Component:** `:feature:timeline` (`SyncTimelineSource.kt`), `:core:database` (`RemoteAssetsDao`),
Picfort server (`video_ai.py`)  
**Origin:** review of T-136 / T-137 (2026-12-05)

## Problems found

- The T-128 backfill saved its rows only after the last `getAssetInfo`: leaving the Videos screen
  cancelled it and lost everything, so with 500+ videos it could still never land (T-136's cause,
  moved from Photos to Videos).
- Since T-136 optional signals start before the sync mutex: Photos and Videos refreshing together
  ran the backfill twice in parallel (hundreds of duplicate Immich calls).
- T-137 advanced the deep window even when a page filled the batch, so that page's remaining short
  videos waited a full lap of the library.
- A page holding only another owner's videos ended the scan (`has_next` was taken after the owner
  filter; pre-existing).

## Design

- `backfillInChunks`: fetch four at a time, save every 50 (`VIDEO_EXIF_CHUNK`); the backfill reads
  `videoIdsWithoutPlaceOrDescription()` (replaces `videoIds()`), so a cancelled run resumes.
- `RunningSignals.runOnce`: an optional signal already in flight is not started again.
- Server: `break` before `page += 1` when the batch is full again; `has_next` from the unfiltered
  page.

## Acceptance criteria

- [x] Tests: chunks saved before a failure stay; a running signal is skipped; deep window stays
      on a full page; other owners' page does not end the scan (both fail on the old code).
- [x] `:feature:timeline`/`:core:database` unit tests, `ktlintCheck`, `lintDebug`, boundaries,
      server suite (326) green.
- [ ] Owner device check together with T-136/T-128: locations appear after a few Videos visits.
