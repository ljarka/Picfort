# ADR 0022 — Dedicated Videos Feed (Instagram/TikTok) & Optional Server-Side Whisper + Ollama Video AI

**Status:** proposed (2026-12-04)

## Context

Picfort's Photos timeline mixes photos and videos in a justified grid, and videos only play once
opened in the general photo viewer. Browsing family videos feels much better in a dedicated
video-first view: an Instagram-style vertical feed with muted auto-play, expanding into a
TikTok-style full-screen vertical pager with sound.

Additionally, family videos often contain spoken memories, conversations, or events that are hard to
skim or remember from a single thumbnail. Running speech-to-text (Whisper) and multimodal
summarization on every phone would drain battery, duplicate work across family members, and require
shipping large models in the APK.

## Decision

1. **Entry point on Photos, inside `:feature:timeline`:**
   - A new **Videos** icon sits in `TimelineAppBar` next to Albums (consistent with `specs/roadmap.md`:
     new discovery screens open from the Photos tab, not a sixth bottom tab).
   - The Videos feed and full-screen vertical pager live inside `:feature:timeline` so they directly
     reuse `TimelineRepository`, `LocalImagesProvider`, `OkHttpClient`, Media3 `ExoPlayer`, and
     partner-trash rules without violating feature isolation (ADR 0011).
   - Source of videos: merged Immich + local phone videos (deduplicated like the timeline, excluding
     live-photo companion clips).

2. **Two-tier playback UX (Instagram feed → TikTok vertical pager, landscape-friendly):**
   - **Feed (`VideosFeedScreen`):** Vertical `LazyColumn` of video cards whose viewport matches each
     video's natural aspect ratio clamped to `4:5..16:9` (so horizontal 16:9 / 4:3 videos are never
     cropped). A single shared `ExoPlayer` auto-plays only the most visible card, **muted by
     default**, with a mute/unmute toggle. Cards show the thumbnail immediately while buffering,
     duration badge, date, and description/transcript preview.
   - **Full-screen (`VideoReelScreen`):** `VerticalPager` opened at the tapped video, handing off
     playback position and auto-playing **with audio on**. Uses `RESIZE_MODE_FIT` for landscape
     videos so nothing is cropped in portrait, and supports **landscape rotation** — both automatic
     sensor rotation and an explicit "Rotate / Fullscreen" button on horizontal videos (for phones
     with rotation lock enabled, restored to `UNSPECIFIED` on exit). In landscape, system bars hide
     (immersive mode) and chrome auto-hides on tap. Playback position and page index survive
     configuration changes without restarting from 0:00. Vertical swipe moves between videos;
     overlay shows title/description, expandable timestamped transcript (tap-to-seek), and toggleable
     live captions (CC).

3. **Optional server-side Whisper + Ollama worker (`picfort-server/video_ai.py`):**
   - Follows the same opt-in pattern as Photo AI (ADR 0019) and per-member Immich API keys
     (ADR 0020): configured exclusively via server environment variables (`WHISPER_URL`,
     `WHISPER_MODEL`, `WHISPER_LANGUAGE`, `VIDEO_AI_BATCH_SIZE`, `VIDEO_AI_INTERVAL_MINUTES`,
     `VIDEO_AI_ACTIVE_HOURS`, `VIDEO_AI_MAX_DURATION_SECONDS`).
   - **Transcription runs on a local Whisper model, never a cloud service** (owner decision
     2026-12-04). Like Ollama, the model runs **on the host**, not in the container: whisper.cpp's
     `whisper-server` with a ggml model (default `large-v3-turbo`, good for Polish), which uses the
     GPU (Metal on Apple Silicon; Docker on a Mac has no GPU access). `picfort-server` sends the
     audio to `POST {WHISPER_URL}/inference` (`response_format=verbose_json`), e.g.
     `WHISPER_URL=http://host.docker.internal:8178`. The image gets no Python ML packages and no
     model weights.
   - The worker **refuses a `WHISPER_URL` that resolves to a public address** (allowed: loopback,
     private and link-local ranges, `host.docker.internal`, single-label hostnames), so family audio
     cannot leave the home network by a configuration mistake. It logs why and stays disabled.
   - Transcription and Ollama share the host's GPU: the worker handles one video at a time
     (Whisper first, then Ollama), only within `VIDEO_AI_ACTIVE_HOURS`.
   - `picfort-server` includes `ffmpeg` to extract 16 kHz mono audio for Whisper and 1–3 keyframes
     from Immich's transcoded playback stream (falling back to original).
   - When `OLLAMA_URL` and `OLLAMA_MODEL` are also configured, Ollama combines the keyframes and
     Whisper transcript into a concise `summary` (1-line title) and `description` (2–3 sentences).
     When Ollama is unset, Whisper-only transcription still works.
   - **Automatic write-back to Immich descriptions:** When `VIDEO_AI_WRITE_IMMICH_DESCRIPTION` is
     enabled (default `true`) and the asset's current Immich description (`exifInfo.description`) is
     empty, the worker writes the generated AI description (or cleaned transcript when Ollama is
     unset) back to Immich via `PUT /api/assets/{id}` (`{"description": ...}`). Existing manual
     descriptions in Immich are **never overwritten**. If the API key lacks `asset.update` (403),
     the worker logs a warning and still stores the result in `video_ai.db`.
   - When `WHISPER_URL` is unset (or rejected as non-local), the worker is completely disabled.

4. **Dedicated SQLite cache (`video_ai.db`) & Android Room cache:**
   - Server results live in `video_ai.db` (`VideoAiStore(SqliteStore)` with migrations per ADR 0016):
     transcript text, timestamped segments JSON, language, AI summary/description, model names,
     and failure tracking (skip after 3 failed attempts, matching ADR 0019).
   - The Android app remains AI-agnostic: it fetches insights via `/video-insights/*` when a Picfort
     server is configured, caches them in Room (`video_insights` table with migration), and falls
     back gracefully to Immich descriptions and plain metadata when unavailable.

## Consequences

- Zero impact on installs without Whisper or Ollama; the Videos screen works out of the box with
  Immich + local videos.
- `picfort-server` Docker image gains `ffmpeg` (lightweight CLI dependency, no Python ML packages).
- Video AI needs one more host service next to Ollama (`whisper-server` + a ~1.6 GB model); the
  install guide documents it. Audio never leaves the family's own machines.
- Single shared `ExoPlayer` keeps memory and MediaCodec usage predictable while scrolling the feed.
- Timestamped Whisper segments unlock both synced live captions (CC) and tap-to-seek transcripts.
- Writing AI descriptions back to Immich makes spoken video content searchable in Immich itself
  while preserving any manual descriptions written by family members.
