# feature:map — AGENTS.md

Family map ([ADR 0027](../../docs/decisions/0027-family-map.md)): where each member is now. The phone
sends its position (T-151); the map shows everyone's (T-152) and the family's notes: Wall posts with a place (T-154), and my best Immich photos (T-153).

## Scope & Files (`ui/map/`)

| File | Purpose |
|---|---|
| `FamilyMapScreen.kt` | `FamilyMapScreen(onBack, onSetUpServer, noteId, onOpenOnWall, onOpenPhoto, onLinkMember, noteSheet)`, `FamilyMapTopBarAction` (Wall's top bar); full-width glass top panel (top bar + people row) over a full-bleed map, notices below it, filters ("Photos", "Notes") bottom left, selected card, icon-only actions bottom right ("My location", "Add note", "Find things" = Google Find Hub; hidden over a card). The map is a slot: Paparazzi can't draw it |
| `FamilyMapViewModel.kt`, `FamilyMapModel.kt` | Refresh every 60 s while visible, own position sent on open, selection; ages, "old" after 1 h, camera bounds, accuracy circle |
| `FamilyMapView.kt` | MapLibre view: OpenFreeMap positron/dark, pins as a `SymbolLayer`, empty background and a retry when tiles fail |
| `MemberPin.kt` | Draws a member's pin (picture, ring, age) and a note's marker (photo or text with an author avatar badge, or pile with a count) to bitmaps; `hitsPin` |
| `PhotoLayer.kt` | Best photos: clustered source, thumbnails of what is on screen (at most 300 kept), taps |
| `MapPreferences.kt` | "Notes" (on) and "Photos" (off) switches, on this phone |
| `LocationReporter.kt` | Sends my position (`NotificationChecker` with `runsLast`, in the shared 15-min job) and deletes it when sharing stops; implements `LocationSharing` |
| `PhoneLocation.kt` | `HereNow` = `CurrentLocation` for places on posts (last known only under 2 min); Android `LocationManager` (no Play services): `findFix` asks fused → network → GPS, 30 s in total, then a last known position younger than 15 min; `LocationAccess` (none / while in use / always) |
| `LocationsApi.kt` | `GET /locations`, `PUT` / `DELETE /locations/me` on the Picfort server |
| `LocationSharingStore.kt` | "Share my location" (on by default) and "delete still waiting", per Immich user, on this phone |
| `LocationSharingUi.kt` | Settings → "Location" section, two-step permission request with an explanation |
| `MapModule.kt` | Hilt: one `LocationReporter` per process, bound as checker and as `LocationSharing` |

## Rules

- **Never log coordinates**, also not in exceptions. The reporter logs "sent", "no fix", "deleted", "failed: <class>".
- MapLibre: the `-opengl` artifact (the plain one needs Vulkan), its own HTTP client (never our token or key),
  request logs off (tile addresses tell the place).
- Nobody is asked for the permission at app start: only from Settings (and the map, T-152).
- With "while using the app" the background job doesn't run for the position; `:app` calls `shareWhileOpen()`.
- Turning off deletes on the server at once; offline, the job retries and sends nothing meanwhile.
- `Mutex` in the reporter: a position being sent must never land after the delete.
- Notes: a clustered source below the people, the selected one above them. Marker images are drawn when MapLibre
  asks (`onStyleImageMissing`), so only visible photos load. A loaded photo gets a new image name: a replaced
  image isn't always drawn again. Notes within 20 m open together ("1 of 3 here").
- A server too old for places gives `notes == null`: no "Notes" and no "Add note".
- Photos come from `MapPhotos` (`:feature:timeline`), only while the switch is on, once per visit. Only the
  user's own: Immich tags belong to one user. With photos on, the row also shows members added by hand; a
  selected one filters by their linked Immich person. A loaded thumbnail changes the layer's `iconImage` rule,
  not the source: with 20 000 photos clustering again would be slow.
- "My location" (`FamilyMapViewModel.locate`) uses `CurrentLocation`: works without sharing, asks only for "while using", and
  the position (`here`, a dot refreshed every minute) stays on this phone.
- Controls over the map (the top panel, filters and action buttons) are Haze glass; it samples the map only because `FamilyMapView` uses `textureMode`.
- `FamilyMapView` saves the camera with its padding (without it the map comes back shifted).
- Only `:core:*` dependencies, never another feature.

## Verification

```bash
./gradlew :feature:map:testDebugUnitTest
./gradlew :feature:map:verifyPaparazziDebug
./scripts/maestro-smoke.sh maestro/location-sharing.yaml   # permission steps, position on the test server, switch off
./scripts/maestro-smoke.sh maestro/family-map.yaml         # Wall → map → a member's age → everyone
./scripts/maestro-smoke.sh maestro/map-notes.yaml          # places on posts, notes
./scripts/maestro-smoke.sh maestro/map-photos.yaml         # best photos, by person
```
