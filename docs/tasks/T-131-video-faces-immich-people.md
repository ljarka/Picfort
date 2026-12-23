# T-131 — Video AI matches faces to Immich people (Immich ML embeddings, `ai/person/*` tags)

**Status:** done (3b39049)  
**Component:** Picfort server (`face_match.py` new, `video_ai.py`, `photo_ai.py` tagger, `immich.py`)  
**Origin:** owner request (2026-12-05): the video AI should match faces in videos to the family's
Immich people; owner chose Immich ML embeddings + `ai/person/*` tags (2026-12-05)  
**Depends on:** T-122 (video AI keyframes), T-104 (per-member libraries), T-097/T-100 (tag chips & search)

## Summary

Immich recognizes faces on videos only on the extracted thumbnail (one frame). The video AI
already pulls three keyframes per video; **the describing LLM first answers whether any frame
shows a human face at all** (extra boolean in its existing JSON answer — no extra call). Only
videos it marks get the `ai/face` tag and go to the family's **Immich machine-learning service**
(`POST /predict`, `facial-recognition` detection+recognition) — the same insightface model Immich
clusters people with — where face embeddings are matched against reference embeddings computed
from each Immich person's own photos. Matched people become Immich tags `ai/person/<name>`
on the video, so they show up in Details chips (T-097) and tag search (T-100) with **zero app
changes**. Everything stays on the home network.

## Design

### Face gate: the LLM decides first (owner idea, 2026-12-05)
- `DESCRIPTION_SCHEMA` gains `"has_face": {"type": "boolean"}` (required); the prompt asks:
  true when a human face is clearly visible in any of the frames, else false. Presence is a much
  easier judgement for a VLM than identity, so it makes a cheap filter.
- `has_face` is stored in `video_ai.db` (v3 column on `video_insights`) and mirrored as the Immich
  tag **`ai/face`** (searchable: "videos with faces"); on retry a false answer removes the tag.
- **Only `has_face` videos go to ML recognition.** No describer (`OLLAMA_MODEL` unset) or a failed
  describer answer = no gate answer = no face matching that run (transcript/description unaffected);
  retry re-runs the gate. Face-less videos cost zero ML calls.
- Known trade-off: a face visible only between the three keyframes, or missed by the VLM, skips
  recognition — accepted by the owner as the price of the gate.

### ML client (`face_match.py`)
- `POST {IMMICH_ML_URL}/predict`, multipart: `entries` = JSON
  `{"facial-recognition": {"detection": {"modelName": <model>, "options": {"minScore": 0.7}},
  "recognition": {"modelName": <model>}}}` and `image` = the JPEG bytes
  (contract copied from Immich's `machine-learning.repository.ts` `getFormData`/`detectFaces`).
  Response: `{"facial-recognition": [{"boundingBox", "embedding" (JSON text, `"[0.01,-0.03,...]"`), "score"}], ...}`.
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
- `ImmichClient` gains `people(size=...)` (`GET /api/people`), `person_photos(id)` (metadata search)
  and `face_boxes(asset, person)` (`GET /api/faces`, `face.read`).
- For each named person: ML-predict up to 6 of their newest photos, take the face in Immich's box
  for them (IoU ≥ 0.5), keep the most typical one. Without `face.read` on the key: the face that
  recurs across the photos; nobody when two people recur equally often.
- Changed 2026-12-24: the first version used the person's face thumbnail. It is cropped so tightly
  that the detector finds no face on it, so there were never any references. Checked on the family's
  library (Immich 4.0.1): all 52 named people get a reference nearest to the right person; without
  `face.read` 47 do, 46 of them right.
- Cache in `video_ai.db` **schema v3** (migration per ADR 0016): table
  `person_faces(owner_id, person_id, name, embedding, fetched_at)` plus a `has_face` column on
  `video_insights`; refresh a person's row when older than 24 h or missing; drop rows for people
  no longer listed.

### Matching & tagging in `VideoAiWorker.process()`
- Only when the gate answered `has_face`: predict faces per keyframe, match, collect the person
  set; tag the video with `ai/face` plus `ai/person/<name>` (name sanitized: no `/`, trimmed).
- `ImmichTagger` today only knows the fixed `ALL_AI_TAGS`; add `apply_named(asset_id, names)`
  (upserts exactly those names, extends its id cache, same 401/403 degradation and stale-id retry
  as `apply`) and `remove_named(asset_id, names)` for cleanup.
- On re-analysis (`/video-insights/<id>/retry`): read the asset's current tags (`asset_info`),
  remove `ai/person/*` tags not in the new match set (and `ai/face` when the gate now says false),
  then apply the new set (pattern of T-103's old-Best removal).
- Face matching failures (ML down, 4xx) never blame the video: log and keep the transcript /
  description result, like the describer fallback.

### Out of scope (follow-ups)
- Person chips on the Videos feed/reel (needs app work; tags already searchable).
- Backfill of already-analyzed videos: they get matches on retry; a thumbnail-based bulk pass can
  be a later task.

## Acceptance criteria

- [x] With `IMMICH_ML_URL` set, analyzed videos carry `ai/person/<name>` tags for people visible
      on the keyframes; names come from the owner's Immich people, never invented.
- [x] The describer's `has_face` gates recognition: face-less videos get no ML calls and no
      `ai/face`; videos with faces get `ai/face` + person tags; no describer = no matching.
- [x] Public ML URL refuses the worker with a logged reason; empty URL leaves video AI as today.
- [x] Reference cache survives restarts (v3 migration), refreshes after 24 h, drops gone people.
- [x] Retry replaces stale person tags; ML outage does not fail the video analysis.
- [x] Unit tests: cosine matching/threshold, entries contract, migration, dynamic tagging,
      stale-tag removal, URL refusal; server suite green (321 tests).
- [x] ADR 0025 records the decision (Immich ML as the face model, tags as the surface).

## Deployment (with the next release, v0.9.58+)

The family's `picfort_server` container sits in `picfort_default`, Immich ML in `immich_default`
with no published port. Before setting `IMMICH_ML_URL=http://immich_machine_learning:3003` in
`/Users/lukaszjarka/Picfort-Server/.env`: `docker network connect immich_default picfort_server`
(and add the network to the compose file so recreates keep it). Until then the feature stays off.