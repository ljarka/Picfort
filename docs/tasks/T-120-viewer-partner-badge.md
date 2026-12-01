# T-120 — Partner badge in the full-screen viewer, no trash for partners' photos

**Status:** done (38828e7)  
**Component:** Android (`:feature:timeline`, `:core:database`)  
**Origin:** owner request (2026-12-01)  
**Depends on:** T-118 (viewer trash)

## Summary

A partner's photo opened full screen shows the timeline's partner icon (`ic_status_partner`)
in the bottom-right corner, and no "Move to trash" (Immich lets only the owner trash it).

## Design

- `AssetIndex.isPartner`: from `TimelineAsset.isPartner` on the timeline; for albums, search,
  memories and Clean up from the local copy (`RemoteAssetsDao.ownerOf` vs the synced user id,
  `TimelineRepository.isPartnerAsset`). Assets not in the copy (another user's shared album)
  count as own: trashing them still answers "Only the owner can…".
- `ImageDetailsViewModel.canTrash(asset)`; badge hidden while zoomed.

## Acceptance criteria

- [x] Partner photo: badge bottom-right, no trash icon; own photo: trash, no badge.
- [ ] (not checked on a device; same code path via `isPartnerAsset`) The same in an album / search result containing a partner photo.
