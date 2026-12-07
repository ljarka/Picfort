# T-144 — Share from the viewer & Lock on the timeline (deletes phone copies)

**Status:** done (0423f76)  
**Component:** app (`:feature:timeline`)  
**Origin:** Owner wants (1) a Share option when a photo is picked from Search, and (2) a
"move to Locked Folder" option on the Timeline that — like Clean up's trash (ADR 0019) —
also deletes the photo from the phone's storage.

## Design

- **Share in the full-screen viewer (`ImageDetailsScreen.kt`, `ImageDetailsViewModel.kt`):**
  - New "Share" item at the top of the ⋮ menu (spinner while the original downloads), for every
    source — Search, albums, memories, timeline — except the Locked Folder's own viewer
    (locked photos stay private). Uses the existing `AssetActions.shareIntent`.
  - New `FrameEvent.Launch(intent)` starts the system chooser.
- **"Lock" in the timeline selection sheet (`TimelineMenuContent.kt`, `TimelineScreen.kt`,
  `TimelineViewModel.kt`):**
  - Six actions now sit in two rows of three (Share/Download/Album, Frame/Lock/Delete) so they
    fit narrow phones; Lock is dimmed unless an own Immich photo is selected
    (`SelectedAsset.isPartner`, `lockableAssets`).
  - Confirmation dialog explains the move and the phone-copy deletion; then
    `PUT /api/assets visibility="locked"`. Immich asking for an elevated session (400/401/403)
    opens the shared PIN dialog (`locked/LockedFolderPinDialog.kt`, extracted from the viewer):
    first-time 6-digit setup or unlock, then retry.
  - After the move: insights forgotten (`POST /photo-insights/delete-batch`), timeline refreshed,
    and the photos' local copies (`TimelineRepository.localCopiesForRemote`) deleted through
    `MediaStore.createDeleteRequest` (Android 11+, `TimelineEvent.ConfirmLocalDelete`) or a
    best-effort delete on older releases — exactly Clean up's pattern. Declining the system
    dialog keeps the copies ("(kept on phone)").
- **Viewer padlock (`ImageDetailsViewModel.performToggleLock`):** locking now deletes the photo's
  phone copies the same way (`FrameEvent.ConfirmLocalDelete`); unlocking back to the timeline
  never touches phone files.
- Snackbar texts: `lockResultMessage(remoteCount, localCount)` in `AssetActions.kt`.

## Acceptance criteria

- [x] Unit test (`LockMoveTest`: lockable selection, result messages) + Paparazzi
  (`timelineSelectionMenu`, `lockedFolderPinDialog`).
- [x] `./scripts/check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
  `verifyPaparazziDebug`, `lintDebug` green.
- [x] Device smoke: `maestro/timeline-selection.yaml` sees "Lock" in the sheet (emulator-5554).
