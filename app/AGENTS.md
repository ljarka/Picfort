# app — AGENTS.md

Thin Android application shell, navigation root, and Hilt root assembler.

## Scope & Files

| File | Purpose |
|---|---|
| `MainActivity.kt`, `PicfortNavHost.kt` | Android activity, tab bar coordination, shared element transitions, root `NavHost` (`PicfortNavHost.kt`, T-110) |
| `AppNavigation.kt` | Navigation contracts and tab graph mapping (`Screen`, `TabGraph`, `Tab.graph`, `Tab.root`) |
| `PicfortApplication.kt` | Application class, Hilt AndroidApp entry, Coil image loader init (incl. GIF decoders, T-147), installs `CrashRecorder` first, starts crash upload / backup / reminders / shared notification poll schedulers |
| `notifications/*` | `NotificationPollWorker` + `NotificationPollScheduler` (`NotificationPollTrigger`): single 15-min WorkManager job running all `@IntoSet` `NotificationChecker`s in one JobScheduler session; `runsLast` ones after the rest; cancels legacy per-feature jobs |
| `crash/*` | `CrashRecorder` (uncaught exceptions + Android 11+ `ApplicationExitInfo` ANR/native, no messages), `CrashUploader`, `CrashUploadWorker` / `CrashUploadScheduler` (`POST /crashes`, T-116, ADR 0021) |
| `network/*` | OkHttp/Retrofit (`@Singleton` `Json`, explicit 15s/30s timeouts, T-110); `AuthInterceptor` (token for Immich and its home address), `PicfortAuthInterceptor` (token for `PICFORT_FAMILY_PATHS` = the server's `AUTH_PREFIXES`), `DebugLoggingInterceptor` (no bodies for uploads/downloads, `/locations`, `/wall` and Immich `/map`; nothing for Immich `reverse-geocode`: coordinates), `UploadTimeoutInterceptor` (5 min for `POST /api/assets` on a slow uplink, T-006) |
| `AppModule.kt` | Top-level Hilt module: binds cross-feature bridges (e.g. `ImmichUsersSync`) |
| `assistant/*` | `BasePicfortAppFunctionService` & `PicfortAssistantHandler`: Android 16+ Gemini AppFunctions (T-074) |
| `ui/shell/AppShell.kt` | Floating navigation bar (`TabBar`), `TabRoot`; `Tab.accent` (Wall coral, Shopping mint, Events amber, School sky, Photos periwinkle), applied in `MainActivity` via `AccentTheme` |
| `ui/init/*` | `InitScreen` (signed in → app) and the one-page setup (T-058): `SetupScreen`/`SetupContent`, `SetupViewModel` (Immich ping → login → `PicfortServerCheck`), `picfortSuggestion` (same host :5000); messages from `SetupHints` (T-086); "Scan QR code to join the family" (Google code scanner) → invite card, only email/password, ticked `JoinableServer`s connected after Picfort (T-148); a server that answers with a problem is saved and shown with its fix, "Try again" / "Continue anyway" (`picfortSavedWithProblem`) |
| `ui/join/*` | Family invite (T-148, ADR 0026): `JoinLink` (`picfort://join?server=&code=`), `PendingJoinLink` (deep link from `MainActivity`, taken only by the RESUMED setup screen), `JoinClient` (`POST/DELETE /invites`, `POST /join`), `JoinQrScanner` (Google code scanner helper), `JoinModule` (`@Multibinds Set<JoinableServer>`) |
| `ui/login/*` | `LoginService` (`/api/auth/login`, via `Provider`: Retrofit reads the base URL when built) |
| `ui/settings/servers/*` | Settings → Servers (T-148): Immich address + account, Picfort form (`PicfortServerForm`), each `JoinableServer`, "Show QR code" (ZXing, 15 min countdown, withdrawn on Done/leave via `@AppScope`), "Scan QR code" to apply family servers without changing Immich login |
| `ui/settings/*` | App settings, "Servers" row (→ `Screen.Servers`), Picture frame, "Background notifications" battery-optimization row (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`), backup status (`countInImmich` with the timeline's match, `BackupQueueRow`, Stop; T-063); `AppearanceSettingsStore` ("Colors from wallpaper", off by default → brand palette) |
| `backup/*` | Android WorkManager periodic background photo backup; `BackupQueue` (what uploads now/next, T-063), `BackupScheduler.stop()`; `BackupRoute` (home-network address, 413 → waits for home, T-064); reads originals via `setRequireOriginal` (needs `ACCESS_MEDIA_LOCATION`, T-067); runs as a `dataSync` foreground service with Stop on its notification (`BackupStopReceiver`), and "Back up now" leaves a summary notification (`backupFinishedTitle`, T-006) |
| `backup/share/*` | Share → "Upload to Picfort" (T-119): `ShareUploadActivity` (no UI) copies shared photos/videos to the cache (`SharedFiles`), `ShareUploadWorker` + `ShareUploader` upload them like the backup (checksum check, home address), notification with the result |

## Architecture & Rules

- `LocationSharing` (`:feature:map`, T-151): `MainActivity` runs `shareWhileOpen()` while started; `SettingsViewModel.logout()`
  calls `onSignOut()` before the token is cleared. Settings embeds `LocationSharingSettings` (with a Picfort server).
- `Screen.FamilyMap(noteId)` (T-152): opened by `FamilyMapTopBarAction` in the Wall's `topBarActions`, or at a post's
  place; hosts the Wall's `WallNoteSheet`, and "Open on the Wall" goes through `openWallPostId` (T-154). Release APKs carry only
  ARM native libraries (`abiFilters`): MapLibre is about 11 MB per processor type.
- `:app` is the only module that depends on all `:feature:*` modules.
- **NEVER** put feature-specific domain logic, database DAOs, or feature UI in `:app`.
- Cross-feature dependencies must be wired in `AppModule.kt` via interfaces in `:core:model`.
- Family settings need the Picfort server: without one (`ServerStatusViewModel.configured`, rechecked on start)
  Photos gets no "+ Family" circle, long-press "Edit" or "Link"; Settings hides "Family" (`FamilyRepository.supported`).
- A tapped event reminder (T-039) carries `EXTRA_OPEN_EVENT_ID`; `MainActivity` opens `Screen.EventDetail`
  once a tab is shown (onCreate / onNewIntent). Settings embeds `EventReminderSettings` (with a Picfort server).
  A tapped shopping reminder (T-040) carries `EXTRA_OPEN_SHOPPING_LIST_ID` and opens `Screen.ShoppingList` the same way.
  A tapped Wall comment/reaction notification (T-146) carries `EXTRA_OPEN_WALL_POST_ID`: `MainActivity` switches
  to the Wall tab and passes it as `FamilyWallScreen(openPostId)`, which opens the post's comments.
- School journal (ADR 0017, removable): `Screen.SchoolJournal`, `Screen.SchoolJournalMessage`, the
  `topBarActions` icon on Wall and School, and `EXTRA_OPEN_SCHOOL_JOURNAL` in `MainActivity` are the
  only `:app` lines for it; keep them together so removal stays a short list.
- `Screen.Timeline(date)`: a birthday's year opens Photos on that day on top of the event (Back returns
  to it); a tab switch from there pops it without `saveState`, so it never ends up in another tab's stack (T-056).
- `Screen.Videos`: the Photos app bar's Videos icon opens `VideosScreen` from `:feature:timeline`
  (feed → full-screen pager inside that screen, T-121).

## Verification

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:verifyPaparazziDebug
./scripts/test-server.sh     # rebuild + recreate the test server (:5051) from picfort-server/; --status
./scripts/maestro-smoke.sh   # on a device: clean install, login, every tab (maestro/smoke.yaml)
./scripts/maestro-smoke.sh maestro/setup-errors.yaml   # T-058: setup errors, https:// default, Skip
./scripts/maestro-smoke.sh maestro/join-family.yaml    # T-148: invite link → join → Servers + QR (fake school server)
# Room filter test on a device (not in CI; uninstalls the app afterwards, log in again with smoke.yaml):
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.github.ljarka.picfort.db.RemoteAssetsDaoTest
```
`test/.../contract/ImmichV3AppContractTest`: login and backup responses of Immich 3.3 (T-062).
