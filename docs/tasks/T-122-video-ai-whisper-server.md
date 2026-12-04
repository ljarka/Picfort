# T-122 — Video AI worker on `picfort-server`: transcription & descriptions in Ollama

**Status:** done (4bb1c66, [ADR 0022](../decisions/0022-video-ai-whisper-and-feed.md))  
**Component:** Picfort server (`picfort-server/`)  
**Origin:** Owner request 2026-12-04.

## Summary

Add an optional background video analysis worker to `picfort-server` that transcribes Immich videos
with a **local speech model in the family's Ollama** (`gemma4:e4b` through
`/v1/audio/transcriptions`; never a cloud service, owner decisions 2026-12-04) and optionally generates
a concise title and description with Ollama (using the transcript and extracted keyframes). Results
are stored in `video_ai.db` and served over `/video-insights/*`.

## Items

### 1. Storage (`picfort-server/video_ai.py`, `VideoAiStore(SqliteStore)`)
- Database path: `VIDEO_AI_DB_PATH` (default `video_ai.db` / `/data/video_ai.db` in Docker).
- Schema v1 with `MIGRATIONS = {}` (added to `test_every_store_has_migrations_...`, ADR 0016):
  - `video_insights`: `asset_id` (PK), `owner_id`, `status` (`done` | `no_audio` | `too_long`),
    `language`, `transcript`, `segments_json` (JSON array of `{"start": float, "end": float, "text": str}`),
    `summary`, `description`, `duration_sec`, `model_transcribe`, `model_llm`, `created_at`,
    `updated_at`.
  - `video_failures`: `asset_id` (PK), `owner_id`, `attempts`, `last_error`, `updated_at` (skip
    after 3 failed attempts, matching ADR 0019).
  - `worker_state`: cursor/page per owner so the worker steadily covers the full video library.

### 2. Configuration & Docker (`Dockerfile`, `.env.example`)
- Install `ffmpeg` in `picfort-server/Dockerfile` (`apt-get install -y --no-install-recommends ffmpeg`).
- Optional environment variables (documented in `.env.example`):
  - `VIDEO_AI_TRANSCRIBE_MODEL` (e.g. `gemma4:e4b`, `gemma4:e4b-mlx` on Apple Silicon) — an
    audio-capable Ollama model. When empty, the video AI worker is completely disabled.
  - `VIDEO_AI_TRANSCRIBE_URL` (default `OLLAMA_URL`) — any local OpenAI-compatible
    `/v1/audio/transcriptions` server. This URL and `OLLAMA_URL` (when descriptions are on) are
    **rejected** when their host resolves to a public address (worker off, reason logged and shown
    in `/video-insights/status` and the dashboard); allowed: loopback, private (RFC 1918 / ULA),
    link-local, CGNAT, `host.docker.internal`, single-label and home-network names.
  - `VIDEO_AI_LANGUAGE` (optional ISO code e.g. `pl`; sent to the model and used for descriptions).
  - `VIDEO_AI_TRANSCRIBE_TIMEOUT_SECONDS` (default `120`, per piece of a few seconds).
  - `VIDEO_AI_BATCH_SIZE` (default `5`).
  - `VIDEO_AI_INTERVAL_MINUTES` (default `30`).
  - `VIDEO_AI_ACTIVE_HOURS` (defaults to `OLLAMA_ACTIVE_HOURS` if unset).
  - `VIDEO_AI_MAX_DURATION_SECONDS` (default `600`; longer videos marked `too_long` and skipped).
  - `VIDEO_AI_WRITE_IMMICH_DESCRIPTION` (default `true`; writes AI description to Immich via
    `PUT /api/assets/{id}` when `exifInfo.description` is empty; requires `asset.update` on the
    Immich API key).

### 3. Media extraction, transcription & description pipeline (`VideoAiWorker`)
- Iterates over configured Immich libraries (main `IMMICH_API_KEY` + per-member keys from
  `photo_ai` / ADR 0020), querying Immich `POST /api/search/metadata` with `type: "VIDEO"`.
