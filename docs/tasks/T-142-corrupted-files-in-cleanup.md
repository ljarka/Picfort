# T-142 — Corrupted files in Clean up (Low quality) & Trash empty slots fix

**Status:** done (3a82f68)  
**Component:** Picfort server (`video_ai.py`, `photo_ai.py`, `app.py`, `API.md`), app (`:feature:timeline`)  
**Origin:** Videos that fail `ffprobe`/`ffmpeg` on both playback and original (`MediaError`) hit
`MAX_ATTEMPTS` and stop retrying, leaving broken files in Immich with no way to review or delete
them from the app. Separately, Trash showed empty squares for assets queued for permanent deletion
because `/api/search/metadata` does not serialize `status`.

## Design

- **Server (`video_ai.py`, v4 → v5; `photo_ai.py`, v7 → v8):**
  - `video_failures` and `photo_failures` gain `corrupted` and `dismissed` flags (`photo_failures`
    also gets `owner_id`).
  - Video AI marks `MediaError` failures as `corrupted = 1` and tags them `ai/cleanup/low-quality`
    once they hit `MAX_ATTEMPTS`; migration v4 → v5 backfills existing `ffprobe failed:` /
    `ffmpeg failed:` rows with `attempts >= 3`.
  - Photo AI marks unreadable previews (Pillow decode failure + analysis error, or HTTP 415/422/500
    from Immich preview) as `corrupted = 1` and tags them `ai/cleanup/low-quality` at `MAX_ATTEMPTS`.
  - `GET /photo-insights/cleanup?filter=low_quality` (and `all` / `corrupted`) returns the caller's
    corrupted videos and photos (`attempts >= MAX_ATTEMPTS`, `dismissed = 0`), with `is_video`,
    `category = "corrupted"`, `quality = 0`, and a human-readable `cleanup_reason`.
  - `GET /photo-insights/status` includes `corrupted_count` and adds it to `cleanup_count`.
  - `POST /photo-insights/<id>/dismiss` (Keep) enforces owner checks, dismisses the failure row, and
    removes `ai/cleanup/low-quality` in Immich; `DELETE /photo-insights/<id>` and
    `POST /photo-insights/delete-batch` (Trash) delete failure rows across both stores.
- **Android (`:feature:timeline`):**
  - `CleanupCandidateDto` reads `@SerialName("is_video")`; corrupted files appear directly in
    **Clean up → Low quality** with Keep, Trash, bulk Trash, and local-copy delete; thumbnail slot
    has a subtle container background for missing thumbnails.
  - `TrashViewModel` loads trashed assets via `GET /api/timeline/buckets?isTrashed=true` and
    `GET /api/timeline/bucket?isTrashed=true` (skipping `status == "deleted"`), matching Immich's
    own Trash view so pending-delete items never appear as empty squares.

## Acceptance criteria

- [x] Server tests: corrupted video/photo detection, `ai/cleanup/low-quality` tag & untag on Keep,
  v4 → v5 migration backfill, owner isolation, Trash/delete-batch, status counts (339 tests green).
- [x] Android unit tests (`CleanupSubtitleTest`, `TrashAssetsTest`) + Paparazzi (`cleanupCorrupted`).
- [x] `./scripts/check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
  `verifyPaparazziDebug`, `lintDebug` green.
