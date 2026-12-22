# T-153 — Immich photos on the family map

**Status:** ready (mockup approved by the owner, 2026-12-22)
**Component:** Android (`:feature:map`, `:feature:timeline`, contract in `:core:model`)
**Depends on:** T-152  
**Decisions:** [ADR 0027](../decisions/0027-family-map.md) §6; replaces the idea of T-009  
**Mockup:** https://claude.ai/artifact/QaTbxyeDEqtopuUHmy9JKq (private to the owner)

## Goal

A switch on the family map shows where the photos in Immich were taken: all of them, or only those
of one person.

## Design

- **Switch:** a "Photos" button on the map, off by default, remembered on the phone. While it is off,
  nothing is fetched.
- **Data:** Immich `GET /api/map/markers?withPartners=true` with the viewer's own token. It returns
  `id, lat, lon, city, state, country` for every photo with a location, in one response, and by default
  only assets with timeline visibility (no archive, no Locked Folder). No Picfort server change.
- **Why not Room:** the phone's copy keeps only city, state and country. Adding coordinates would need
  a migration and another EXIF backfill (see T-128).
- **Partners:** show only those the timeline shows, so the map and the timeline agree.
- **Contract:** `PhotoMapProvider` in `:core:model`, implemented by `:feature:timeline`
  (like `DayPhotosProvider`), bound with Hilt. `:feature:map` doesn't depend on the timeline.
- **By person** (owner request, 2026-12-22): the map's people row also filters the photos. Nobody
  selected: all photos. A person selected: only photos **they are in** (Immich faces), not photos
  they took. Their position pin works as before.
  - `/map/markers` has no person filter. Read the person's asset ids the way the Photos people filter
    does (`PeopleFilterViewModel`, `FamilyMemberProvider.myPersonIds`) and keep the markers with those ids.
    The grid loads 100 per page (`personAssets`); the map needs every page, so use the largest page
    size (1000) and show photos as pages arrive.
  - With photos on, the row also shows manual members: a child without a phone has photos, just no pin.
  - A member not linked to an Immich person: say so and offer linking, as in Photos.
  - Selecting a person fits the map to their position; without a position, to their photos.
- **Drawing:** a clustered `GeoJsonSource`. Clusters show a count, single photos a small square
  thumbnail, loaded only for the visible area. Member pins are always on top.
- **Tap a cluster:** zoom in; at the maximum zoom, open its photos in the viewer. **Tap a photo:** open
  the viewer. Both go through `CollectionsRepository.putList` and `ImageDetailsRoute.source`. Markers
  don't say whether an asset is a video: take that from the local copy.
- **Memory only:** keep the markers while the screen lives, don't write them to disk.
- **First view:** the map still fits the people; turning photos on doesn't move it.
- **Errors:** offline or a refused call shows a short message; the people stay on the map.

## Done when

- [ ] Unit tests: markers to GeoJSON, partner filter, person filter (linked, not linked, no photos), video lookup, switch remembered, nothing fetched
  while off.
- [ ] Paparazzi: the button on and off, one person selected, person not linked, loading, error.
- [ ] Emulator, test server: photos with GPS appear, a cluster zooms in, a photo opens, Back returns to
  the same place on the map.
- [ ] Smooth with 20 000 markers (generated data).
- [ ] `AGENTS.md` of the touched modules updated; the Definition of Done in the root `AGENTS.md` is met.
