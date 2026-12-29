# iosApp

The iPhone app: the counterpart of `:app`, over the modules shared with Android. So far with
setup, the Wall, Shopping, Events, School and Family (T-158, T-161, T-163, T-166, T-168, T-170, [ADR 0028](../docs/decisions/0028-iphone-shared-kotlin.md)).

One folder is two things: the Gradle module `:iosApp` (the Kotlin framework `PicfortKit`) and the Xcode
project that builds, links and signs it.

## Files

| File | Purpose |
|---|---|
| `Picfort/PicfortApp.swift` | All the Swift there is: shows `picfortViewController()`, starts `listenToNotifications()` and `registerBackgroundRefresh()`, passes a `picfort://` link to `openLink()` |
| `src/iosMain/…/ios/PicfortApp.kt` | The setup page or the four tabs (`Session`: the objects of whoever is signed in); Family over them, from the gear, School's "+", a birthday or the Wall; an event opened on the Wall |
| `…/SetupScreen.kt`, `IosSetup.kt` | The setup page of [`:shared:setup`](../shared/setup/AGENTS.md); signs in to Immich, checks Picfort with that login, redeems an invite |
| `…/QrScanner.kt` | The family's QR code (ADR 0026): AVFoundation's camera over the page, portrait only |
| `…/Connection.kt`, `Keychain.kt` | Who is signed in: token and key in the Keychain, the rest in `NSUserDefaults` |
| `…/IosFamily.kt`, `ImmichUsers.kt` | `FamilyMemberProvider`: `FamilyRepository` of `:shared:family` with the people from Immich |
| `…/ImmichPeople.kt` | Faces for the family: the people in my Immich photos, one face as a square JPEG |
| `…/SavedFamily.kt` | `FamilyOfflineCopy` and Immich's users on disk (`family.json`) for a start without a connection, for this server and user |
| `…/MemberPhotos.kt` | Coil with the login, its own folder in Caches |
| `…/GifDecoder.kt` | Moving GIFs for Coil, read by Skia's `Codec`; they move only while drawn and stand still with "Reduce Motion" |
| `…/Notifications.kt`, `BackgroundRefresh.kt` | The tap on a notification (opens its event, list or post) and "Snooze 1h"; Wall news and reminders when iOS wakes the app (T-174). Both start before launch ends: later, iOS drops the tap and refuses the task |
| `Config.xcconfig` | All build settings (iOS 18+, iPhone only). `project.pbxproj` only points to it |
| `Picfort/Info.plist` | 120 Hz, the local network question, the camera (receipts, the Wall, the QR code), the background refresh, `picfort://` links, plain http |

## Rules

- Depends only on `:core:model`, `:core:ui`, `:core:server` and `:shared:*`; no `java.*`, no Hilt. Objects are made by hand.
- The password is used once and never saved. Token and key never go to logs or `toString()`.
- Photo addresses come from the servers' answers: only `photosHttpClient` (`:core:server`) may load them. It decides who gets
  the token and the key.
- Immich's people come from the sync stream, not `GET /api/users`: only the stream says that nobody picked a color, and
  then both phones must hand out the same one (`mergeFamilyUsers`).
- After signing out only the two addresses stay, for the setup page. Signing out deletes the saved family, shopping lists, school timetable, cached photos, post photos and every notification, planned or shown.
- **Plain http is allowed twice**: iOS reads `Info.plist`, our code asks `isLocalNetworkHost` (`:core:server`).
  Change both together. iOS can't write "172.16–31" or "any name without a dot" there; `NSAllowsLocalNetworking` covers them.
- The Keychain outlives a deleted app: `Connection.load()` clears what an earlier install left.
- `flingSheetsClosed()` works around a bug of Compose 1.13.0; delete it with 1.14.
- iOS asks about the local network once, at the first request to a home server, and without a yes every request there
  fails: the page says where the switch is in Settings, and "Try again" is always there. The simulator never asks.

## On a real iPhone

Put your team in `iosApp/Local.xcconfig` (git ignores it): `DEVELOPMENT_TEAM = …`. Then open `Picfort.xcodeproj`
in Xcode, choose the iPhone and run. With a free Apple ID the app stops opening after 7 days, and a phone takes at most three such apps ("maximum number of installed apps").
Judge speed only on a Release build: Kotlin's Debug code is much slower. A background refresh by hand: pause in Xcode, then
`e -l objc -- (void)[[BGTaskScheduler sharedScheduler] _simulateLaunchForTaskWithIdentifier:@"com.github.ljarka.picfort.refresh"]`.

Nothing can type on a real iPhone from the Mac (Maestro drives only the simulator), so the setup page can come filled in.
Test account only; then tap "Connect":

```bash
set -a; source ~/.config/picfort/test.env; set +a
for v in IMMICH_URL IMMICH_EMAIL IMMICH_PASSWORD; do export "DEVICECTL_CHILD_PICFORT_TEST_$v=$(printenv PICFORT_TEST_$v)"; done
export DEVICECTL_CHILD_PICFORT_TEST_SERVER_URL=http://<this Mac>:5051
xcrun devicectl device process launch --device <iPhone id> --terminate-existing com.github.ljarka.picfort
```

## Verification

Needs a Mac with Xcode. GitHub's `iphone.yml` runs the first two commands; Maestro only runs here. Test server only.

```bash
./gradlew :iosApp:iosSimulatorArm64Test :core:server:iosSimulatorArm64Test :shared:school:iosSimulatorArm64Test \
  :shared:events:iosSimulatorArm64Test :shared:family:iosSimulatorArm64Test :shared:shopping:iosSimulatorArm64Test \
  :shared:wall:iosSimulatorArm64Test :shared:setup:iosSimulatorArm64Test :core:ui:iosSimulatorArm64Test
xcodebuild -project iosApp/Picfort.xcodeproj -scheme Picfort -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath iosApp/build/xcode build
xcrun simctl install booted iosApp/build/xcode/Build/Products/Debug-iphonesimulator/Picfort.app
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/setup.yaml           # signs out first
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/school.yaml          # signs in when needed
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/events.yaml
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/event-reminders.yaml # new install: iOS asks once; also shopping-reminders.yaml
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/shopping.yaml
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/family.yaml
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/wall.yaml
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/school-offline.yaml  # test server stopped, see the file
DEVICE=<simulator id> ./scripts/maestro-smoke.sh maestro/ios/shopping-offline.yaml  # the same, after shopping.yaml
```
