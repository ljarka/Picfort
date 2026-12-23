# feature:school — AGENTS.md

The Android side of School timetables (T-029). The screens, the logic and the server calls are in
[`:shared:school`](../../shared/school/AGENTS.md), which also compiles for iOS (T-157): **start there to change how
School looks or behaves**. This module wires it with Hilt and keeps what only Android does.

## Scope & Files

| File | Purpose |
|---|---|
| `ui/school/SchoolScreen.kt` | `SchoolScreen`: `SchoolContent` with the ViewModel, lifecycle, locale and 12/24-hour setting |
| `ui/school/SchoolModule.kt` | Hilt: creates `SchoolRepository` and `SchoolApi`; `SchoolHiltViewModel` |
| `ui/school/FileSchoolOfflineCopy.kt` | The offline copy: `school.json`, tied to server + user |
| `ui/school/SavedSelectedChild.kt` | The chosen child: SharedPreferences `school`, key `selected_child` |
| `ui/school/SchoolMembershipImpl.kt` | `SchoolMembership` for Family's "Goes to school" switch (T-068) |
| `ui/school/SchoolAssistantImpl.kt` | `SchoolAssistantProvider` for Gemini AppFunctions (T-074) |

## Rules

- `school.json`, the `school` preferences and their keys stay as they are: phones already have them.
- The "+" in the children's row opens Family settings, where "Goes to school" adds/removes the child (`SchoolMembership`).
- Screenshots of the shared screens and forms are taken here: Paparazzi doesn't run in shared modules.

## Public Contract

- `SchoolScreen(onSettingsClick, onOpenFamily, onSetUpServer = onSettingsClick, topBarActions = {})`;
  `topBarActions`: icons from `:app` before Settings (the school journal's, ADR 0017), unknown here
- Provides `SchoolMembership` (Hilt `SchoolModule`) to `:feature:family`.

## Dependencies & Boundaries

- `:shared:school` (`api`: `:app`'s `ScreenshotTest` uses `SchoolContent`), `:core:model`, `:core:network`
  (`PicfortServerClient`, `FrameSettingsStore`, `AccessTokenStore`); `:core:ui` in tests. **NEVER** another feature module.

## Verification

```bash
./gradlew :feature:school:testDebugUnitTest :feature:school:verifyPaparazziDebug
./gradlew :feature:school:recordPaparazziDebug # on intentional UI changes
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/school.yaml          # test server only
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/school-family.yaml   # 2 children, restart, swipe, 60 s poll
docker stop picfort_test; SKIP_SERVER_CHECK=1 DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/school-offline.yaml; docker start picfort_test
```
