# T-152 — Family map screen

**Status:** in-progress (mockup approved by the owner, 2026-12-22)
**Component:** Android (`:feature:map`, navigation in `:app`)
**Depends on:** T-150, T-151  
**Decisions:** [ADR 0027](../decisions/0027-family-map.md)  
**Mockup:** https://claude.ai/artifact/QaTbxyeDEqtopuUHmy9JKq (private to the owner)

## Goal

From the Family Wall, open a map with a photo pin for each member who shares their position.

## Entry

A map icon in the Family Wall's **top toolbar** (owner decision). `:app` adds it to the existing
`topBarActions` slot next to the school journal's icon, and opens a new `Screen.FamilyMap`.
`:feature:wall` doesn't change and doesn't know about the map.

## Screen

- **People row:** `MemberCarousel` as on the other screens, from `FamilyMemberProvider`.
- **Start:** the map fits all pins. One pin alone: street-level zoom, not the maximum.
- **Pins:** round member photo with the member's color as a ring; initials without a photo. Drawn to
  a bitmap and shown in a MapLibre `SymbolLayer`; overlap allowed, so nobody disappears.
- **Tap an avatar or a pin:** the map moves to that person and shows the name, "12 min ago" and the
  accuracy circle. Tapping the selected avatar again shows everyone.
- **Old position** (over 1 hour): greyed pin, age always visible.
- **No position:** greyed avatar; tapping says "Not sharing location". Manual members are left out.
- **My sharing is off or lacks permission:** a small banner that leads to the T-151 steps.
- **Refresh:** on open and every 60 s while visible (`pollEvery`). Opening the map also sends my own
  position if I share it.
- **"Find things"** (approved with the mockup, not drawn there): a button on the map that opens Google's
  Find Hub app, where Bluetooth tags (e.g. on a backpack) are shown. If the app is missing, open its
  store page. Picfort never learns a tag's position and needs no Google account access: Find Hub has
  no official API for that.
- **States:** no server (`ServerRequiredContent`), offline (last loaded positions stay, with their
  age), nobody shares yet, older server without `/locations` ("Update the Picfort server").

## Map

- MapLibre Android SDK 13.8.1, the `android-sdk-opengl` artifact (the plain one needs Vulkan), only in `:feature:map`.
- Start from Toad's `ForestMapView.kt` (lifecycle handling). It never calls `onDestroy` when the
  composable just leaves the screen: fix that here.
- Styles: `https://tiles.openfreemap.org/styles/positron` in light theme, `…/dark` in dark theme.
- Keep the attribution visible: "OpenFreeMap © OpenMapTiles Data from OpenStreetMap".
- MapLibre's HTTP client must never carry the Immich token or the Picfort key.
- Paparazzi can't render the map: keep it behind a slot and test the UI around it with a placeholder.

## Done when

- [x] Mockup approved by the owner (2026-12-22).
- [x] Unit tests: joining members with positions, age and "old" rule, selection.
- [x] Paparazzi: all pins, one selected, old position, nobody shares, offline, banner; light and dark.
- [x] Maestro on the test server: Wall → map icon → select a member → age shown.
- [x] APK size before and after is written here.
  Release: 6.9 MB before; 49.3 MB with MapLibre for four processor types; **26.4 MB** with ARM only
  (`abiFilters`, release and benchmark builds).
- [x] `feature/map/AGENTS.md` and `app/AGENTS.md` updated; the Definition of Done in the root
  `AGENTS.md` is met.
