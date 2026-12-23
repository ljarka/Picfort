# T-158 — School on an iPhone, and the decision (iPhone pilot, step 3)

**Status:** in-progress
**Component:** iOS (new `iosApp/`, `iosMain` in `:core:server` and `:shared:school`)
**Depends on:** T-157 (same branch, `kmp-pilot`)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md) (proposed)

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

## Owner steps

1. An iPhone with a cable, on the home network, and an Apple ID signed in to Xcode. A free account is
   enough; the app stops opening after 7 days.
2. Use School for a few minutes and answer: do scrolling, swiping between days, typing and the time picker
   feel right? Does anything look out of place on an iPhone?

## Done when

- [ ] Simulator and a real iPhone, **test server only**: sign in, see the timetable, add, edit and delete a
  lesson, swipe between days, copy a day.
- [ ] Airplane mode shows the offline banner and the last timetable.
- [ ] Dark mode, larger text and a row read by VoiceOver checked.
- [ ] No token, key or password in logs.
- [ ] The owner's answers and decision are written here.

**If yes:** ADR 0028 → accepted; change the non-goal in `specs/mission.md` and the KMP note in
`specs/tech-stack.md`; merge `kmp-pilot`; add a macOS CI job that compiles the iOS code; write the next tasks
(Events, Shopping, Family, then the Wall, which needs GIFs and photo upload) and the ADRs on
notifications and installing.

**If no:** ADR 0028 → rejected, with the reason; delete the branch. The fallback is a SwiftUI app for the
same five features.
