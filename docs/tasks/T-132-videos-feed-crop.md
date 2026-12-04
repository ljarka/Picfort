# T-132 — Videos feed: crop the playing video to the card, no letterbox bars

**Status:** done (d84f541)  
**Component:** Android (`:feature:timeline`)  
**Origin:** owner feedback (2026-12-05): blurred bars above/below a landscape video in its
reserved card look wrong; crop the video to fit the card instead  
**Depends on:** T-126/T-129 (reserved slots), T-124 (blurred backdrop)

## Summary

The feed's shared player used `RESIZE_MODE_FIT`, so a 16:9 video in a near-square landscape slot
(or any video whose ratio differs from the slot) left blurred thumbnail bars above and below.
The playing surface now uses `RESIZE_MODE_ZOOM` — the video **crops to fill the reserved card**,
edge to edge, like the inactive thumbnails already do (`ContentScale.Crop`). The small blurred
thumbnail remains only as the placeholder until the surface renders. The full-screen reel keeps
its FIT/rotate behaviour (nothing cropped there).

## Design

- `VideosFeedScreen` `videoSurface`: `AspectRatioFrameLayout.RESIZE_MODE_ZOOM`.
- Backdrop comment updated: placeholder while buffering, not a letterbox fill.

## Acceptance criteria

- [x] Playing feed video fills its card (crop), no blurred bars; reel unchanged.
- [x] Module tests + Paparazzi green (snapshots unchanged: tests render no player surface).