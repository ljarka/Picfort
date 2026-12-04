# T-122 — Video AI worker on `picfort-server`: Whisper transcription & Ollama descriptions

**Status:** ready ([ADR 0022](../decisions/0022-video-ai-whisper-and-feed.md))  
**Component:** Picfort server (`picfort-server/`)  
**Origin:** Owner request 2026-12-04.

## Summary

Add an optional background video analysis worker to `picfort-server` that transcribes Immich videos
with a **local Whisper model running on the host** (whisper.cpp `whisper-server`, like Ollama; never a
cloud service, owner decision 2026-12-04) and optionally generates
a concise title and description with Ollama (using the transcript and extracted keyframes). Results
are stored in `video_ai.db` and served over `/video-insights/*`.

## Items

### 1. Storage (`picfort-server/video_ai.py`, `VideoAiStore(SqliteStore)`)
- Database path: `VIDEO_AI_DB_PATH` (default `video_ai.db` / `/data/video_ai.db` in Docker).
- Schema v1 with `MIGRATIONS = {}` (added to `test_every_store_has_migrations_...`, ADR 0016):
  - `video_insights`: `asset_id` (PK), `owner_id`, `status` (`done` | `no_audio` | `too_long`),
    `language`, `transcript`, `segments_json` (JSON array of `{"start": float, "end": float, "text": str}`),
    `summary`, `description`, `duration_sec`, `model_whisper`, `model_llm`, `created_at`,
    `updated_at`.
  - `video_failures`: `asset_id` (PK), `owner_id`, `attempts`, `last_error`, `updated_at` (skip
    after 3 failed attempts, matching ADR 0019).
  - `worker_state`: cursor/page per owner so the worker steadily covers the full video library.

### 2. Configuration & Docker (`Dockerfile`, `.env.example`)
- Install `ffmpeg` in `picfort-server/Dockerfile` (`apt-get install -y --no-install-recommends ffmpeg`).
- Optional environment variables (documented in `.env.example`):
  - `WHISPER_URL` (e.g., `http://host.docker.internal:8178`) — the host's whisper.cpp
    `whisper-server`. When empty, the video AI worker is completely disabled. A URL whose host
    resolves to a public address is **rejected** (worker disabled, reason logged and shown in
    `/video-insights/status`); allowed: loopback, private (RFC 1918 / ULA), link-local,
    `host.docker.internal`, single-label hostnames.
  - `WHISPER_MODEL` (optional label stored in `model_whisper`, default `large-v3-turbo`; the model
    itself is chosen when `whisper-server` starts).
  - `WHISPER_TIMEOUT_SECONDS` (default `900`; one request per video, long clips take a while).
  - `WHISPER_LANGUAGE` (optional ISO code e.g. `pl`; omit for auto-detect).
  - `VIDEO_AI_BATCH_SIZE` (default `5`).
  - `VIDEO_AI_INTERVAL_MINUTES` (default `30`).
  - `VIDEO_AI_ACTIVE_HOURS` (defaults to `OLLAMA_ACTIVE_HOURS` if unset).
  - `VIDEO_AI_MAX_DURATION_SECONDS` (default `600`; longer videos marked `too_long` and skipped).
  - `VIDEO_AI_WRITE_IMMICH_DESCRIPTION` (default `true`; writes AI description to Immich via
    `PUT /api/assets/{id}` when `exifInfo.description` is empty; requires `asset.update` on the
    Immich API key).

### 3. Media extraction, Whisper & Ollama pipeline (`VideoAiWorker`)
- Iterates over configured Immich libraries (main `IMMICH_API_KEY` + per-member keys from
  `photo_ai` / ADR 0020), querying Immich `POST /api/search/metadata` with `type: "VIDEO"`.
- For each unanalyzed video:
  1. Stream Immich's transcoded playback video (`/api/assets/{id}/video/playback`, fallback to
     `/api/assets/{id}/original`) into a temporary file, always cleaned up in `finally`.
  2. Use `ffmpeg` to extract 16 kHz mono audio (`wav`/`mp3`). If the video has no audio stream,
     record empty transcript (`no_audio` unless Ollama still describes the frames).
  3. Send the WAV to `POST {WHISPER_URL}/inference` (multipart `file`, `response_format=verbose_json`,
     `temperature=0`, `language` if configured, else `auto`) → parse `text`, `language`, and
     timestamped `segments` (`start`/`end` in seconds). One video at a time: Whisper, then Ollama
     (they share the host GPU).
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
  6. Save into `video_insights`. Transient network errors (Whisper/Immich unreachable) pause the
     batch without burning per-asset retry counts; per-asset decode/corrupt errors increment
     `video_failures`.

### 4. HTTP API (`picfort-server/app.py`, `API.md`, `/dashboard/data`)
- All `/video-insights/*` endpoints use standard family auth (Immich token + optional
  `PICFORT_API_KEY`) and enforce `owner_id` isolation (caller's own assets; if partner-shared
  lookup is needed, verify access or allow batch lookup for visible assets).
- `GET /video-insights/status`: `{"enabled": bool, "whisper_configured": bool, "ollama_configured": bool, "analyzed_count": int, "failed_count": int}`.
- `POST /video-insights/batch`: `{"asset_ids": [...]}` (max 200) → `{"items": {asset_id: {"status", "language", "summary", "description", "transcript", "segments": [...]}}}`.
- `GET /video-insights/<asset_id>`: single video insight (`404` if not analyzed yet).
- `POST /video-insights/<asset_id>/retry`: clears failure/existing row for the owner so the worker
  re-processes it on the next cycle.
- Add video AI coverage summary to `/dashboard/data` and `/dashboard` page.

## Acceptance criteria

- [ ] `VideoAiStore` schema v1 + migration test green.
- [ ] `pytest` unit tests cover: disabled worker when `WHISPER_URL` is unset, rejected public
      `WHISPER_URL` (private, loopback and `host.docker.internal` accepted), `ffmpeg` extraction
      (with and without audio stream), Whisper `verbose_json` parsing, Ollama summary/description
      generation, Whisper-only fallback (no Ollama), Immich description write-back (writes when
      empty, skips when manual description exists, tolerates 403 missing `asset.update`),
      retry/failure cap (3 attempts), `too_long` skip, and all `/video-insights/*` endpoints
      including auth & `owner_id` isolation.
- [ ] `picfort-server/API.md` and `picfort-server/.env.example` updated.
- [ ] Host setup documented (README / `INSTALL.md` optional section, next to Ollama):
      `brew install whisper-cpp`, download `ggml-large-v3-turbo.bin`, run
      `whisper-server -m <model> --host 127.0.0.1 --port 8178` (e.g. as a `launchd` agent);
      checked once with a real Polish clip on the owner's Mac.
- [ ] Docker image builds cleanly with `ffmpeg`.
