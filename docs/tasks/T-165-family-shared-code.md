# T-165 — Family in shared code

**Status:** in-progress (the code is ready; left: the emulator)
**Component:** Android (new `:shared:family`, `:feature:family`, `:shared:school`, `:feature:school`, `:core:model`)
**Depends on:** T-162 (a photo form in the server contract)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

Family settings on Android run from code that also compiles for iOS. Nothing visible changes.

## Design

| `:shared:family` (Android + iOS) | `:feature:family` (Android) |
|---|---|
| `FamilyApi`, `FamilyRepository`, the screen with its sheets and view model, the people picker, reading Immich's people | Hilt, `FileFamilyOfflineCopy`, `PeopleApi` (OkHttp, the face as a JPEG), the repository's tests and the screenshots |

- **Immich's users** reach the repository as a flow: from Room on Android, from the sync stream on an iPhone. Null means
  "not known yet": then nobody shows, because the profiles alone would give people other colors.
- **Offline copy:** it can also keep who the members are in my Immich photos. Android doesn't use that, so it starts as before.
- **"Goes to school":** `SchoolMembershipImpl` moves to `:shared:school`.
- **Birth dates:** `formatDisplay` moves from `:core:model`, its only user is Family; month names come from the system.
- **Two small improvements on both systems:** the two forms scroll when they don't fit (large text, keyboard), and an
  answer that isn't the family's (a hotel's Wi-Fi page) is an error to show instead of a crash.

## Done when

- [x] Family's screenshots pass without re-recording.
- [x] `FamilyRepositoryTest` passes with only imports, dates and constructors changed.
- [x] New in `commonTest`: method, path and body of every `FamilyApi` change; birth dates in English and Polish.
- [ ] The same tests green on iOS (`iphone.yml`).
- [ ] Emulator, test server only: `maestro/school-family.yaml`; add a member, change a photo, delete the member.
- [x] `AGENTS.md` of the touched modules and the root module map updated; the Definition of Done is met.
