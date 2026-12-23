# T-157 — School in shared code (iPhone pilot, step 2)

**Status:** in-progress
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

- [ ] School's 15 screenshots and School in `:app`'s `ScreenshotTest` pass without re-recording.
- [ ] `SchoolModelsTest` and `SchoolRepositoryTest` pass with only imports and constructors changed.
- [ ] New tests: method, path and JSON of every `SchoolApi` call; `plusMinutes` past midnight; all seven day names.
- [ ] Installed over the previous version, the app keeps the chosen child and the offline timetable.
- [ ] Maestro on the test server: `school.yaml`, `school-family.yaml`, `school-offline.yaml`.
- [ ] `:shared:school:compileKotlinIosSimulatorArm64` is green.
- [ ] `AGENTS.md` of both modules and the root module map updated; the Definition of Done is met.
