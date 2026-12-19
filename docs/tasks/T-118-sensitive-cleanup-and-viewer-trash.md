# T-118 — "Sensitive" in Clean up, trash from the full-screen viewer, frame icon

**Status:** done (`a4f53a5`)  
**Component:** Server (`/photo-insights/cleanup`), Android (`:feature:timeline`, `:core:ui`)  
**Origin:** owner request (2026-11-30)  
**Depends on:** T-089 (Clean up), T-102 (`is_sensitive` labels)

## Summary

1. **Clean up → "Sensitive"**: photos the photo AI marked `is_sensitive` (ID cards, bank or
   medical papers) — better not kept in the library at all. Listed whatever their quality,
   newest analysis first, until trashed or kept ("Keep" = `dismiss`; the photo still never
   reaches the shared frame).
2. **Viewer → Move to trash**, always (photos and videos, timeline, albums, search, memories,
   Clean up), except in the Trash screen's own viewer.
   Immich assets: confirm dialog → Immich trash (+ forget the photo's insight); phone-only:
   the system trash dialog (Android 11+). The viewer stays open on the next photo; lists behind
   it drop the photo (`CollectionsRepository.trashedAssets`); last photo gone → viewer closes.
3. **Frame icon**: "Show on frame" uses `ic_photo_frame` (photo frame on a stand) instead of
   Send; "Frame settings" moved from the gear to the ⋮ menu.

## Design

- Server: `list_cleanup(kind="sensitive")` = `is_sensitive = 1 AND dismissed = 0` (owner only);
  items carry `is_sensitive`. `GET /photo-insights/cleanup?filter=sensitive`.
- App: `CleanupFilter.Sensitive`; `cleanupSubtitle` leads with "Sensitive data".
- Viewer: `ImageDetailsViewModel.trash`/`onLocalTrashResult`, `revision` re-reads pages and the
  pager's page count after a photo left the list.

## Acceptance criteria

- [x] Server tests: sensitive filter (any quality, owner only, kept drops out, still off the
      frame), endpoint accepts `sensitive`. App: subtitle test, Paparazzi `cleanupSensitive`.
- [x] All checks green (boundaries, ktlint, unit, Paparazzi, `lintDebug`).
- [x] Device: viewer trash on the test account (`maestro/viewer-trash.yaml`, 2026-12-19: Immich
      photo trashed from viewer, viewer closes on last photo, item visible in Trash, Trash viewer
      hides Move to trash, restored cleanly; local photo also triggers Android 11+ system trash
      dialog).
