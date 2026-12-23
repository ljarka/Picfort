# T-157 — School in shared code (iPhone pilot, step 2)

**Status:** done (60dfd3a1)
**Component:** Android (new `:shared:school`, `:feature:school`)
**Depends on:** T-156 (same branch, `kmp-pilot`)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md) (proposed)

## Goal

The School tab on Android runs from code that also compiles for iOS. Nothing visible changes.

## Design

| `:shared:school` (Android + iOS) | `:feature:school` (Android) |
|---|---|
| `SchoolModels`, `SchoolApi`, `SchoolRepository`, `SchoolViewModel` with `SchoolUi`, `SchoolContent`, `SchoolForms` | `SchoolScreen` (Hilt, lifecycle, 12/24 h), `SchoolModule`, `FileSchoolOfflineCopy`, `SchoolMembershipImpl`, `SchoolAssistantImpl`, tests and screenshots |

- The package stays `…picfort.ui.school`, so `:app` and the tests keep their imports. `:feature:school`
  exposes `:shared:school` with `api`: `:app`'s `ScreenshotTest` uses `SchoolContent` and `SchoolUi`.
- `SchoolContent` moves to a file of its own name. Two `SchoolScreen.kt` files in one package would both
  compile to the class `SchoolScreenKt`, and the APK build fails on duplicates.

### Hilt

- Shared classes lose their annotations; `SchoolModule` creates them with `@Provides @Singleton`.
- `SchoolViewModel` becomes an `open class` with plain parameters. In `:feature:school`, a
  `@HiltViewModel class SchoolHiltViewModel @Inject constructor(…) : SchoolViewModel(…)` passes them in.
- The chosen child goes through a small `SelectedChild` interface. Android keeps the SharedPreferences
  file `school` and the key `selected_child`, so the choice survives the update.

### Server

`SchoolApi` builds a `ServerRequest` instead of an OkHttp `Request`. `toChild` takes
`resolve: (String) -> String?` instead of an `HttpUrl`.

### Dates and times

| Today | Shared |
|---|---|
| `java.time.LocalTime`, `DayOfWeek` | the same names in `kotlinx-datetime` 0.9.1 |
| `LocalTime.of(8, 0)`, `NOON`, `MIN` | `LocalTime(8, 0)`, `LocalTime(12, 0)`, `LocalTime(0, 0)` |
| `plusMinutes`, `Duration.between` | two helpers; `plusMinutes` wraps past midnight, `fillBells` relies on it |
| `DayOfWeek.value`, `DayOfWeek.of` (JSON) | `isoDayNumber`, `DayOfWeek(isoDayNumber)` |
| `getDisplayName`, `DateTimeFormatter` | `expect fun dayName`, `timeFormatter`, `savedAtText`: `java.time` on Android, `NSDateFormatter` on iOS |
| `java.util.Locale` | `androidx.compose.ui.text.intl.Locale` |

`NSDateFormatter` lists weekdays from Sunday: index `(day.ordinal + 1) % 7`.

## Done when

- [x] School's 15 screenshots and School in `:app`'s `ScreenshotTest` pass without re-recording.
- [x] `SchoolModelsTest` and `SchoolRepositoryTest` pass with only imports and constructors changed.
- [x] New tests: method, path and JSON of every `SchoolApi` call; `plusMinutes` past midnight; all seven day names.
- [x] Installed over the previous version, the app keeps the chosen child and the offline timetable.
- [x] Maestro on the test server: `school.yaml`, `school-family.yaml`, `school-offline.yaml`.
- [x] `:shared:school:compileKotlinIosSimulatorArm64` is green.
- [x] `AGENTS.md` of both modules and the root module map updated; the Definition of Done is met.

## As built (2026-12-23)

Of School's Kotlin code, 1,835 lines are now common, 29 are only for Android and 41 only for iOS (`SchoolTime`);
285 stayed in `:feature:school`.

| | Before (1ebf6c6) | After |
|---|---|---|
| Release APK | 26,478,745 B | 26,528,262 B |
| Tests run by `testDebugUnitTest` | 762 | 773 |

The extra 50 KB are mostly `kotlinx-datetime`; `java.time` is part of Android and costs nothing.

**The same as before, checked against the old code:**

- Server calls: 86 requests recorded through the real OkHttp client (method, address, headers, body), with the
  answers and errors read from them. Identical.
- Day names and times: the old expressions next to the new functions in all 1,069 locales of the JVM. Identical.
- On an emulator with the test server, in Polish with a 12-hour clock: 9 screenshots of the tab, its forms and
  dialogs from the old and the new version. The app's pixels are identical.
- Installed over the old version with the server off: the chosen child and the offline timetable were there.
- The card's clock: a lesson from 11:33 to 11:34 changed the card at 11:33:01 and 11:34:01.

Different from the design:

- The new tests are in `commonTest` of `:shared:school`, not in `:feature:school`: they run on Android and, with
  `iosSimulatorArm64Test`, on the iPhone simulator, where day names come from other code. Passed on both.
- `SchoolAssistantImpl` had to change its dates and had no test: `SchoolAssistantImplTest` was written and
  passed on the old code first.
- `check-modular-boundaries.sh` (T-156) took Gradle's `shared/build` folder for a module and failed after any
  build. Now only folders with a `build.gradle.kts` count.
- `androidx.lifecycle` publishes `lifecycle-viewmodel` for iOS itself, so shared code uses the app's version.
