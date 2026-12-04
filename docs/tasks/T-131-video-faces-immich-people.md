# T-131 — Video AI matches faces to Immich people (Immich ML embeddings, `ai/person/*` tags)

**Status:** ready  
**Component:** Picfort server (`face_match.py` new, `video_ai.py`, `photo_ai.py` tagger, `immich.py`)  
**Origin:** owner request (2026-12-05): the video AI should match faces in videos to the family's
Immich people; owner chose Immich ML embeddings + `ai/person/*` tags (2026-12-05)  
**Depends on:** T-122 (video AI keyframes), T-104 (per-member libraries), T-097/T-100 (tag chips & search)

## Summary

Immich recognizes faces on videos only on the extracted thumbnail (one frame). The video AI
already pulls three keyframes per video; send them to the family's **Immich machine-learning
service** (`POST /predict`, `facial-recognition` detection+recognition) — the same insightface
model Immich clusters people with — and match the returned face embeddings against reference
embeddings computed from each Immich person's face thumbnail. Matched people become Immich tags
`ai/person/<name>` on the video, so they show up in Details chips (T-097) and tag search (T-100)
with **zero app changes**. Everything stays on the home network.

## Design

### ML client (`face_match.py`)
- `POST {IMMICH_ML_URL}/predict`, multipart: `entries` = JSON
  `{"facial-recognition": {"detection": {"modelName": <model>, "options": {"minScore": 0.7}},
  "recognition": {"modelName": <model>}}}` and `image` = the JPEG bytes
  (contract copied from Immich's `machine-learning.repository.ts` `getFormData`/`detectFaces`).
  Response: `{"facial-recognition": [{"boundingBox", "embedding" (base64 float32), "score"}], ...}`.
- Model name default `buffalo_l` (Immich's default), env `IMMICH_ML_FACE_MODEL`.
- `IMMICH_ML_URL` empty = face matching off (worker otherwise unchanged). The URL passes the same
  `local_url_problem` check as Ollama (public address refuses, worker logs why); a new env row in
  README. `VIDEO_AI_FACE_MAX_DISTANCE` default `0.5` (Immich's clustering distance).
- Embeddings L2-normalized before cosine distance; a face matches a person when
  `1 - dot <= max_distance` and detection `score >= 0.7`. Best (nearest) person per face; a person
  is "in" the video when matched on any keyframe.

### Reference embeddings (per library owner)
- People are per Immich user: use the video owner's library client (server key for its own owner,
  member keys from T-104). Partner videos whose owner has no key: skipped, logged once.
- `ImmichClient` gains `people(size=...)` (`GET /api/people`, paginated) and
  `person_thumbnail(id)` (`GET /api/people/{id}/thumbnail`).
- For each person: ML-predict their face thumbnail, keep the largest face's embedding.
- Cache in `video_ai.db` **schema v3** (migration per ADR 0016): table
  `person_faces(owner_id, person_id, name, embedding, fetched_at)`; refresh a person's row when
  older than 24 h or missing; drop rows for people no longer listed.

### Matching & tagging in `VideoAiWorker.process()`
- After `media.keyframes(...)` (frames already in hand): predict faces per frame, match, collect
  the person set; tag the video with `ai/person/<name>` (name sanitized: no `/`, trimmed).
- `ImmichTagger` today only knows the fixed `ALL_AI_TAGS`; add `apply_named(asset_id, names)`
  (upserts exactly those names, extends its id cache, same 401/403 degradation and stale-id retry
  as `apply`) and `remove_named(asset_id, names)` for cleanup.
- On re-analysis (`/video-insights/<id>/retry`): read the asset's current tags (`asset_info`),
  remove `ai/person/*` tags not in the new match set, then apply the new set (pattern of T-103's
  old-Best removal).
- Face matching failures (ML down, 4xx) never blame the video: log and keep the transcript /
  description result, like the describer fallback.

### Out of scope (follow-ups)
- Person chips on the Videos feed/reel (needs app work; tags already searchable).
- Backfill of already-analyzed videos: they get matches on retry; a thumbnail-based bulk pass can
  be a later task.

## Acceptance criteria

- [ ] With `IMMICH_ML_URL` set, analyzed videos carry `ai/person/<name>` tags for people visible
      on the keyframes; names come from the owner's Immich people, never invented.
- [ ] Public ML URL refuses the worker with a logged reason; empty URL leaves video AI as today.
- [ ] Reference cache survives restarts (v3 migration), refreshes after 24 h, drops gone people.
- [ ] Retry replaces stale person tags; ML outage does not fail the video analysis.
- [ ] Unit tests: cosine matching/threshold, entries contract, migration, dynamic tagging,
      stale-tag removal, URL refusal; server suite green.
- [ ] ADR 0025 records the decision (Immich ML as the face model, tags as the surface).