# T-127 — Videos feed: date under the video, location flush right, hairline progress on the card

**Status:** done (dd2c228)  
**Component:** Android (`:feature:timeline`)  
**Origin:** owner feedback (2026-12-04) on the T-126 feed layout  
**Depends on:** T-126 (reserved card slot), T-124 (location line, reel scrubber)

## Summary

The date (with the partner badge) moves from a header above the video to the text block under
it, as the first line. The **location shares that line, aligned to the right edge** (pin + name,
long names ellipsize). Directly under the video, **above the date/location line**, a **hairline
progress bar** like the reel's shows the playing card's position (drag/tap seeks the feed player);
title, description and transcript chip follow below. The video area gains the old header's height
inside the same reserved slot.

## Design

- `VideoFeedCard`: no header `Row`; the card is video `Box` + `VideoCardText`.
- `VideoCardText`: `VideoScrubber` first (theme primary / onSurfaceVariant colors), then the row
  with date + partner badge on the left and location `Row(weight(1f), Arrangement.End)` on the
  right (text `weight(1f, fill = false)` so it ellipsizes instead of pushing the date), then the text.
- `VideoScrubber` (ex-`ReelScrubber`) moves to `FeedVideoPlayer.kt`, shared by reel (white on
  black) and feed cards; `VideosFeedScreen` polls the shared player's position every 250 ms and
  seeks it from the active card's bar. Inactive cards show an empty track and ignore seeks.
- The empty-card guard also considers the date.

## Acceptance criteria

- [x] Date sits under the video; location on the same line, flush right; partner badge with the date.
- [x] Hairline progress directly under the video, above the date/location line, on every card; the
      playing card's bar advances and seeks the feed player; inactive bars stay empty.
- [x] Two cards per screen unchanged; Paparazzi feed snapshots re-recorded (reel unchanged).