- For each unanalyzed video:
  1. Stream Immich's transcoded playback video (`/api/assets/{id}/video/playback`, fallback to
     `/api/assets/{id}/original`) into a temporary file, always cleaned up in `finally`.
  2. Use `ffmpeg` to extract 16 kHz mono WAV. If the video has no audio stream, record an empty
     transcript (`no_audio`; Ollama may still describe the frames).
  3. Find pauses with ffmpeg `silencedetect` (-35 dB, ≥0.35 s), cut the WAV at the pause nearest to
     ~7 s (pieces of 3–15 s; a hard cut at 15 s without a pause), skip pieces that are ≥90% silence,
     and send each piece to `POST {VIDEO_AI_TRANSCRIBE_URL}/v1/audio/transcriptions` (`model`,
     `response_format=json`, `temperature=0`, `language` if set). Each non-empty answer is one
     segment `{start, end, text}`: Ollama itself gives one segment per ≤30 s, too coarse for captions.
     A 404 / "does not support audio input" answer means the server's setup is wrong: the batch
     stops without counting against the video.
  4. If `OLLAMA_URL` and `OLLAMA_MODEL` are configured: extract 1–3 evenly spaced JPEG keyframes
     (max 512 px) via `ffmpeg`, send keyframes + transcript (truncated safely) to Ollama with a
     structured JSON schema (`{"summary": str, "description": str}`), asking for a concise title
     and 2–3 sentence family-friendly description in the detected/configured language.
  5. **Write description back to Immich (`PUT /api/assets/{id}`):** When
     `VIDEO_AI_WRITE_IMMICH_DESCRIPTION=true`, check the asset's current `exifInfo.description`.
     If it is empty/blank and we produced a non-empty AI description (format: `summary` +
     `description`, or transcript fallback when Ollama is unset), update Immich using the owner's
     API key (`{"description": text}`). Never overwrite a non-empty manual description. Record
     `immich_description_written` (`0`/`1`) in `video_insights`; on `403` (key lacks `asset.update`),
     log once and keep going.
  6. Save into `video_insights`. Transient network errors (Ollama/Immich unreachable) pause the
     batch without burning per-asset retry counts; per-asset decode/corrupt errors increment
     `video_failures`.

### 4. HTTP API (`picfort-server/app.py`, `API.md`, `/dashboard/data`)
- All `/video-insights/*` endpoints use standard family auth (Immich token + optional
  `PICFORT_API_KEY`) and enforce `owner_id` isolation (caller's own assets; if partner-shared
  lookup is needed, verify access or allow batch lookup for visible assets).
- `GET /video-insights/status`: `{"enabled": bool, "transcription_configured": bool, "ollama_configured": bool, "analyzed_count": int, "failed_count": int}`.
- `POST /video-insights/batch`: `{"asset_ids": [...]}` (max 200) → `{"items": {asset_id: {"status", "language", "summary", "description", "transcript", "segments": [...]}}}`.
- `GET /video-insights/<asset_id>`: single video insight (`404` if not analyzed yet).
- `POST /video-insights/<asset_id>/retry`: clears failure/existing row for the owner so the worker
  re-processes it on the next cycle.
- Add video AI coverage summary to `/dashboard/data` and `/dashboard` page.

## Acceptance criteria

- [x] `VideoAiStore` schema v1 + migration test green.
- [x] Unit tests (`tests/test_video_ai.py`, unittest like the rest of the suite) cover: disabled
      worker without a speech model, rejected public transcription/Ollama URL (private, loopback and
      `host.docker.internal` accepted), real `ffmpeg` extraction, pauses and keyframes (with and
      without an audio stream), cutting at pauses and skipping silent pieces, the Ollama
      transcription request (missing/no-audio model is a setup problem, timeouts count against the
      video), Ollama summary/description generation, transcript-only fallback, Immich description
      write-back (writes when empty, skips a manual description, tolerates 403 missing
      `asset.update`), failure cap (3 attempts), `too_long` skip, and all `/video-insights/*`
      endpoints including auth & owner isolation.
- [x] `picfort-server/API.md`, `.env.example` and README (Video AI section, variables) updated.
- [x] Checked against the owner's Ollama 0.40.18 with `gemma4:e4b-mlx`: a 72 s Polish recording
      became 11 sentence-long segments in 3.8 s (one word misheard).
- [x] Docker image builds with `ffmpeg` (Debian package; `ffprobe` and the server modules checked
      inside the container). It grows from 269 MB to 854 MB, accepted by the owner (ADR 0022).
