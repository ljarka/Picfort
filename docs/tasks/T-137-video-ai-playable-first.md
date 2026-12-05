# T-137 — Video AI: playable-length videos first, deep scan advances every batch

**Status:** done (a14bde2)  
**Component:** Picfort server (`video_ai.py`)  
**Origin:** owner report (2026-12-05): no descriptions on the feed; the 65 analyzed videos were all
`too_long` while short videos (3 s, 7 s) waited untouched

## Root cause

`_pick_unanalyzed` filled every batch from the newest page first. The family's newest videos are
all over the 10-minute limit, so each batch marked five more `too_long` and the deep-scan page
never advanced — short older videos (the ones that would get descriptions and faces) were
unreachable for weeks.

## Design

- Scan the newest page plus the deep window (stored page, `MAX_SCAN_PAGES` cap) and **prefer
  unanalyzed videos whose `duration` parses within `VIDEO_AI_MAX_DURATION_SECONDS`**.
- Leftover batch slots still fill newest-first from the scanned pool, so over-limit videos keep
  getting their `too_long` mark and the dashboard stats stay honest.
- The deep window advances every batch and wraps to page 2 at the end (round-robin coverage).

## Acceptance criteria

- [x] New test: short videos on page 3 are picked before newer hour-long ones; after they are
      analyzed, leftover slots go newest-first.
- [x] Server suite green (324 tests).
- [ ] After deploy: next batches analyze the short videos; descriptions appear in Immich and on
      the feed (owner device check together with T-136/T-128).