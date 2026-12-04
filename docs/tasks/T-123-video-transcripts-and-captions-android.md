# T-123 — Video descriptions, transcripts & live captions in Android Videos screen

**Status:** done (c0ebda3; depends on T-121, T-122; [ADR 0022](../decisions/0022-video-ai-whisper-and-feed.md))  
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

- [x] Room migration 27→28 (`MIGRATION_27_28`: `video_insights` table, `remote_asset_exif.description`)
      keeps the cache: checked on the emulator by installing over the previous build (435 synced
      assets kept, version 28, no crash). The project has no Room migration test setup
      (no Robolectric / `room-testing`, schemas not exported), so there is no unit test for it.
- [x] Unit tests cover `fetchInsightsInChunks` batching (200 distinct ids) & 404 fallback, segments
      JSON parsing and the Room round trip, `activeCaptionAt` edge cases (pauses, ends, empty),
      `withInsights` (AI description wins, Immich fallback, phone videos), search (case, Polish
      accents, every word), and the Immich `description` from `AssetExifV1`.
- [x] Feed cards render AI title/description with the Immich description as fallback; without a
      Picfort server nothing is asked and the screen works as before.
- [x] Full-screen viewer: CC toggle (remembered), live captions, transcript sheet with tap-to-seek —
      checked on the emulator against the test server with one seeded insight.
- [x] Paparazzi: feed card with AI description, search without results, full-screen CC overlay,
      transcript list.
- [x] `./scripts/check-modular-boundaries.sh`, `./gradlew ktlintCheck`,
      `./gradlew testDebugUnitTest verifyPaparazziDebug lintDebug` green.
- [x] `core/database/AGENTS.md` and `feature/timeline/AGENTS.md` updated.

## Notes

- DAO: `observeAll`, `upsertAll`, `observeVideoDescriptions`. Search runs in memory over the merged
  list (`filterVideos`), so it ignores Polish accents, which SQLite `LIKE` would not.
- Immich descriptions come with `AssetExifV1` from now on; EXIFs synced before this version get
  theirs at the next change or full re-sync. AI descriptions written by the server arrive both ways.
- `PHOTO_AI_KEY_PERMISSIONS` now includes `asset.update`: keys created from now on let the server
  fill members' empty video descriptions; older member keys keep working without it.
- No Maestro flow added: the test server has no API to create video insights; the device check
  seeded one row in the test server's `video_ai.db` and removed it afterwards.
