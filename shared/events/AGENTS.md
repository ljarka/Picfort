# shared:events — AGENTS.md

Family events as code for Android and iOS (T-160, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)): upcoming
and past events, the detail, the form, repeats, birthdays, who an event is for. Used only by
[`:feature:events`](../../feature/events/AGENTS.md), which has the Android parts, the screenshots and the Maestro flows,
and by the iPhone app, [`:iosApp`](../../iosApp/AGENTS.md), since T-161.

## Scope & Files (package `…picfort.ui.events`)

| File | Purpose |
|---|---|
| `EventsModels.kt` | Pure logic: grouping, relative labels, date ranges and badges, `turnsLabel`, `repeatSummary` |
| `EventsApi.kt` | DTOs and `EventsBackend` over `PicfortServer`; `buildEventPatchJson` |
| `EventsRepository.kt` | Upcoming and past lists, paging, midnight rollover; the app's `FamilyEventsProvider` |
| `EventsViewModels.kt` | `EventsListViewModel`, `EventDetailViewModel`, `EventFormViewModel`: `open`, Android extends them |
| `EventsListContent.kt` | The list screen and the three screens' states (`EventsListUi`, `EventDetailUi`, `EventFormUi`) |
| `EventDetailContent.kt` | The detail; `reminderRow` and `list` are the places for what only Android has |
| `EventFormContent.kt` | The form with its date, time and repeat pickers |
| `EventMembers.kt` | "Who": `membersOf`, `MemberStack`, `WhoLine`, `WhoField`, `forMember` |
| `EventAlbumUi.kt` | Album cover, detail card, album picker, who an album still has to be shared with (T-026) |
| `EventsScreen.ios.kt` | iOS: `EventsTab` (what is open, kept while another tab shows; `show` opens an event from the Wall, `upcoming` fills its today panel), `EventsScreen` with its wiring, swipe back, Apple Maps |
| `reminders/ReminderPlan.kt`, `ReminderStore.kt` | Which reminder when (`planReminders`, pure), and this phone's defaults and choices over `ReminderPrefs` |
| `reminders/ReminderPlanner.kt` | Re-plans on every change; `ReminderAlerts` is what a system does with the plan |
| `reminders/ReminderContent.kt` | The detail's reminder row and the list of default reminders |
| `reminders/EventReminders.kt`, `IosReminderAlerts.kt`, `EventRemindersScreen.kt` | iOS (T-172, ADR 0030): planned notifications, the question about them, the defaults' page |
| `EventsTime.kt` | `formatDate`: `java.time` on Android, `NSDateFormatter` on iOS; `hhmm()` |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- A file here must not share its name with one in `:feature:events`: the package is the same, so both would
  compile to one class and the APK build fails.
- Albums are optional: with `eventAlbums = null` the form has no album field and the detail no album card. The form still
  carries the event's `albumId`, so saving there doesn't clear it. A PATCH sends only the fields that changed.
- iOS shows a planned reminder without telling the app (`showsWithoutApp`): one whose time has passed counts as shown. It
  holds 64 for the whole app, so only the 48 soonest are planned (`limit`).
- The stored plan, choices and their keys are read by later versions of the app: don't rename them.
- `systemBack` in the form catches the system's way back, so that a swipe on an iPhone asks before dropping changes; Android has
  its `BackHandler` in `:feature:events`.
- `EventDto` must not declare a companion object (it would replace the kotlinx serializer's).
- `formatDate` patterns are Unicode ones, read the same way by both systems.
- Depends only on `:core:model`, `:core:ui` and `:core:server`; Coil for album covers.

How events behave (repeats, birthdays, who, the filter) is described in `:feature:events`.

## Verification

Tests of code that differs between the systems go to `commonTest`: they run on both.

```bash
./gradlew :shared:events:testDebugUnitTest :feature:events:testDebugUnitTest :feature:events:verifyPaparazziDebug
./gradlew :shared:events:iosSimulatorArm64Test   # needs a Mac with Xcode
```
