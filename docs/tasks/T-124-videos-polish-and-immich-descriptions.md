# T-124 — Videos: feed polish, and descriptions only in Immich

**Status:** done (4c2f48c)  
**Component:** Android (`:feature:timeline`, `:core:database`, `:core:ui`), Picfort server (`video_ai.py`)  
**Origin:** owner request (2026-12-04), while using the Videos screen (T-121/T-123)  
**Depends on:** T-121 (Videos feed), T-122 (video AI), T-123 (insights cache)

## Summary

1. **Feed cards carry more information** instead of growing the video itself: the Immich
   description under the card (already there) plus a **location line** (city, state, country from
   the synced EXIF). Non-playing thumbnails are **dimmed** so the auto-playing card keeps the eye.
2. **Auto-play starts at the top**: the topmost card at least half visible plays; when none is,
   the most visible one (never a middle card by center proximity).
3. **Blurred backdrop**: where a FIT video leaves the thumbnail visible (portrait video in a 4:5
   feed card, portrait video on a landscape screen), the thumbnail behind is small and blurred,
   not a sharp photo.
4. **Full-screen pager**: the progress bar becomes a hairline (2 dp, drag/tap to seek, a small
   thumb only while dragging, no time labels); the **Share action is removed** (the owner does
   not share videos).
5. **Descriptions live only in Immich** (owner decision): the video AI writes its title +
   description into the asset's Immich description (as T-122 already did when empty) and no
   longer keeps a copy in `video_ai.db`; `/video-insights/*` serves transcripts only. The app
   shows the description synced from Immich EXIF: its first paragraph is the bold title, the
   rest the description text. `video_ai.db` keeps transcripts/segments (Immich has no place for
   timed captions).

## Design

- Server: `VideoAiStore` schema v2 drops `summary`/`description` (migration, `.v1.bak` keeps the
  old copies); `save()`/`_row_json` lose the fields; dashboard "Described" counts `model_llm != ''`.
  A failed Immich write (key without `asset.update`) now means the description is not stored at
  all — the warning says so.
- Sync: `SyncAssetExifDto`/`RemoteAssetExifEntity` gain `city`, `state`, `country` (Immich's
  `AssetExifV1` carries them); Room v29 adds the columns and recreates the `video_insights`
  cache without `summary`/`description` (both refill on the next sync / Videos visit).
- App: `VideoInsightsDao.observeVideoLocations()`; `withInsights` takes the description only
  from Immich (`splitVideoDescription`: first paragraph = title) and the location map;
  `pickActiveFeedVideoIndex` = topmost ≥50% visible, fallback most visible; `ReelScrubber`
  (Canvas) replaces the Material Slider; `ic_location` in `:core:ui`.

## Acceptance criteria

- [x] Feed: location line under a video with EXIF place; description below; inactive thumbnails dimmed.
- [x] The topmost (half-)visible video auto-plays; scrolling moves playback down from the top.
- [x] No sharp thumbnail beside a FIT video (feed card, landscape screen) — blurred backdrop.
- [x] Full-screen: hairline progress, seek by drag/tap; no Share button; Details/Trash/CC stay.
- [x] Video AI descriptions appear in Immich (empty descriptions only) and nowhere else;
      the app shows them after the EXIF sync; transcripts/CC unchanged.
- [x] `video_ai.db` migration keeps transcripts; Room v29 migration keeps the timeline cache.
- [x] Unit + Paparazzi tests green; server tests green.

Device verification of playback/blur on a phone is a nice-to-have follow-up (no Maestro flow for
the Videos screen yet); the rules above are covered by unit tests and snapshots.

## Notes

- Immich recognizes faces on videos only on the extracted thumbnail frame (one frame), not the
  whole video — person search already finds such videos (T-057).
- "Best videos" (LLM quality/interest scoring like T-103 for photos) is filed separately.