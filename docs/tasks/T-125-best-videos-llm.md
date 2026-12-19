# T-125 — Best videos: LLM picks the good and interesting ones

**Status:** done (`5ab3ba1`)  
**Component:** Picfort server (`video_ai.py`), Android (`:core:database`, `:feature:timeline` Videos screen)  
**Origin:** owner question (2026-12-04): can an LLM detect good-quality, interesting videos?  
**Depends on:** T-122 (video AI worker), T-124 (descriptions only in Immich), T-139 (3–8 keyframes)

## Summary

Like the photo AI's stricter "Best" (T-103), the video AI scores each analyzed video for
**quality** (sharp, well-lit, clear framing — not a pocket recording) and **interest** (a moment
worth replaying: milestones, celebrations, funny lines, scenic highlights). The best videos get
an Immich tag (`ai/best/video`), are stored in `video_ai.db` and returned by `/video-insights/*`,
and surface through an `All` / `Best` filter chip row on the Videos screen — without any cloud
service.

## Design

### Server (`picfort-server/video_ai.py`)

- Scoring rides the existing Ollama `/api/chat` description call (3–8 keyframes from T-139 +
  transcript), adding `quality` (1–5), `interest` (1–5) and selective `is_best` (boolean) to
  `DESCRIPTION_SCHEMA` and `DESCRIPTION_PROMPT` — zero extra Ollama pass.
- Strict gate `is_best_video(quality, interest, best_flag, duration_sec)`:
  `best_flag` is True, `quality >= 4`, `interest >= 4`, and duration is unknown or `>= 2.0` s.
- `video_ai.db` schema v6 → v7 (additive migration): adds `quality`, `interest`, `is_best` to
  `video_insights`; `/video-insights/batch` and `/video-insights/<id>` return them;
  `dashboard_stats()` adds `best`.
- Immich tagging: applies `ai/best/video` when `is_best` is True, removes it when False (errors
  are logged and never fail the video's insight).

### Android (`:core:database`, `:feature:timeline`)

- Room `ImagesDatabase` v29 → v30 (`MIGRATION_29_30`): adds `isBest` (`INTEGER NOT NULL DEFAULT 0`)
  to `video_insights` (`VideoInsightEntity`).
- `VideoInsightDto` reads `is_best`; `VideoItem.isBest` is populated from the cached insight
  (partner videos included, matching `/video-insights/batch`).
- `VideosFeedScreen`: shows an `All` / `★ Best` `FilterChip` row above the feed when at least one
  video is marked best (or while `Best` is active); `filterVideos(videos, query, bestOnly)` combines
  cleanly with search.

## Acceptance criteria

- [x] Server tests: `is_best_video` thresholds & min duration, `VideoDescriber` schema/scoring,
      `ai/best/video` tagging/removal in `VideoAiWorker`, `v6 → v7` schema migration.
- [x] Android tests: `filterVideos` with `bestOnly` + search query, Paparazzi `videosFeedBestFilter`.
- [x] All checks green (`check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
      `verifyPaparazziDebug`, `lintDebug`, Python server unittest suite).
