# shared:school — AGENTS.md

School timetables (T-029) as code for Android and iOS (T-157, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)):
one child at a time, "finishes at" today, the week day by day, editing. Used only by
[`:feature:school`](../../feature/school/AGENTS.md), which has the Android parts, the screenshots and the Android Maestro
flows, and by the iPhone app, [`:iosApp`](../../iosApp/AGENTS.md).
Server API: T-028 (`picfort-server/school.py`, `/school`, `school.db`).

## Scope & Files (package `…picfort.ui.school`)

| File | Purpose |
|---|---|
| `SchoolModels.kt` | Domain (`Child`, `Period`, `SchoolEntry`) and pure logic: `schoolDay` + `summaryLines` (the card), `visibleDays`, `startDay`, `fillBells`, `firstFreePeriod`, `subjects`, `teacherOf`, `spokenEntry` (TalkBack) |
| `SchoolApi.kt` | DTOs and `SchoolBackend` over `PicfortServer`; `EntryDraft.wire()` sends every field (`null` clears) |
| `SchoolRepository.kt` | `children` StateFlow, offline copy (`SchoolOfflineCopy`), not optimistic |
| `SchoolMembershipImpl.kt` | `SchoolMembership` for Family's "Goes to school" switch (T-068) |
| `SchoolViewModel.kt` | `SchoolUi`; the chosen child (`SelectedChild`); minute clock (`tick`), 60 s poll (`keepFresh`) |
| `SchoolContent.kt` | The screen without its wiring: child chips, summary card, day chips + `HorizontalPager`, rows, sheets |
| `SchoolForms.kt` | `ChildForm` (bells, remove), `EntryForm` ("Save and add next"), `BellsForm` (Fill in, Copy from), `CopyDayDialog`, `TimeField` |
| `SchoolTime.kt` | Day names, times, "saved at": `java.time` on Android, `NSDateFormatter` on iOS |
| `SchoolScreen.ios.kt` | iOS: `SchoolTab` (made by hand, with `SchoolMembership` for Family), `SchoolScreen` with its wiring (Android's is in `:feature:school`) |
| `SchoolStorage.ios.kt` | iOS: the offline copy (`school.json`, not in backups) and the chosen child (`NSUserDefaults`) |

## How School behaves

- Not optimistic: a change answered with the child replaces it; every change then reloads `GET /school`
  (which also saves the offline copy).
  A 404 on a child/entry (someone else deleted it) reloads quietly; 404 on `/school` = outdated server.
- Offline (unreachable): the last copy, read only, banner "Offline. Timetable from 14:32"; edit mode off.
- Edit mode (✎) gates every change except adding a child; tap the selected chip (or long-press) to edit it.
- Activities differ from lessons by container color **and** a star icon. Today's current row is
  highlighted, finished ones dimmed. Weekend chips only with entries (always while editing).
- One chosen day: when its chip goes (`shownDay`), the ViewModel stores the fallback too, and the pager
  sits in `key(days)` (a new pager per list of days); else the two fight and the screen flickers (T-069).
- Times: `H:mm` or `h:mm a` from the device setting (`timeFormatter`), ranges via `timeRange`; day names from the locale.
- Children are family members (T-066, T-068): `Child.memberId` (server `immich_user_id`); name and face
  from `FamilyMemberProvider.allMembers`; row = `MemberCarousel`.
- Out of scope here: children from Immich people, face photo, "Photos of Ola" (T-030).

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- Each platform gives it `PicfortServer`, `SchoolOfflineCopy`, `SelectedChild`, `FamilyMemberProvider`, the locale and
  the 12/24-hour setting, and runs `tick()` and `keepFresh()` while the tab is visible.
- A file here must not share its name with one in `:feature:school`: the package is the same, so both would
  compile to one class and the APK build fails.
- Depends only on `:core:model`, `:core:ui` and `:core:server`.

## Verification

Tests of code that differs between the systems go to `commonTest`: they run on both.

```bash
./gradlew :shared:school:testDebugUnitTest :feature:school:testDebugUnitTest :feature:school:verifyPaparazziDebug
./gradlew :shared:school:iosSimulatorArm64Test   # needs a Mac with Xcode; the iPhone flows are in iosApp/AGENTS.md
```
