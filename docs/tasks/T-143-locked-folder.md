# T-143 — Immich Locked Folder & viewer lock/unlock toggle

**Status:** done (1318714)  
**Component:** app (`:feature:timeline`, `:core:ui`, `:app`)  
**Origin:** Owner wants Immich's PIN-protected Locked Folder accessible from Albums and a lock icon
in the full-screen viewer (open lock moves to Locked Folder, closed lock moves back to timeline).

## Design

- **Immich APIs (`AssetsService.kt`, `AssetActions.kt`):**
  - `PUT /api/assets` (`AssetBulkUpdateRequest(ids, visibility)` with `"locked"` or `"timeline"`).
  - `POST /api/auth/session/unlock` (`SessionUnlockRequest(pinCode)`) & `POST /api/auth/session/lock`.
- **Viewer (`ImageDetailsScreen.kt`, `ImageDetailsViewModel.kt`):**
  - Open padlock (`ic_lock_open`) next to Trash for own remote assets outside Locked Folder;
    closed padlock (`Icons.Filled.Lock`) when viewing from Locked Folder (`LOCKED_FOLDER_VIEWER_SOURCE`).
  - Tapping moves the asset to `"locked"` or `"timeline"`. If Immich requires an elevated session
    (`401`/`403`), prompts for the Immich PIN, unlocks, and retries.
- **Locked Folder (`LockedFolderScreen.kt`, `LockedFolderViewModel.kt`, `CollectionsScreens.kt`, `MainActivity.kt`):**
  - "Locked folder" tile in Albums (under All / My albums) navigates to `Screen.LockedFolder`.
  - Prompts for PIN, loads `GET /api/timeline/buckets?visibility=locked`, supports full-screen
    viewer + multi-select unlock-to-timeline & trash, and re-locks the session on Lock or exit.

## Acceptance criteria

- [x] Unit test (`LockedFolderAssetsTest`) + Paparazzi (`lockedFolderPinPrompt`, `lockedFolderUnlocked`).
- [x] `./scripts/check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
  `verifyPaparazziDebug`, `lintDebug` green.
