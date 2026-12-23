# feature:timeline — AGENTS.md

Immich photo timeline, gallery, full-screen viewer, collections, and media sync vertical slice.

## Scope & Files

| File | Purpose |
|---|---|
| `ui/timeline/TimelineScreen.kt` | UI: `TimelineScreen`, `TimeLineContent`, month groupings, fast scroll (`hazeSource`); `PhotoBackdrop` of the top month's first Best photo (`backdropUrlAt`, T-107; loads once the top month settles for `BACKDROP_SETTLE_MS`, T-109); selection sheet (Share/Download/Album + Frame/Lock/Delete rows, T-144) padded above the floating tab bar |
| `ui/timeline/FastScrollComponent.kt` | Draggable month pill with Haze frosted-glass surface (`hazeGlass` + `GlassStyle.regular.material3`), haptics per month |
| `ui/timeline/TimelineSettingsScreen.kt`, `TimelineSettingsViewModel.kt` | Settings -> Timeline: "Hide screenshots & documents" and "Show best of the month" (T-094) switches, "Photo AI for my photos" (own Immich key created via `/api/api-keys`, `/photo-insights/my-library`, T-104; "Renew key" swaps in a key with today's `PHOTO_AI_KEY_PERMISSIONS`, red line for `missing_permissions`, T-141) + Immich tag list & delete (`DELETE /api/tags/{id}`, T-092); ViewModel split out in T-110 |
| `ui/timeline/TimelineGridRows.kt` | Timeline grid row/tile rendering; `BestOfMonthStrip` for `BestRow` (T-094) |
| `ui/timeline/TimelineViewModel.kt` | ViewModel: layout engine, viewports, selection mode, asset actions; "Lock" moves own Immich photos to the Locked Folder (shared PIN dialog) and deletes their phone copies like Clean up (T-144) |
| `core/ui/src/commonMain/kotlin/com/github/ljarka/picfort/core/ui/layout/JustifiedLayout.kt` | Shared justified row computation (`justify`) used by timeline layout |
| `ui/timeline/layout/TimelineRows.kt` | Row measurement and tile placement; `BestRow` after a month header when `TimelineMonth.best` (3..12, `bestOfMonth`) is set (T-094) |
| `ui/timeline/TimelineRepository.kt` | Merged index; `phoneOnServer` + `loadPhoneMediaIfNeeded()` for the backup count in Settings (T-063) |
| `ui/timeline/LocalDuplicates.kt` | `localMediaByRemoteId` / `localIdsOnServer`: explicit backup links may match any visible asset; SHA-1 and file-name/time matches are restricted to the signed-in user's Immich assets (T-112) |
| `ui/timeline/SyncTimelineSource.kt` | Local copy of Immich assets + EXIF (`AssetExifV1`) + daily OCR document ids (T-088) and `ai/best/frame-worthy` ids (T-094); photo AI labels from `/photo-insights/labels` into `ai_labels` (`aiLabels()`, T-102/T-099); each signal on its own interval, ETag for labels (T-109); one-time REST EXIF backfill for videos (`OptionalSignal.VideoExif`, `videoExifOf`) because Immich checkpoints EXIF and never re-sends old rows (T-128); optional signals run beside the sync, not after it, so a failed or cancelled sync never blocks the backfill (T-136); backfill saved every 50 videos and resumes from videos still without place/description (`backfillInChunks`), a signal in flight is not started twice (`RunningSignals`, T-138) |
| `ui/timeline/OptionalSignalSchedule.kt` | When OCR documents (24 h), Best (6 h) and AI labels (30 min) are due; persisted per server + login in SharedPreferences, with the labels' ETag (T-109) |
| `ui/image/ImageDetailsScreen.kt` | Full-screen photo/video viewer, shared element transition |
| `ui/image/AssetDetailsSheet.kt`, `assets/AssetDetails.kt` | "Details" sheet: tag chips on top (`assetTagLabels`, T-097), then date, file, camera, place, people |
| `ui/image/ImageDetailsViewModel.kt` | Viewer ViewModel: EXIF metadata, Details button bottom-right, "Show on frame" (`ic_photo_frame`) & Frame settings in ⋮, Share in ⋮ (every source incl. Search, not the Locked Folder viewer; locking deletes phone copies, T-144), action padlock (closed locks, open unlocks), Move to trash (not in Trash's viewer, not for partners' photos: `canTrash(asset)`, partner badge bottom-right, T-120; `revision` re-reads pages; `CollectionsRepository.trashedAssets` updates lists behind, T-118) |
| `collections/CollectionsScreens.kt` | Albums list (with shared badge, `All/Shared/My albums` filter chips, Suggested albums row & preview, T-098), album view (multi-select remove/trash, `AlbumShareSheet` for users, roles & public share links), search screen (T-057, T-071, T-090) |
| `collections/CollectionsRepository.kt` | Album contents via `timeline/bucket?albumId`; durations text or ms (`parseSearchDuration`, T-061); `deleteAlbum` (T-070), `removeFromAlbum` |
| `collections/CollectionsService.kt` | Immich albums/search API; `AlbumDto.ownerId` (albumUsers role "owner"), `canDelete(myId)`: ⋮ → "Delete album" for the owner only (photos stay) |
| `collections/SearchPeople.kt` | `peopleRow` (first 12 in Immich's order stay put; picks from "All people" appended and scrolled to, T-060), `filterPeople` (case/accents), `PeoplePickerContent` ("All people" sheet) |
| `sync/SyncEngine.kt` | Immich delta sync engine |
| `local/LocalImagesProvider.kt` | Device MediaStore photo reader; no DATE_TAKEN (no EXIF date, e.g. exports) → DATE_MODIFIED (`effectiveDateTaken`) |
| `local/MediaPermission.kt` | Media permissions + `ACCESS_MEDIA_LOCATION` (`hasOriginalAccess`, backup reads originals, T-067) |
| `ui/people/PeopleFilterViewModel.kt`, `PersonPhotosContent.kt` | Family carousel on Photos, photos of one person via `search/metadata` (T-052) |
| `ui/timeline/DayPhotosRepository.kt` | `DayPhotosProvider` (bound in `TimelineBindingsModule`): photos of given days from the local copy; registers the viewer list under `source` (T-055) |
| `collections/MapPhotosRepository.kt` | `MapPhotos` for the family map (T-153): `/api/map/markers` of my photos kept if in `remote_best`; by person via `search/metadata` with person + best tag; viewer list `map` |
| `memories/MemoriesModel.kt`, `MemoriesViewModel.kt`, `MemoriesScreen.kt` | Immich memories (`GET /api/memories`): sections Today/Saved/Earlier (`memorySections`), cover + thumbnails, viewer list `memory:<id>` (T-096); re-fetch on ON_START / new day, at most once a minute (`memoriesNeedRefresh`, T-145) |
| `cleanup/PhotoInsightsClient.kt`, `CleanupViewModel.kt`, `CleanupScreen.kt` | Photo cleanup screen (Low quality incl. corrupted unreadable videos/photos tagged `ai/cleanup/low-quality` (T-142), Documents, Sensitive = AI `is_sensitive` (T-118), Similar bursts, Large files >= 10 MB from synced EXIF size) backed by `/photo-insights/*` & Room; trashing also deletes local phone copies via MediaStore (ADR 0019, T-089) and forgets insights/failures in one `POST /photo-insights/delete-batch` (`deleteRecords`, T-109) |
| `trash/TrashViewModel.kt`, `TrashScreen.kt` | Immich trash screen: lists trashed assets via `/api/timeline/buckets?isTrashed=true` (skipping `status == "deleted"`, T-142), full-screen viewer, restore selected/all, delete permanently/empty trash |
| `locked/LockedFolderViewModel.kt`, `LockedFolderScreen.kt`, `LockedFolderPinDialog.kt` | Immich Locked Folder: checks `/api/auth/status`, first-time 6-digit PIN setup (`/api/auth/pin-code`), PIN unlock/lock (`/api/auth/session/unlock\|lock`), `visibility=locked` grid, move back to timeline or trash; viewer padlock toggles `"locked"`/`"timeline"` (T-143); `LockedFolderPinDialog` is the PIN prompt shared with the timeline's "Lock" (T-144) |
| `videos/*` | Dedicated Videos screen (T-121, ADR 0022): `VideosFeedScreen` (Instagram-style muted auto-play feed — landscape cards reserve half the viewport (two per screen, T-126), portrait three quarters (T-129); topmost half-visible card plays, inactive thumbnails dimmed, hairline progress + date + location (flush right) + Immich description under the card (T-127), playing video cropped to the card (T-132) with a blurred thumbnail while buffering (T-124); the video area is exactly the slot minus the text in both thumbnail and playing state, clipped (`SubcomposeLayout`, T-135); `All`/`Best` filter chips when best videos exist (T-125) + search over titles/descriptions/transcripts, `filterVideos`), `VideoReelScreen` (TikTok-style `VerticalPager` with sound & landscape rotation; hairline `ReelScrubber`, no Share; CC `LiveCaption`, `TranscriptSheet` tap-to-seek, T-124), `VideosViewModel` (also refreshes the copy on visit so sync/backfill progress while watching, T-136), `VideosModel` (`withInsights`: Immich description only, first paragraph = title; `splitVideoDescription`, `formatVideoLocation`), `FeedVideoPlayer` (shared hairline `VideoScrubber`) |
| `videos/VideoInsights.kt` | `VideoInsightsClient` (`POST /video-insights/batch`, 200 ids per call, no-op without server or on 404), Room cache `video_insights` (transcripts + `isBest` flag, T-125 — descriptions live in Immich, T-124), `parseSegments`, `activeCaptionAt` (T-123) |
| `contract/ImmichV3ContractTest.kt` | Real Immich 3.3 responses (`test/resources/immich-v3/`) read with the app's DTOs; refresh on a new major (T-062) |
| `ui/timeline/TimelineScreenshotTest.kt` | Paparazzi snapshots: timeline layouts, empty state, album, search, details, family carousel |

## Public Contract / Navigation Entry Points

- `TimelineScreen(onImageClick, onSearchClick, onAlbumsClick, onVideosClick, onSettingsClick, onPersonAssetClick, onEditMember, onOpenFamily, scrollToDate)`; `onOpenFamily` = the "+ Family" circle
  at the end of the carousel; `onEditMember`/`onOpenFamily` null without a Picfort server (no way into Family settings); `scrollToDate` (T-056) scrolls once to `TimelineLayout.rowIndexOf(day)`
  (newest photo of the day, or its month header; flag kept in `rememberSaveable`)
- `ImageDetailsScreen(sharedTransitionScope, animatedVisibilityScope, onDismissRequest, assetId, assetType, imageIndex, frameSettingsDialog)`
- `AlbumsScreen(onBack, onAlbumClick, onAssetClick)` (`onAssetClick` opens full-screen viewer from a suggested album preview)
- `AlbumsScreen` gives `onAlbumClick(id, name, canDelete)`; `AlbumRoute(id, name, canDelete)`
- `AlbumScreen(onBack, onAssetClick)`: closes itself after a delete; the albums list drops it (`deletedAlbums`)
- `SearchScreen(onBack, onAssetClick)`
- `MemoriesScreen(onBack, onAssetClick)` (T-096), opened from the Wall via `:app`
- `TrashScreen(onBack, onAssetClick)`, opened from Settings quick-actions bar via `:app`
- `LockedFolderScreen(onBack, onAssetClick)`, opened from "Locked folder" tile in Albums via `:app` (T-143)
- `VideosScreen(onBack)`, opened from the Videos icon in `TimelineAppBar` via `:app` (T-121)

## Dependencies & Boundaries

- Depends on `:core:model` (`FrameSender`, `FrameResult`, `localImageUri`, `FamilyMemberProvider` with `myPersonIds`).
- Depends on `:core:ui` (`PicfortTheme`, `MemberCarousel`, `aboveFloatingTabBar`, `justify`).
- Depends on `:core:database` (`ImagesDatabase`, `RemoteAssetEntity`, `BackupDao`).
- Depends on `:core:network` (`AccessTokenStore`, `ServerUrlStore`).
- **NEVER** depends directly on other feature modules (`:feature:frame`, `:feature:wall`, `:feature:shopping`).
- Frame actions use `FrameSender` interface (bound in `:app` from `:feature:frame`).

## Verification

```bash
./gradlew :feature:timeline:testDebugUnitTest
./gradlew :feature:timeline:verifyPaparazziDebug
./gradlew :feature:timeline:recordPaparazziDebug # on intentional UI changes
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/timeline-selection.yaml  # sheet above the tab bar
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/search-people.yaml       # T-057, tags test people; T-071 Photos/Videos
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/album-delete.yaml        # T-070, test account album
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/best-and-tags.yaml       # T-094/T-097/T-100: Best strip, Details tags, tag search
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/album-photos.yaml        # album filters, share sheet, remove from album (never trash)
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/settings-trash-cleanup.yaml  # Trash, Clean up filters incl. Large files (read only)
DEVICE=emulator-5556 ./scripts/maestro-smoke.sh maestro/viewer-trash.yaml        # T-118: Move to trash in viewer, Trash hides button, restore
```
