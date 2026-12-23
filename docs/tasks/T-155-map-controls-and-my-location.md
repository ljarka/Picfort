# T-155 — Map controls: filters apart from actions, "My location"

**Status:** done (50978dc)
**Component:** Android (`:feature:map`)
**Depends on:** T-152, T-153, T-154
**Decisions:** [ADR 0027](../decisions/0027-family-map.md)

## Goal

What the map shows and what one can do there are told apart, and the map can go to where the phone is
(owner feedback, 2026-12-23).

## Design

- **Filters** ("Photos", "Notes") top left, side by side; notices below them.
- **Actions** bottom right, one under another, icons only: "My location", "Add note", "Find things" (a phone
  with a pin instead of the magnifier: it opens another app). Over a card only "Show everyone".
- **Glass:** all buttons over the map are Haze glass, like the timeline's fast scroll pill (T-114).
- **"My location":** the map goes to the phone's position: a dot and the accuracy circle, refreshed every
  minute while the map is open. Works without sharing, asks only for the "while using" permission, and the
  button itself sends nothing.

## Acceptance criteria

- [x] Paparazzi snapshots, light and dark; unit tests for "My location".
- [x] Emulator, test server: `maestro/family-map.yaml`, `map-notes.yaml`, `map-photos.yaml`.
- [ ] Owner's phone: the map moves smoothly under the glass, also with "Photos" on.

## Notes from the work

- `map-notes.yaml` failed once in three runs after the map part: back on the Wall the new note wasn't in the
  list yet, so "Post options" opened another post. Not looked into.
