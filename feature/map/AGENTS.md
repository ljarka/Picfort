# feature:map — AGENTS.md

Family map ([ADR 0027](../../docs/decisions/0027-family-map.md)): where each member is now. So far the
sending part (T-151); the screen is T-152.

## Scope & Files (`ui/map/`)

| File | Purpose |
|---|---|
| `LocationReporter.kt` | Sends my position (`NotificationChecker` with `runsLast`, in the shared 15-min job) and deletes it when sharing stops; implements `LocationSharing` |
| `PhoneLocation.kt` | Android `LocationManager` (no Play services): `findFix` asks fused → network → GPS, 30 s in total, then a last known position younger than 15 min; `LocationAccess` (none / while in use / always) |
| `LocationsApi.kt` | `PUT` / `DELETE /locations/me` on the Picfort server |
| `LocationSharingStore.kt` | "Share my location" (on by default) and "delete still waiting", per Immich user, on this phone |
| `LocationSharingUi.kt` | Settings → "Location" section, two-step permission request with an explanation |
| `MapModule.kt` | Hilt: one `LocationReporter` per process, bound as checker and as `LocationSharing` |

## Rules

- **Never log coordinates**, also not in exceptions. The reporter logs "sent", "no fix", "deleted", "failed: <class>".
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
```
