# feature:map — AGENTS.md

Family map ([ADR 0027](../../docs/decisions/0027-family-map.md)): where each member is now. The phone
sends its position (T-151); the map shows everyone's (T-152).

## Scope & Files (`ui/map/`)

| File | Purpose |
|---|---|
| `FamilyMapScreen.kt` | `FamilyMapScreen(onBack, onSetUpServer)`, `FamilyMapTopBarAction` (Wall's top bar); people row, notices, selected card, "Find things" (Google Find Hub). The map is a slot: Paparazzi can't draw it |
| `FamilyMapViewModel.kt`, `FamilyMapModel.kt` | Refresh every 60 s while visible, own position sent on open, selection; ages, "old" after 1 h, camera bounds, accuracy circle |
| `FamilyMapView.kt` | MapLibre view: OpenFreeMap positron/dark, pins as a `SymbolLayer`, empty background and a retry when tiles fail |
| `MemberPin.kt` | Draws a pin (picture, ring, age) to a bitmap |
| `LocationReporter.kt` | Sends my position (`NotificationChecker` with `runsLast`, in the shared 15-min job) and deletes it when sharing stops; implements `LocationSharing` |
| `PhoneLocation.kt` | Android `LocationManager` (no Play services): `findFix` asks fused → network → GPS, 30 s in total, then a last known position younger than 15 min; `LocationAccess` (none / while in use / always) |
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
- Only `:core:*` dependencies, never another feature.

## Verification

```bash
./gradlew :feature:map:testDebugUnitTest
./gradlew :feature:map:verifyPaparazziDebug
./scripts/maestro-smoke.sh maestro/location-sharing.yaml   # permission steps, position on the test server, switch off
./scripts/maestro-smoke.sh maestro/family-map.yaml         # Wall → map → a member's age → everyone
```
