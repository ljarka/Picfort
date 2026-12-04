# T-129 — Videos feed: portrait cards taller than landscape

**Status:** done (42e7a8e)  
**Component:** Android (`:feature:timeline`)  
**Origin:** owner feedback (2026-12-05) on the T-126 uniform slot  
**Depends on:** T-126 (reserved card slots)

## Summary

Uniform half-viewport slots gave portrait and landscape videos the same space. Now the reserved
slot follows orientation: **landscape keeps half the list viewport** (two per screen, T-126),
**portrait reserves three quarters** of it, so vertical videos dominate the screen and show more
of their frame (less blurred backdrop beside the FIT video).

## Design

- `VideosFeedContent`: `landscapeSlot = (maxHeight - FEED_CARD_SPACING) / 2`,
  `portraitSlot = maxHeight * PORTRAIT_SLOT_FRACTION` (0.75); each card gets the slot for its
  `isLandscape` flag (unknown ratio counts as portrait).
- `VideoFeedCard` unchanged: `heightIn(min = slotHeight)`, video `weight(1f)` with the 160 dp
  floor, text below; an expanded transcript may still grow the card.

## Acceptance criteria

- [x] Portrait cards visibly taller than landscape; landscape pairs still fill the viewport.
- [x] Paparazzi feed snapshot re-recorded; module tests green.