# T-153 — Immich photos on the family map

**Status:** done (9ca3974)
**Component:** Android (`:feature:map`, `:feature:timeline`, contract in `:core:model`)
**Depends on:** T-152  
**Decisions:** [ADR 0027](../decisions/0027-family-map.md) §6; replaces the idea of T-009  
**Mockup:** https://claude.ai/artifact/QaTbxyeDEqtopuUHmy9JKq (private to the owner)

## Goal

A switch on the family map shows where the **best** photos in Immich were taken: of everyone, or only
those of one person.

## Design

- **Switch:** a "Photos" button on the map, off by default, remembered on the phone. While it is off,
  nothing is fetched.
- **Data:** Immich `GET /api/map/markers` (`withPartners=false`) with the viewer's own token. It returns
  `id, lat, lon, city, state, country` for every photo with a location, in one response, and by default
  only assets with timeline visibility (no archive, no Locked Folder). No Picfort server change.
- **Only best photos** (owner decision, 2026-12-22): keep only markers whose id is among the photos
  tagged `ai/best/frame-worthy`. Their ids are already on the phone (`RemoteAssetsDao`, T-094), so this
  needs no new request. Best videos (`ai/best/video`) are left out. When no best photo has a location,
  say "No best photos with a location yet" instead of showing an empty layer.
- **Why not Room:** the phone's copy keeps only city, state and country. Adding coordinates would need
  a migration and another EXIF backfill (see T-128).
- **Only the viewer's own photos** (owner decision, 2026-12-22): Immich tags belong to one user, so the phone
  doesn't know which of a partner's photos are best. Two family members see different maps.
- **Contract:** `MapPhotos` in `:core:model`, implemented by `:feature:timeline`
  (like `DayPhotosProvider`), bound with Hilt. `:feature:map` doesn't depend on the timeline.
- **By person** (owner request, 2026-12-22): the map's people row also filters the photos. Nobody
  selected: all best photos. A person selected: only best photos **they are in** (Immich faces), not photos
  they took. Their position pin works as before.
  - `/map/markers` has no person filter. `search/metadata` with the person (`FamilyMemberProvider.myPersonIds`)
    **and** the best tag gives the ids of their best photos; keep the markers with those ids.
  - With photos on, the row also shows manual members: a child without a phone has photos, just no pin.
  - A member not linked to an Immich person: say so and offer linking, as in Photos.
  - Selecting a person fits the map to their position; without a position, to their photos.
- **Drawing:** a clustered `GeoJsonSource`. Clusters show a count, single photos a small square
  thumbnail, loaded only for the visible area. Member pins are always on top.
- **Tap a cluster:** zoom in; at the maximum zoom, open its photos in the viewer. **Tap a photo:** open
  the viewer. Both go through `CollectionsRepository.putList` and `ImageDetailsRoute.source`.
- **Memory only:** keep the markers while the screen lives, don't write them to disk.
- **First view:** the map still fits the people; turning photos on doesn't move it.
- **Errors:** offline or a refused call shows a short message; the people stay on the map.

## Done when

- [x] Unit tests: only own photos asked for, best filter (also none tagged), person filter (linked, not
  linked, no photos), switch remembered, nothing fetched while off. The map layer itself is checked on the emulator.
- [x] Paparazzi: the button on and off, one person selected, person not linked, loading, error.
- [x] Emulator, test server: photos with GPS appear, a cluster zooms in, a photo opens, Back returns to
  the same place on the map.
- [x] Smooth with 20 000 markers (generated data).
- [x] `AGENTS.md` of the touched modules updated; the Definition of Done in the root `AGENTS.md` is met.

## Notes from the work

- The best ids come from the phone's copy, refreshed every 6 hours (T-094): a newly picked photo shows up later.
- Over a card "Find things" is hidden, so the buttons take one row.
- Coming back from the viewer, or from the Wall, finds the map where it was left (camera with its padding).
- `/api/map/markers` answers hold coordinates: debug logging skips their bodies.
