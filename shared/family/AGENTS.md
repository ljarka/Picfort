# shared:family — AGENTS.md

Family members and their settings as code for Android and iOS (T-165, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).
Used only by [`:feature:family`](../../feature/family/AGENTS.md), which has the Android parts, the repository's tests and the
screenshots, and by the iPhone app, [`:iosApp`](../../iosApp/AGENTS.md).

## Scope & Files (package `…picfort.ui.family`)

| File | Purpose |
|---|---|
| `FamilyApi.kt` | DTOs and `FamilyBackend` over `PicfortServer`: `/family`, its photos and my links to Immich people |
| `FamilyRepository.kt` | The app's `FamilyMemberProvider`: Immich users merged with the profiles, changes, `FamilyOfflineCopy` |
| `People.kt` | `PeopleSource`: Immich's people and a face as a JPEG; each system has its own client. `parseNamedPeople` |
| `FamilySettingsViewModel.kt` | `open`: Android extends it for Hilt |
| `FamilySettingsContent.kt` | `FamilySettings` (the screen with its sheets), the list of members, the screen's state |
| `FamilyMemberSheets.kt` | The forms: a member, a new person, the birthday |
| `PeoplePickerSheet.kt` | Choosing a face |
| `iosMain/…/FamilyScreen.ios.kt` | iPhone (T-166): the screen's wiring, swipe back |
| `BirthDateFormat.kt` | "17 May · 36"; the month's name comes from the system |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- A file here must not share its name with one in `:feature:family`: the package is the same, so both would
  compile to one class and the APK build fails.
- Immich's users come in as a flow. Null means "not known yet" and shows nobody: the profiles alone would give people other
  colors (`mergeFamilyUsers` in `:core:ui`).
- Not optimistic: a change shows once the server has it.
- Depends only on `:core:model`, `:core:ui` and `:core:server`; Coil for faces.

How photos, faces per viewer and birthdays behave is described in `:feature:family`.

## Verification

Tests of code that differs between the systems go to `commonTest`: they run on both.

```bash
./gradlew :shared:family:testDebugUnitTest :feature:family:testDebugUnitTest :feature:family:verifyPaparazziDebug
./gradlew :shared:family:iosSimulatorArm64Test   # needs a Mac with Xcode
```
