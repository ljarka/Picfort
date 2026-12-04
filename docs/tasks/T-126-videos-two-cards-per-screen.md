# T-126 — Videos feed: two cards per screen, reserved space per video

**Status:** done (143a980)  
**Component:** Android (`:feature:timeline`)  
**Origin:** owner feedback (2026-12-04) on v0.9.54: each video must reserve more space — only two
videos on screen at once, with the location and description under the video  
**Depends on:** T-121 (feed), T-124 (card text, dimming, blurred backdrop)

## Summary

The feed no longer sizes cards by the video's aspect ratio (4:5..16:9), which let three short
landscape cards share a screen. Each card now **reserves half the list viewport** (two slots plus
one 16 dp gap fill it), so exactly two videos are on screen. The video area takes whatever the
date header and the text block (location, title, description, transcript chip) leave, never less
than 160 dp; an expanded transcript may grow the card past its slot.

## Design

- `VideosFeedContent`: `BoxWithConstraints` around the `LazyColumn`;
  `slotHeight = (maxHeight - FEED_CARD_SPACING) / 2` passed to each `VideoFeedCard`.
- `VideoFeedCard`: `Column.heightIn(min = slotHeight)`; video `Box.weight(1f).heightIn(min = 160.dp)`
  instead of `aspectRatio(feedAspectRatio)`; thumbnail `ContentScale.Crop` fills the reserved space
  (blurred small decode while playing, dimmed when inactive — T-124 rules unchanged).
- `VideoItem.feedAspectRatio` and the `MIN/MAX_FEED_ASPECT_RATIO` constants removed (unused).
- Auto-play (topmost half-visible card) and the reel are unchanged.

## Acceptance criteria

- [x] Exactly two video cards fit the list viewport at rest; scrolling keeps at most two on screen.
- [x] Location and description stay under each video; the video area never collapses below 160 dp.
- [x] Unit + Paparazzi tests green (feed snapshots re-recorded).