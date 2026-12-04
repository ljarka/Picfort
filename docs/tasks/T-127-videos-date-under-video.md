# T-127 — Videos feed: date under the video, location flush right on the same line

**Status:** in-progress  
**Component:** Android (`:feature:timeline`)  
**Origin:** owner feedback (2026-12-04) on the T-126 feed layout  
**Depends on:** T-126 (reserved card slot), T-124 (location line)

## Summary

The date (with the partner badge) moves from a header above the video to the text block under
it, as the first line. The **location shares that line, aligned to the right edge** (pin + name,
long names ellipsize); title, description and transcript chip follow below. The video area gains
the old header's height inside the same reserved slot.

## Design

- `VideoFeedCard`: no header `Row`; the card is video `Box` + `VideoCardText`.
- `VideoCardText`: first row = date + partner badge on the left, location `Row(weight(1f),
  Arrangement.End)` on the right (text `weight(1f, fill = false)` so it ellipsizes instead of
  pushing the date); the empty-card guard also considers the date.

## Acceptance criteria

- [x] Date sits under the video; location on the same line, flush right; partner badge with the date.
- [x] Two cards per screen unchanged; Paparazzi feed snapshots re-recorded.