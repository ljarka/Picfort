# T-156 — Shared core modules for Android and iOS (iPhone pilot, step 1)

**Status:** done (1ebf6c6)
**Component:** Android build (`build-logic`, `:core:model`, `:core:ui`, new `:core:server`, `:core:network`), CI
**Depends on:** —
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md) (proposed)

## Goal

The core code School needs also compiles for iOS, and nobody using the Android app can tell.

## Before you start

- Work on the branch `kmp-pilot`. It reaches `main` only after the decision in T-158.
- Most of the diff is moved files (`git mv`), so the change-scope guard will fail. Ask the owner
  before using `ALLOW_LARGE_AGENT_DIFF=1`.
- These versions worked together in the prototype; don't bump anything else here: Kotlin 2.5.0, AGP
  9.5.3, Compose Multiplatform 1.13.0, Coil 3.7.0, Paparazzi 2.0.0-alpha05.1, Xcode 27.3.

## Design

### Build

- New convention plugin `picfort.kmp.library` in `build-logic`: `com.android.kotlin.multiplatform.library`
  with the same SDK levels and JVM 11 as `picfort.android.library`, `iosArm64()`, `iosSimulatorArm64()`,
  `withHostTest { }`.
- The plugin also applies `com.android.lint` and registers two aliases: `testDebugUnitTest` for
  `testAndroidHostTest`, `lintDebug` for `lintAndroidMain`. KMP modules have neither task, so without the
  aliases their tests and lint drop out of CI without an error.
- CI: add `testDebugUnitTest` to the Gradle step. Today it runs only `verifyPaparazziDebug`, so the tests of
  `:core:model` and `:core:network` never run there. This line can go to `main` on its own.

### `:core:model`

- `commonMain`, only what School needs: `FamilyMember`, `BirthDate`, `FamilyMemberProvider`,
  `SchoolMembership`, `AssistantProviders`, `ShoppingList`, `Polling`. The rest moves to `androidMain` as it is.
- `BirthDate`: `formatDisplay` becomes an extension function in `androidMain` (it needs month names);
  its three callers in `:feature:family` add an import. `toIsoString` uses `padStart`.
- `Polling`: `TimeSource.Monotonic` instead of `System.nanoTime()`.

### `:core:ui`

- All code to `commonMain`. Changes: `.mod()` instead of `Math.floorMod` (`MemberAvatar`, `Accent`),
  `LocalPlatformContext` (`PhotoBackdrop`), and an `expect fun wallpaperColorScheme(dark)` in `Theme`
  (Material You on Android 12+, null on iOS).
- Drawables stay Android resources in `src/androidMain/res` (`androidResources { enable = true }`); other
  modules keep using `R`. Drop the Paparazzi plugin: the module has no screenshots.

### `:core:server` (new)

```kotlin
/** The Picfort server, without saying how it is called (OkHttp on Android, Ktor on iOS). */
interface PicfortServer {
    val isConfigured: Boolean

    /** The full address of a path the server returned (a photo); null without a server. */
    fun resolve(path: String): String?
    suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply
}
```

- `ServerRequest(method, path: List<String>, query, json: String?)` and `ServerReply(code, body, etag)`.
- `PicfortServerException` moves here and keeps its package, so the files using it don't change.
- `:core:network` gets it with `api`. `PicfortServerClient` implements `PicfortServer` on top of its
  `execute(Request)`, which stays for the other features.

### Scripts

`check-modular-boundaries.sh`: know `core/server` and `shared/*`. A `:shared:*` module depends only on
`:core:model`, `:core:ui` and `:core:server`; a feature only on its own `:shared:<name>`.
`check-agent-change-scope.sh`: count `shared/<name>` as a module.

## Done when

- [x] `compileKotlinIosSimulatorArm64` is green for the three core modules.
- [x] `verifyPaparazziDebug` is green and no PNG changed.
- [x] `testDebugUnitTest` runs `PollingTest` and `JustifiedLayoutTest`; a deliberately broken assertion fails it.
- [x] `lintDebug` runs `lintAndroidMain` in `:core:model`, `:core:ui` and `:core:server`.
- [x] `:app` still resolves Compose 1.13.1, Material 3 1.5.0 and Lifecycle 2.11.0.
- [x] Written here, before and after: release APK size, time of a clean `verifyPaparazziDebug assembleDebug`.
- [x] `AGENTS.md` of every touched module and the root module map updated; the Definition of Done is met.

## As built (2026-12-23)

| | Before (651e795) | After |
|---|---|---|
| Release APK | 26,495,129 B | 26,478,745 B |
| Clean `verifyPaparazziDebug assembleDebug` | 89 s | 81 s |
| Tests run by `testDebugUnitTest` | 756 | 762 |

One measurement each on the same Mac, in fresh copies without the build cache. In the release APK only the
compiled code differs (`classes.dex` and the baseline profile made from it); every other file is identical.

Different from the design:

- `PicfortServerClient.execute` also returns `ServerReply`; the nested `Reply` with the same fields is gone.
- `:core:ui` needs only the Compose Multiplatform libraries, not the `org.jetbrains.compose` Gradle plugin.
- `release.yml` runs `testDebugUnitTest` too: `JustifiedLayoutTest` used to run there through Paparazzi.
- `core/server/src/` joined CODEOWNERS and the guard's critical paths, which covered
  `PicfortServerException` in its old place.
- Dropped as unused: serialization in `:core:model`, UI tooling in `:core:ui`.

Checked on an emulator with the test server: `smoke.yaml` on the debug build; on the release build the wall,
the timeline and "Colors from wallpaper" on and off.

**Not checked: CI on Linux**, where the iOS targets are declared too. On a Mac the Android checks start no
iOS compile task, and the shared modules' tests and lint download no iOS toolchain.
