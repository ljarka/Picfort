# T-135 — Videos feed: card size stable between thumbnail and playback

**Status:** done (f63c869)  
**Component:** `:feature:timeline` (`videos/VideosFeedScreen.kt`)  
**Origin:** owner report (2026-12-05): portrait videos grow when playback starts; the size must not
change, and portrait cards should be large in both the preview and the playing state

## Summary

The feed card's video area changed size when auto-play started: a portrait thumbnail rendered
small, the playing surface rendered tall. Now the video area is exactly the reserved slot minus
the text below it, identical in both states, and portrait cards fill their three-quarter slot
(T-129) already in the preview.

## Root cause

- `LazyColumn` measures items with unbounded max height, so `Column(heightIn(min = slot))` +
  `weight(1f)` never reserved the slot — the video Box wrapped its content.
- Not playing: `AsyncImage` under unbounded height falls back to the image's intrinsic px→dp size
  (small). Playing: the `RESIZE_MODE_ZOOM` surface measures itself from the video aspect (tall for
  portrait), and without clipping it spilled over the text below.

## Design

- `VideoFeedCard` is a `SubcomposeLayout`: measure the text block first, then the video surface at
  `max(slot − textHeight, MIN_FEED_VIDEO_HEIGHT)`; card height `max(slot, video + text)` keeps the
  T-126 growth when a transcript/description is expanded. One pass, no state, no settle jump.
- The surface Box gets `clipToBounds()` so the ZOOM crop stays inside the reserved area (T-132).
- Slot fractions unchanged: landscape half the viewport (two per screen), portrait three quarters.

## Acceptance criteria

- [x] Snapshot pair `videoFeedCardKeepsItsSlotWhenPlaybackStarts` (thumbnail / playing stub):
      identical video area and text geometry.
- [x] `:feature:timeline:testDebugUnitTest` + `verifyPaparazziDebug` green (snapshots re-recorded).
- [x] `ktlintCheck` and `check-modular-boundaries.sh` green.