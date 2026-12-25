# feature:family — AGENTS.md

Family management vertical slice: member profiles, Immich users syncing, custom photos, birth dates, and manual members.

The screens, the view model, the repository and the server calls are in [`:shared:family`](../../shared/family/AGENTS.md),
shared with the iPhone (T-165).

## Scope & Files

| File | Purpose |
|---|---|
| `ui/family/FamilySettingsScreen.kt` | The screen's wiring and `FamilySettingsHiltViewModel` |
| `ui/family/FamilyModule.kt` | Hilt: creates the shared `FamilyApi` and `FamilyRepository`; `FileFamilyOfflineCopy`, Immich users from `UsersDao` |
| `ui/family/PeopleApi.kt` | Immich API client: reads recognized people and face thumbnails |
| `ui/family/FamilyRepositoryTest.kt` | The repository's tests |
| `ui/family/FamilyScreenshotTest.kt` | Paparazzi snapshots: settings, dark mode, edit sheets (Immich and manual), add member sheet, people picker |

## Photos

- Member sheet: "Choose from Immich" (picker: "Profile picture" = the account picture first, then
  named Immich people from the logged-in user's library) and "Clear" (initials; `no_photo` on the
  server for Immich users). Manual members can take a face too. ADR 0010 amendment 2026-11-12.
- `addMember(pickedPersonId)` fetches the face before creating the member.
- A picked face also saves my link member → my Immich person (`/family/<id>/person`, per viewer);
  `myPersonIds` feeds the Photos carousel (T-052).
- Avatars are per viewer (T-073): my linked face (`<immich>/api/people/<id>/thumbnail`, my library)
  wins over the shared photo. The shared photo is a fallback for viewers without a link: the first
  face sets it, later picks don't overwrite it. "Clear" unlinks my face and deletes the shared photo.

- `canAddMembers` turns on after the first successful refresh (fresh install: the repository starts before
  setup saves the server; "Add person" stayed hidden until restart).

## Birthday

- A date picker; the year is always saved (no "hide the year" switch, removed 2026-11-12). A date without a
  year from the server still shows (no age).

## Public Contract / Navigation Entry Points

- `FamilySettingsScreen(onBack: () -> Unit)`
- `FamilyRepository` implements `FamilyMemberProvider` for cross-feature consumers.

## Dependencies & Boundaries

- Depends on `:shared:family` (`api`: `:app` sees `FamilyRepository`).
- Depends on `:core:model` (`FamilyMember`, `BirthDate`, `FamilyMemberProvider`, `ImmichUsersSync`, `SchoolMembership`).
- Member sheet "Goes to school" (T-068): saved with Save via `SchoolMembership` (`:feature:school`); off warns the timetable goes.
- Depends on `:core:ui` (`PicfortTheme`, `MemberAvatar`).
- Depends on `:core:network` (`PicfortServerClient`, `PicfortServerException`, `ServerUrlStore`, `AccessTokenStore`, `FrameSettingsStore`).
- Depends on `:core:database` (`UsersDao`, `UserEntity`).
- **NEVER** depends directly on sibling feature modules (`:feature:wall`, `:feature:shopping`, `:feature:events`).

## Verification

```bash
./gradlew :feature:family:testDebugUnitTest
./gradlew :feature:family:verifyPaparazziDebug
./gradlew :feature:family:recordPaparazziDebug # on intentional UI changes
```
