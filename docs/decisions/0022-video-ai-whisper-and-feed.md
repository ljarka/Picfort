# ADR 0022 — Dedicated Videos Feed (Instagram/TikTok) & Optional Local Speech-to-Text + Ollama Video AI

**Status:** proposed (2026-12-04)

## Context

Picfort's Photos timeline mixes photos and videos in a justified grid, and videos only play once
opened in the general photo viewer. Browsing family videos feels much better in a dedicated
video-first view: an Instagram-style vertical feed with muted auto-play, expanding into a
TikTok-style full-screen vertical pager with sound.

Additionally, family videos often contain spoken memories, conversations, or events that are hard to
skim or remember from a single thumbnail. Running speech-to-text and multimodal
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

3. **Optional server-side video AI worker (`picfort-server/video_ai.py`), all in the family's Ollama:**
   - Follows the same opt-in pattern as Photo AI (ADR 0019) and per-member Immich API keys
     (ADR 0020): configured only via server environment variables (`VIDEO_AI_TRANSCRIBE_MODEL`,
     `VIDEO_AI_TRANSCRIBE_URL`, `VIDEO_AI_LANGUAGE`, `VIDEO_AI_BATCH_SIZE`,
     `VIDEO_AI_INTERVAL_MINUTES`, `VIDEO_AI_ACTIVE_HOURS`, `VIDEO_AI_MAX_DURATION_SECONDS`).
   - **Transcription runs on a local model, never a cloud service** (owner decisions 2026-12-04:
     no cloud speech API such as ElevenLabs Scribe; use Ollama). Ollama's OpenAI-compatible
     `POST /v1/audio/transcriptions` with an audio-capable model, `gemma4:e4b` (`gemma4:31b` has no
     audio encoder). Checked on the owner's Ollama 0.40.18 with `gemma4:e4b-mlx`: Polish speech
     transcribed correctly, 72 s of audio in about 4 s. No extra service: the URL defaults to
     `OLLAMA_URL`; any other local OpenAI-compatible speech server (e.g. whisper.cpp) can be set in
     `VIDEO_AI_TRANSCRIBE_URL`. Community "whisper" uploads in the Ollama library don't take audio.
   - **Captions from pauses.** Ollama returns one segment per ≤30 s chunk (no
     `timestamp_granularities`), too coarse for live captions. The worker finds pauses with ffmpeg's
     `silencedetect`, cuts the 16 kHz WAV at the pause nearest to ~7 s (3–15 s per piece), skips
     pieces that are ≥90% silence, and transcribes each piece alone: every piece becomes a segment
     with its own start and end. Cutting at pauses also avoids mangled words at piece edges.
   - The worker **refuses a transcription or Ollama URL that resolves to a public address**
     (allowed: loopback, private, link-local and CGNAT ranges, `host.docker.internal`, single-label
     and home-network names), so family audio and frames cannot leave home by a configuration
     mistake. It logs why, the dashboard shows it, and the worker stays off.
   - A missing speech model or one without audio input (Ollama 404/400) stops the batch without
     counting against the video. The worker handles one video at a time, only within
     `VIDEO_AI_ACTIVE_HOURS` (defaults to `OLLAMA_ACTIVE_HOURS`), so it shares the GPU with Photo AI.
   - `picfort-server` includes `ffmpeg` to extract 16 kHz mono audio, find pauses and take 1–3
     keyframes from Immich's transcoded playback stream (falling back to the original).
   - When `OLLAMA_MODEL` is also configured, Ollama combines the keyframes and the transcript into a
     concise `summary` (1-line title) and `description` (2–3 sentences). Without it, transcription
     alone still works.
   - **Automatic write-back to Immich descriptions:** When `VIDEO_AI_WRITE_IMMICH_DESCRIPTION` is
     enabled (default `true`) and the asset's current Immich description (`exifInfo.description`) is
     empty, the worker writes the generated AI description (or the transcript when there is no
     description model) back to Immich via `PUT /api/assets/{id}` (`{"description": ...}`). Existing
     manual descriptions in Immich are **never overwritten**. If the API key lacks `asset.update`
     (403), the worker logs a warning once and still stores the result in `video_ai.db`
      (amended by [ADR 0023](0023-video-descriptions-only-in-immich.md): descriptions are no longer
      stored in `video_ai.db`, so a failed write-back means the description is not kept).
   - When `VIDEO_AI_TRANSCRIBE_MODEL` is unset (or a URL is rejected as non-local), the worker is off.

4. **Dedicated SQLite cache (`video_ai.db`) & Android Room cache:**
   - Server results live in `video_ai.db` (`VideoAiStore(SqliteStore)` with migrations per ADR 0016):
     transcript text, timestamped segments JSON, language, AI summary/description, model names,
     and failure tracking (skip after 3 failed attempts, matching ADR 0019)
      (amended by [ADR 0023](0023-video-descriptions-only-in-immich.md): summary/description live
      only in Immich; the store keeps transcripts and bookkeeping).
   - The Android app remains AI-agnostic: it fetches insights via `/video-insights/*` when a Picfort
     server is configured, caches them in Room (`video_insights` table with migration), and falls
     back gracefully to Immich descriptions and plain metadata when unavailable.

## Consequences

- Zero impact on installs without the video AI settings; the Videos screen works out of the box with
  Immich + local videos.
- `picfort-server` Docker image gains `ffmpeg` from Debian (no Python ML packages, no model weights).
- Video AI needs no new service: one more model in Ollama (`ollama pull gemma4:e4b`, ~9.5 GB).
  Audio and keyframes never leave the family's own machines.
- Debian's `ffmpeg` grows the image from 269 MB to 854 MB, accepted by the owner (2026-12-04): the
  layer sits before the code, so app updates don't download it again, and Debian patches it. Static
  binaries from a third-party image (~+100 MB) were rejected as one more supply-chain dependency.
- Single shared `ExoPlayer` keeps memory and MediaCodec usage predictable while scrolling the feed.
- Pause-cut transcript segments (a few seconds each) unlock both synced live captions (CC) and
  tap-to-seek transcripts.
- Writing AI descriptions back to Immich makes spoken video content searchable in Immich itself
  while preserving any manual descriptions written by family members.
