# ADR 0028 — Picfort on iPhone: shared Kotlin code, starting with School

**Status:** accepted (by the owner after trying School on an iPhone, 2026-12-23)  
**Date:** 2026-12-23  
**Tasks:** T-156 (shared core), T-157 (School in shared code), T-158 (School on an iPhone, decision)

## Context

The mission says "Android only". The owner asked how Picfort would get to an iPhone: a new iOS app or
Kotlin Multiplatform (KMP). What the code says:

- About 53% of the app's 51,000 lines is Compose UI. Sharing only the logic would cover about 24%.
- Wall, Shopping, Events, School and Family are 18,500 lines and call the Picfort server almost only
  through `PicfortServerClient`. 67 commits changed them between 12 November and 23 December.
- Timeline, backup and map are the parts tied most closely to Android. Immich has its own iOS app
  with backup.

**Prototype** (2026-12-23, outside the repo; Kotlin 2.5.0, AGP 9.5.3, Compose Multiplatform 1.13.0):

- `:core:ui` compiled for iOS after small changes in 4 of its 10 files.
- School's UI needed 22 new or changed lines of 1,363, plus one file for day names and times.
- On Android its 15 screenshots came out **byte-identical** to the checked-in ones.
- School ran on the iPhone simulator with sample data; day names followed the phone's language.
- An Android build ran no iOS tasks.

The prototype left open: a real iPhone, the server connection, sign-in.

## Decision

1. **KMP with Compose Multiplatform**, for the five family features only. Photos, backup, map, frame and
   the school journal stay Android-only; on an iPhone, photos are the Immich app's job.
2. **Shared code gets its own modules**: `:shared:<name>` for a feature, plus `:core:model`, `:core:ui`
   and a new `:core:server`. `:feature:<name>` stays the Android module, with Hilt wiring, Android-only
   parts and Paparazzi. So Hilt, KSP and Paparazzi never have to work inside a KMP module.
3. **The server is a contract** (`PicfortServer`). Android keeps today's OkHttp client behind it; iOS
   gets a small Ktor one. The Android network code doesn't change. The price: two clients to keep alike.
4. **No DI framework in shared code**: plain constructors. Hilt creates the objects on Android; iOS
   creates its few by hand, in `:iosApp`: the counterpart of `:app`, one folder with the Xcode project.
5. **Pilot first**, on the branch `kmp-pilot`. `main` and the mission don't change until the owner decides.

## What the pilot showed

- **School works on iOS** against the test server: sign-in, two children, adding, editing, copying and
  deleting lessons, the offline copy, dark mode, large text, Polish and American settings.
- **On Android nothing visible changed:** no screenshot had to be recorded again.
- **The two server clients behave the same:** 114 requests to a fake server arrived identical, and the
  answers and errors were read the same way.
- **Shared: 2,900 lines of Kotlin**, 1,800 of them School. Only for iOS: 340 lines next to them and 500 in
  `:iosApp`, mostly signing in.
- **Compose has bugs on iOS that Android doesn't have.** One in this pilot: a quick swipe down didn't close
  a form (Compose 1.13.0). `:iosApp` works around it; 1.14.0-alpha01 has the fix.
- The release app takes 42 MB.
- CI runs on Linux and builds no iOS code; until it gets a Mac job, only a Mac catches what breaks there.
- **On a real iPhone** (iOS 27.2.1) it signs in, shows the timetable over plain http at home, and the last one
  without the server. The owner: "It works well." Not tried there: saving a lesson, VoiceOver.

## Libraries on iOS

| Today | On an iPhone |
|---|---|
| Compose, Material 3, Lifecycle, Coil, coroutines, serialization | Work (Compose in JetBrains' builds) |
| Haze (glass) | Works, refraction included. **Not over native views** (a map, a video): only the outline is left |
| OkHttp, Hilt | Android only, see 3 and 4 |
| `java.time` | `kotlinx-datetime`; day and month names come from each system |
| Coil GIF | No iOS version: animated memes on the Wall need our own decoder (`GifDecoder` in `:iosApp`, T-168) |
| WorkManager, AlarmManager | Local reminders work; "ask every 15 minutes" doesn't, iOS picks the time |
| ML Kit receipts, AppFunctions, Google code scanner | Android only; hidden on iOS at first |

## What it costs on Android

- **For the family: nothing visible.** The app still runs the Compose version from its own BOM.
- **In shared modules:** no `java.*`, `android.*`, Hilt or OkHttp in common code; one build variant and
  no `BuildConfig`. Code that needs them stays in `:feature:<name>`.
- **New Compose features** reach shared code with Compose Multiplatform, usually 1–3 months after
  Google's release. Today both are at 1.13 and Material 3 1.5.0.
- **Upgrades are tied together, in the whole project:** a new Kotlin waits until Compose Multiplatform,
  Haze, Coil and Ktor work with it.
- KMP modules have no `testDebugUnitTest` or `lintDebug`: without aliases, shared code silently leaves
  our checks (T-156).

## Rejected

- **A separate SwiftUI app:** no risk for Android, but every change is written, reviewed and tested
  twice. It is the fallback if the pilot fails.
- **KMP for logic, SwiftUI for screens:** still two UIs, and the UI is most of the code.
- **The whole app at once:** the Android-only parts are the largest and gain the least.
- **Turning `:feature:*` into KMP modules:** puts Hilt, KSP and Paparazzi at risk for no gain.

## Still open (each needs its own ADR)

- **Notifications:** real push goes through Apple (against "no cloud services"), and other families'
  servers would need a relay run by us, as ntfy does. Without it, news waits until iOS wakes the app.
- **Installing:** no signed file from GitHub as on Android. The Apple Developer Program costs $99 a
  year; TestFlight builds expire after 90 days. A free Apple ID is enough only for trying out: the app opens
  for 7 days, and a phone takes at most three such apps.
