# :core:server

The Picfort server as code shared with iOS sees it: a contract, and the client behind it on iOS ([ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).

## Scope
- `PicfortServer` (`com.github.ljarka.picfort.core.server`): `isConfigured`, `resolve(path)` (a photo's full address),
  `call(ServerRequest) { what a 404 means }` → `ServerReply`. A request carries JSON or a `PhotoForm` (multipart, its photo a JPEG, a GIF or none), and
  `ifNoneMatch` for a 304 when nothing changed.
- `PicfortServerException`: why a call failed, as the UI tells it. It moved here from `:core:network` and
  keeps its old package (`…core.network`), so its users didn't change.
- Implementations: `PicfortServerClient` in `:core:network` (Android, OkHttp) and `KtorPicfortServer` in `iosMain` (Ktor).
  They add the Immich token and the Picfort key; shared code never sees either.
- `LocalNetwork.kt` (package `…core.network`, both systems): plain http only on the local network
  (`isLocalNetworkHost`, `cleartextNotAllowedMessage`), `defaultSchemeFor` an address typed without one.
- `SetupHints.kt` (package `…core.network`, both systems): setup mistakes and their fixes (T-086) and `ServerCheck`, what checking a
  Picfort server says: `picfortUnreachableMessage`, `notPicfortMessage` (AirPlay on :5000, Immich's port), `picfortImmichProblem`
  (the server's `/status` "immich"), `picfortWallProblem`, `immichUnreachableMessage`, `notImmichMessage` (`Server: picfort`).
- iOS (`CheckPicfortServer.kt`): `/status`, then the Wall with my login; Android's is `PicfortServerCheck` in `:feature:frame`.
- iOS (`ServerHttp.kt`): `serverHttpClient()` (no redirects, no cookies, nothing cached on disk, 15 s, the plain http rule) and
  `serverUrl()`, a typed address checked.
- iOS (`ServerPhotos.kt`): `photosHttpClient()` for photos: the token only to the Immich and the Picfort address, the key only to
  Picfort, nothing to any other host (T-161, `ServerPhotosTest`).

## Rules
- No dependencies on other modules, no `java.*` or `android.*`.
- **Two clients, one behavior.** `KtorPicfortServer` repeats the requests and error mapping of `PicfortServerClient`:
  change both together.
- Shared code calls the server only through `PicfortServer`. Android-only features keep `PicfortServerClient`.

## Verification
```bash
./gradlew :core:server:iosSimulatorArm64Test   # needs a Mac: KtorPicfortServerTest, CheckPicfortServerTest, ServerUrlTest, LocalNetworkTest, SetupHintsTest
./gradlew :core:server:testDebugUnitTest :core:network:testDebugUnitTest   # Android: LocalNetworkTest, SetupHintsTest, PicfortServerClientTest
```
