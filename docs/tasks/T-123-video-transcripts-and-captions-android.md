# T-123 — Video descriptions, transcripts & live captions in Android Videos screen

**Status:** ready (depends on T-121, T-122; [ADR 0022](../decisions/0022-video-ai-whisper-and-feed.md))  
**Component:** Android (`:core:database`, `:feature:timeline`)  
**Origin:** Owner request 2026-12-04.

## Summary

Connect the Android Videos screen (T-121) to `picfort-server`'s `/video-insights/*` endpoints
(T-122), cache insights locally in Room, and surface AI descriptions, expandable timestamped
transcripts (with tap-to-seek), and toggleable live captions (CC) in both the Instagram-style feed
and the TikTok-style full-screen viewer.

## Items

### 1. Local cache (`:core:database`)
- Add `VideoInsightEntity` (`tableName = "video_insights"`) to `ImagesDatabase` with an additive
  Room migration (ADR 0016) and migration unit test:
  - `assetId` (PK), `status`, `language`, `summary`, `description`, `transcript`, `segmentsJson`,
    `updatedAt`.
- Add DAO queries: `observeByIds(ids)`, `upsertAll(items)`, `getById(id)`, `search(query)`.

### 2. Server sync (`VideoInsightsClient` in `:feature:timeline`)
- Call `POST /video-insights/batch` via `PicfortServerClient` for visible/loaded remote video IDs
  (chunked up to 200 per request) when a Picfort server is configured.
- Gracefully no-op when no Picfort server is configured or when the server returns `404` (older
  server without video AI).
- Persist returned items in Room `video_insights` so scrolling and offline viewing are instant.
- Update per-member Photo/Video AI Immich API key permissions in `TimelineSettingsScreen` (ADR 0020)
  to include `asset.update` so member libraries can also receive automatic Immich video
  descriptions.

### 3. Feed UI (`VideosFeedScreen`)
- Below each video card, show:
  - AI `summary` (bold 1-line title) + `description` (2-line expandable preview), falling back to
    Immich's description if no AI description exists.
  - A subtle `"Transcript"` pill/button when `transcript` is non-empty, expanding an inline preview
    or opening the transcript sheet.

### 4. Full-screen UI (`VideoReelScreen`)
- Bottom gradient overlay above the progress bar shows `summary` + `description` (tap to expand).
- **Live captions (CC):**
  - Toggleable `CC` button on the action rail (remembered in preferences).
  - Pure helper `activeCaptionAt(segments, positionMs)` matches `ExoPlayer.currentPosition` against
    the server's timestamped `segments` (pieces of a few seconds, cut at pauses) and renders readable high-contrast subtitle text above the
    bottom overlay.
- **Transcript bottom sheet:**
  - Button on the action rail opens a `ModalBottomSheet` listing all timestamped transcript segments
    (highlighting the currently spoken segment).
  - Tapping any segment seeks `ExoPlayer` directly to `segment.startMs`.
- Local search bar/filter on `VideosFeedScreen` (optional icon in top bar) filters videos by
  `summary`, `description`, `transcript`, or Immich description from the Room cache.

## Acceptance criteria

- [ ] Room migration test verifies upgrading `ImagesDatabase` to the new version without data loss.
- [ ] Unit tests cover `VideoInsightsClient` batching & 404 fallback, transcript segments JSON parsing,
      and `activeCaptionAt(segments, positionMs)` edge cases.
- [ ] Feed cards render AI summary/description + fallback to Immich description; works cleanly with
      no Picfort server.
- [ ] Full-screen viewer supports CC live captions toggle and tap-to-seek transcript sheet.
- [ ] Paparazzi snapshots updated/added for feed card with AI description, full-screen CC overlay,
      and transcript sheet.
- [ ] `./scripts/check-modular-boundaries.sh`, `./gradlew ktlintCheck`,
      `./gradlew testDebugUnitTest :feature:timeline:verifyPaparazziDebug` green.
- [ ] `core/database/AGENTS.md` and `feature/timeline/AGENTS.md` updated.
