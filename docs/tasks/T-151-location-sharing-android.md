# T-151 — Family map: the phone sends its position

**Status:** in-progress
**Component:** Android (new `:feature:map`, `:core:model`, `:app` worker, manifest and Settings)
**Depends on:** T-150
**Decisions:** [ADR 0027](../decisions/0027-family-map.md)

## Goal

Each phone sends its position about every 15 minutes, unless its owner turns that off.

## Design

- Scaffold with `./scripts/new-feature.sh map` (skill `picfort-new-feature-module`). This task adds
  the sending part; the screen is T-152.
- `LocationReporter` in `:feature:map` implements `NotificationChecker` (`@IntoSet`).
- **Runs last:** the checkers are an unordered `Set`. Add `val runsLast: Boolean get() = false` to
  `NotificationChecker`, and sort by it in `runNotificationCheckers`. Update the interface's KDoc: it
  now covers background work other than notifications.
- **Position:** `LocationManagerCompat.getCurrentLocation`, fused provider on Android 12+, otherwise
  network, then GPS; 30 s limit in total. If there is no fix, use the last known one when it is
  younger than 15 min, otherwise send nothing. `recorded_at` is the time of the fix, not of sending.
- **`isEnabled()`:** server set up, signed in, and either sharing on with location allowed
  all the time, or a delete still waiting (below). With "while using the app" only, `MainActivity` sends
  instead, about every 15 min while Picfort is on screen (`LocationSharing.shareWhileOpen`).

### Switch and permissions

- Settings → new "Location" section: "Share my location", on by default, saved on the phone per
  Immich user. `:app` reaches it through a `LocationSharing` contract in `:core:model`.
- Manifest: `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`.
- Ask in two steps, as Android requires: location while using the app first, then (Android 10+) a
  short explanation and "Allow all the time"; on Android 11+ that choice is on a system settings page.
- Approximate location is accepted. The section shows the real state: sharing, "Only while Picfort is
  open", or "No permission", with a button to fix it.
- Don't ask at app start: ask from this section, and from the map (T-152).
- Call `NotificationPollTrigger.refresh()` after a change of the switch or of the permission.

### Turning off

- Send `DELETE /locations/me` at once. When offline, remember it and retry from the worker until it
  succeeds; nothing is sent in the meantime.
- Signing out also deletes the position (best effort, before the token is cleared).

### Privacy

No coordinates in logs or crash reports; log only "sent", "no fix", "failed".

## Done when

- [x] Unit tests: `runsLast` order, one failing checker doesn't stop the others, time limit, last-known
  fallback, `isEnabled` cases, delete waiting while offline.
- [x] Paparazzi: the "Location" section in each state.
- [x] Emulator, test server only: mock position → row in `GET /locations`; switch off → row gone
  (`maestro/location-sharing.yaml`).
- [x] With notifications off and sharing on, the job still runs.
- [ ] Real phone, Picfort closed: a new position arrives within about 30 min.
- [x] `feature/map/AGENTS.md`, `core/model/AGENTS.md`, the module maps and the boundary script's module
  list updated; the Definition of Done in the root `AGENTS.md` is met.
