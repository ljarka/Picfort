# T-158 — School on an iPhone, and the decision (iPhone pilot, step 3)

**Status:** done (4b85222)
**Component:** iOS (new `iosApp/`, `iosMain` in `:core:server` and `:shared:school`)
**Depends on:** T-157 (same branch, `kmp-pilot`)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The owner uses School on a real iPhone against the test server, then decides whether Picfort goes to iOS.

## Design

- **`iosApp/`:** an Xcode project with a thin SwiftUI shell around `ComposeUIViewController`. Gradle's
  `embedAndSignAppleFrameworkForXcode` runs as a build phase.
- **`Info.plist`:** `CADisableMinimumFrameDurationOnPhone` (Compose checks it at start),
  `NSAllowsLocalNetworking` and `NSLocalNetworkUsageDescription`. Check on the phone that
  `http://192.168.…` works with them.
- **`KtorPicfortServer`** in `:core:server` (Ktor 3.6.3, Darwin engine): the Immich token, `X-Picfort-Key` and
  the same error mapping as `PicfortServerClient`. Plain http only on the local network: move
  `isLocalNetworkHost` and `defaultSchemeFor` to common code.
- **Connect screen**, for the pilot only, a plain form without a mockup: Immich address, email, password,
  Picfort address, optional key. Signs in with `POST /api/auth/login`. The token and the key go to the
  Keychain; the password is never saved.
- **Children:** names and colors from `GET /school`, no photos (there is no `FamilyMemberProvider` on iOS
  yet). "+" says that children are added in the Android app.
- **Offline copy:** a file, with the same server and user check as on Android.
- **The rest School needs from iOS** (the full list is in [`shared/school/AGENTS.md`](../../shared/school/AGENTS.md)):
  `SelectedChild`, the 12/24-hour setting, and `tick()` and `keepFresh()` running while the tab is visible.

Out of scope: other tabs, notifications, App Store, TestFlight.

## As built

- `iosApp/` is one folder with the Xcode project and the Gradle module `:iosApp`, which makes its framework
  ([`iosApp/AGENTS.md`](../../iosApp/AGENTS.md)).
- **Connect form:** checks both addresses, signs in to Immich, then asks Picfort for `/school`, so a wrong
  password and a wrong key get different messages. Trying again doesn't sign in twice.
- **`Info.plist`:** `NSAllowsLocalNetworking` was not enough. Six domains and Tailscale's `100.64.0.0/10` have
  their own exceptions. 17 addresses tried on the simulator: iOS and Android's rule agree on all of them.
- **The rule for plain http** moved to `:core:server`, for both systems.

| Checked on the simulator, test server or a fake one | Result |
|---|---|
| `maestro/ios/school.yaml` from a new install: sign in, two children, restart, swipe, add, edit, copy, delete | passes |
| `maestro/ios/school-offline.yaml` with the test server stopped | passes |
| A lesson added on another phone | appears by itself within a minute |
| 114 requests through both server clients, Android's and the iPhone's | the same requests, answers and errors |
| Made-up password, token and key searched for in the app's logs and files | none found |
| Quick, slow and short swipes between days; closing a form by swiping it down or tapping outside | work, after the fix below |
| Dark mode, much larger text (`accessibility-large`), Polish and American phone, 12-hour clock | look right |
| Release build for a real iPhone, unsigned | builds, 42 MB |
| What VoiceOver gets to read | "Period 1, 8:00 to 8:45, Maths, room 12"; days and times come twice: "Wednesday, today, Wed", "Start, 8:00, 8:00" |

Found and fixed: a quick swipe down didn't close a form (a Compose 1.13.0 bug on iOS, `flingSheetsClosed()`);
"Timetable from 21 Dec" had an English month on a Polish phone.

On a real iPhone (iOS 27.2.1; the simulator here is iOS 26.5) the signed Release build signs in and shows the
timetable from `http://192.168.…`. That needed the switch in Settings → Privacy & Security → Local Network:
until then the form said "Can't reach the Picfort server", and it now names that place. With the test server
stopped, the offline banner and the last timetable are there. An update keeps the login; no crash.

Only in the pilot: children have initials instead of photos, and the add button sits higher than it should,
because it leaves room for a tab bar that isn't there.

## Owner steps

1. An iPhone with a cable, on the home network, and an Apple ID signed in to Xcode. A free account is
   enough; the app stops opening after 7 days, and a phone takes at most three apps from such an account.
2. Sign in with the test account (`~/.config/picfort/test.env`); the Picfort address is this Mac's, port 5051.
   The Mac can start the app with the form filled in ([`iosApp/AGENTS.md`](../../iosApp/AGENTS.md)), so only
   Connect is left to tap. When iOS asks about devices on the network, allow it, then tap Connect again.
3. Use School for a few minutes and answer: do scrolling, swiping between days, typing and the time picker
   feel right? Does anything look out of place on an iPhone?
4. Turn on airplane mode and open Picfort again; turn on VoiceOver and listen to a lesson.

## Owner's answers

- After trying School on the iPhone (2026-12-23): "It works well."
- **Decision (2026-12-23): yes, Picfort goes to iOS.**
- Left for the next trial on the iPhone: saving a lesson (typing, the time picker), airplane mode, VoiceOver.

## Done when

- [ ] Simulator and a real iPhone, **test server only**: sign in, see the timetable, add, edit and delete a
  lesson, swipe between days, copy a day. *Simulator: done. iPhone: no lesson has been saved from it yet.*
- [ ] Airplane mode shows the offline banner and the last timetable. *With the server stopped: done on both.*
- [ ] Dark mode, larger text and a row read by VoiceOver checked. *Simulator: done, except listening to VoiceOver.*
- [x] No token, key or password in logs.
- [x] The owner's answers and decision are written here.

**If yes:** ADR 0028 → accepted; change the non-goal in `specs/mission.md` and the KMP note in
`specs/tech-stack.md`; merge `kmp-pilot`; add a macOS CI job that compiles the iOS code; write the next tasks
(Events, Shopping, Family, then the Wall, which needs GIFs and photo upload) and the ADRs on
notifications and installing.

*The owner said yes: the documents changed on 2026-12-23, the merge and the CI job are
[T-159](T-159-iphone-code-on-main.md), and the next features are in the [roadmap](../../specs/roadmap.md#4-picfort-on-iphone).*

**If no:** ADR 0028 → rejected, with the reason; delete the branch. The fallback is a SwiftUI app for the
same five features.
