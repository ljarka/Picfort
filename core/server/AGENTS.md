# :core:server

The Picfort server as code shared with iOS sees it: a contract, no network code ([ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).

## Scope
- `PicfortServer` (`com.github.ljarka.picfort.core.server`): `isConfigured`, `resolve(path)` (a photo's full address),
  `call(ServerRequest) { what a 404 means }` → `ServerReply`.
- `PicfortServerException`: why a call failed, as the UI tells it. It moved here from `:core:network` and
  keeps its old package (`…core.network`), so its users didn't change.
- Implementations: `PicfortServerClient` in `:core:network` (Android, OkHttp); iOS gets one in T-158 (Ktor).
  They add the Immich token and the Picfort key; shared code never sees either.

## Rules
- No dependencies on other modules, no `java.*` or `android.*`.
- Shared code calls the server only through `PicfortServer`. Android-only features keep `PicfortServerClient`.

## Verification
```bash
./gradlew :core:server:compileKotlinIosSimulatorArm64   # needs a Mac
./gradlew :core:network:testDebugUnitTest               # the Android side: PicfortServerClientTest
```
