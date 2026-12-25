# T-167 — The Wall in shared code

**Status:** in-progress (the code is ready; left: the emulator)
**Component:** Android (new `:shared:wall`, `:feature:wall`, `:core:server`, `:core:network`, `:core:ui`)
**Depends on:** T-162 (a photo form in the server contract), T-156
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The Family Wall on Android runs from code that also compiles for iOS. Nothing visible changes.

## Design

| `:shared:wall` (Android + iOS) | `:feature:wall` (Android) |
|---|---|
| `WallApi`, `WallRepository`, the view model, the feed, cards, comments, reactions, links, today panel, the form | Hilt, reading and shrinking a chosen photo, the camera and picker, pictures from the keyboard, places and notes on the map, notifications, Gemini, the screenshots |

- **A photo is an address** (`String`) until the post is sent. `WallPhotos.read` turns it into what goes to the server:
  each system shrinks photos in its own way.
- **The server contract** (`PhotoForm`) can go without a photo, because a post can be only text, and can carry a GIF as it is.
- **`ComposePhoto`** is the form's way to a photo; each system has its own camera and picker.
- **What an iPhone doesn't have** is a null callback, and then its button isn't there: adding a place, opening the map.
- **Dates** in the today panel are `kotlinx-datetime`; "2 hours ago" and the panel's date come from the system.

## Done when

- [x] The Wall's screenshots pass without re-recording.
- [x] The moved tests pass with only imports, dates and constructors changed.
- [x] New in `commonTest`: method, path and body of the `WallApi` calls; what the place chip says.
- [ ] The same tests green on iOS (`iphone.yml`).
- [ ] Emulator, test server only: `maestro/wall-reactions.yaml`, `wall-comments.yaml`, `wall-links.yaml`, `map-notes.yaml`;
      a post with a photo from the camera, one from the picker and a GIF from the keyboard.
- [x] `AGENTS.md` of the touched modules and the root module map updated; the Definition of Done is met.
