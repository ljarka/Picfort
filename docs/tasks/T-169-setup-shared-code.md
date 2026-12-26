# T-169 — The setup page in shared code

**Status:** in-progress (the code is ready; left: the emulator)
**Component:** Android (new `:shared:setup`, `:app`, `:core:server`, `:core:network`, `:feature:frame`)
**Depends on:** T-058, T-148
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md), [ADR 0026](../decisions/0026-join-invites.md)

## Goal

Android's first screen runs from code that also compiles for iOS. It looks the same.

## Design

| `:shared:setup` (Android + iOS) | `:app` (Android) |
|---|---|
| The page, its state and view model, the join link, what `/join` gets and answers | Hilt, `AndroidSetup` (OkHttp, Retrofit, the stores), the Google code scanner, Settings → Servers, the screenshots |

- **The setup belongs to no feature**, so `:app` uses the shared module directly. That is the one exception to "a
  `:shared:<name>` is used only by its feature".
- **`SetupSystem`** is what each system does itself. It answers with words for the page or null, so the order of the steps
  and where an error goes are written and tested once.
- **`SetupHints`** (T-086) moved to `:core:server` with `ServerCheck`, the three things a check can say.
- **One thing is new on Android too:** when the QR code's server doesn't answer, "Try again" appears under the message. The
  one-time code wasn't used, so nobody has to scan it again. An answer that isn't Picfort's no longer crashes the app.

## Done when

- [x] The setup and server screenshots pass without re-recording.
- [x] New in `commonTest`: the order of the steps, where errors go, joining, trying again, the link.
- [ ] The same tests green on iOS (`iphone.yml`).
- [ ] Emulator, test server only: `maestro/setup-errors.yaml`, `maestro/join-family.yaml`, `maestro/smoke.yaml`.
- [x] `AGENTS.md` of the touched modules and the root module map updated.
