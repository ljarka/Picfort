# shared:setup — AGENTS.md

The one-page setup and the family's QR code as code for Android and iOS (T-169, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).
Used only by the two app shells: [`:app`](../../app/AGENTS.md), where the setup has always lived and which has the
screenshots, and [`:iosApp`](../../iosApp/AGENTS.md).

## Scope & Files (packages `…picfort.ui.init` and `…picfort.ui.join`)

| File | Purpose |
|---|---|
| `init/SetupUi.kt` | The page's state, `SetupStep`, `picfortSuggestion` (same host, port 5000), `joinedState` (an invite fills the page in) |
| `init/SetupViewModel.kt` | Immich → login → Picfort → the invite's other servers. `open`: Android extends it for Hilt |
| `init/SetupSystem.kt` | What each system does itself: the calls, keeping the login. Errors come back as words for the page |
| `init/SetupContent.kt` | `SetupPage` (wired to the view model) and `SetupContent` |
| `join/JoinLink.kt` | `picfort://join?server=&code=` and `PendingJoinLink`, one that opened the app |
| `join/JoinedFamily.kt` | What `POST /join` gets and answers ([ADR 0026](../../docs/decisions/0026-join-invites.md)) |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. A file here must not share its name with one in `:app`'s
  `ui/init` or `ui/join`: the packages are the same.
- `familyOnly` is the iPhone: the Picfort server is required, and the page sends people to an *Android* phone for the QR code.
- A server that answers with a problem of its own is saved and shown with its fix: "Try again" or "Continue anyway" (T-086).
- When the QR code's server doesn't answer, its one-time code is still good: "Try again" uses it without scanning. iOS needs
  this, because its question about the local network makes the first connection fail.
- The words for setup mistakes are `SetupHints.kt` in `:core:server`.
- Depends only on `:core:model`, `:core:ui` and `:core:server`.

## Verification

```bash
./gradlew :shared:setup:testDebugUnitTest :app:testDebugUnitTest :app:verifyPaparazziDebug
./gradlew :shared:setup:iosSimulatorArm64Test   # needs a Mac with Xcode
```
