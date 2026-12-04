# T-121 — Videos screen: Instagram-style auto-play feed & TikTok-style full-screen pager

**Status:** done (c1775c3, [ADR 0022](../decisions/0022-video-ai-whisper-and-feed.md))  
**Component:** Android (`:feature:timeline`, `:app`, `:core:ui`)  
**Origin:** Owner request 2026-12-04.

## Summary

Add a **Videos** icon to the Photos `TimelineAppBar` (next to Albums) that opens a dedicated Videos
screen. Videos from Immich and the phone are browsed in an Instagram-style vertical feed with muted
auto-play on the most visible card, and tapping a video expands into a TikTok-style full-screen
`VerticalPager` with sound.

## Items

### 1. Entry point & navigation (`:feature:timeline`, `:app`)
- Add `onVideosClick: () -> Unit` to `TimelineScreen` and `TimelineAppBar` (video icon next to the
  Albums icon, with clear content description `"Videos"`).
- Register `VideosRoute` and `VideoReelRoute(initialIndex: Int, initialPositionMs: Long)` (or a
  shared screen state / route pair) in `:app` navigation.

### 2. Unified video source (`VideosRepository` in `:feature:timeline`)
- Collect synced Immich videos (`RemoteAssetEntity.isVideo == true`, `deletedAt == null`,
  `visibility == "timeline"`, excluding live-photo companion clips referenced by `livePhotoVideoId`)
  and local device videos from `LocalImagesProvider`.
- Deduplicate local copies already backed up to Immich using the existing `LocalDuplicates` rules
  (T-112).
- Sort newest first (`localDateTime` / `fileCreatedAt` / local date).
- Expose video playback URL (Immich `/api/assets/{id}/video/playback` or local `content://` URI),
  thumbnail URL, aspect ratio, duration, date, `ownerId`, and Immich description (when available).

### 3. Instagram-style auto-play feed (`VideosFeedScreen`)
- `LazyColumn` of full-width video cards with top app bar (Back + `"Videos"`).
- Each card shows:
  - Header/meta: date (and partner indicator if not own video), duration badge.
  - Video viewport clamped to a comfortable aspect ratio range (e.g., `4:5` portrait to `16:9`
    landscape) with the thumbnail rendered underneath so scrolling never flashes black.
  - Single shared Media3 `ExoPlayer` (configured with the app's `OkHttpClient` so Immich auth
    headers apply) attached **only** to the card with the largest visible area in the viewport
    (settled briefly on scroll so flings don't thrash decoders).
  - Auto-plays **muted** (`volume = 0f`) and loops cleanly; a corner mute/unmute icon button
    toggles sound for the feed session.
  - Footer area showing Immich description (if present) and a clean slot for AI summary/transcript
    (populated in T-123).
- Pause/release player properly on `ON_PAUSE` / `ON_STOP` / screen dispose.
- Empty state when the user has no videos yet.

### 4. TikTok-style full-screen vertical pager (`VideoReelScreen`)
- Tapping a video card in the feed opens `VideoReelScreen` at that video's index, handing off the
  current playback position (`initialPositionMs`) so playback continues seamlessly.
- `VerticalPager` over the same ordered video list, auto-playing the settled page **with sound on**
  (`volume = 1f`), looping cleanly.
- Single shared `ExoPlayer` moved to the current page; non-active pages display their thumbnail
  (zero black flashes when swiping).
- **Horizontal (landscape) video support & screen rotation:**
  - Landscape videos (`width > height`) use `RESIZE_MODE_FIT` in portrait so the full wide frame is
    visible without side cropping.
  - Supports both automatic device rotation and an explicit **Rotate / Fullscreen** button shown on
    landscape videos (`SCREEN_ORIENTATION_SENSOR_LANDSCAPE` ↔ `SCREEN_ORIENTATION_UNSPECIFIED`,
    always reset to `UNSPECIFIED` in `DisposableEffect.onDispose`), so horizontal videos can be
    watched full-screen even when Android's auto-rotate is turned off.
  - In landscape orientation: hide system bars (immersive mode via `WindowInsetsControllerCompat`)
    and toggle minimal chrome (back, play/pause, scrubber, rotate back) on tap, while keeping
    vertical swipe paging working.
  - Preserve current page index, playback position (`currentPositionMs`), and play/pause state across
    orientation/configuration changes (`ViewModel` / `rememberSaveable`) so rotating never restarts
    the video from `0:00`.
- Controls & chrome:
  - Single tap toggles play/pause with a brief centered indicator (or toggles chrome in landscape).
  - Back button at top-left returns to the feed scrolled to the last watched video.
  - Compact scrubber / progress bar along the bottom edge.
  - Right-side action rail (TikTok-style) or bottom-right actions: Share, Details (`AssetDetailsSheet`),
    and Move to trash (guarded by `canTrash(asset)` partner rules from T-120).
  - Edge-to-edge dark surface (`Color.Black`) with proper status/navigation bar insets.

## Acceptance criteria

- [x] `TimelineAppBar` shows the Videos icon next to Albums and navigates to `VideosFeedScreen`.
- [x] `VideosRepository` unit tests verify Immich + local merging, deduplication, newest-first
      ordering, and live-photo clip exclusion.
- [x] Most-visible item selection logic is extracted to a pure function and unit-tested.
- [x] Feed auto-plays the most visible video muted with working mute/unmute toggle; tapping opens
      `VideoReelScreen` with sound and vertical swipe paging.
- [x] Paparazzi screenshot tests cover `VideosFeedScreen` (populated + empty) and `VideoReelScreen`
      overlay.
- [x] `./scripts/check-modular-boundaries.sh`, `./gradlew ktlintCheck`,
      `./gradlew :feature:timeline:testDebugUnitTest :feature:timeline:verifyPaparazziDebug` green.
- [x] `feature/timeline/AGENTS.md` and `:app` `AGENTS.md` updated.
