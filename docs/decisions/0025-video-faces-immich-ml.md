# ADR 0025 — Video faces matched to Immich people via Immich ML, gated by the LLM

**Status:** accepted (2026-12-05, owner decisions)

## Context

Immich recognizes faces on videos only on the extracted thumbnail — one frame — so most of a
video's content carries no person information. The video AI (ADR 0022) already extracts three
keyframes and asks the family's Ollama for a description; the owner wants those faces matched to
the family's Immich people, without a cloud service and without a second face model to maintain.

## Decision

1. **LLM gate first (owner idea):** the describing call's JSON gains `has_face` — true when a
   human face is clearly visible in any keyframe. Presence is a far easier judgement for a VLM
   than identity, and it rides the existing call (no extra LLM traffic). The flag is stored in
   `video_ai.db` (`has_face`, schema v3) and mirrored as the Immich tag `ai/face`.
2. **Immich ML as the face model:** only gated videos go to the family's Immich machine-learning
   service (`POST /predict`, `facial-recognition` detection+recognition, `IMMICH_ML_URL`) — the
   same insightface model Immich clusters people with, so identities live in one space. The URL
   passes the same local-only check as Ollama's; public addresses disable the worker.
3. **Reference embeddings from Immich people:** per library owner (server key or member keys,
   ADR 0020), each named person's face is embedded from a few of their own photos (Immich's face
   box with `face.read`, else the face that recurs; thumbnails are too tight for the detector) and
   cached 24 h in `video_ai.db` (`person_faces`). Keyframe faces match by cosine distance ≤ `VIDEO_AI_FACE_MAX_DISTANCE`
   (default 0.5, Immich's clustering distance).
4. **Results are Immich tags:** `ai/person/<name>` per matched person, applied/removed through the
   photo AI's tagger (extended to dynamic names). They surface in Details chips (T-097) and tag
   search (T-100) with no app changes. Retries replace stale person tags; a false gate removes
   `ai/face` and person tags.
5. **Failures never blame the video:** ML/Immich errors during matching are logged and skipped;
   transcript and description survive. No describer configured = no gate = no matching.

## Consequences

- One face model in the house (Immich's); Picfort's image gains no ML dependency.
- Face-less videos cost zero ML calls; the gate's false negatives (faces between keyframes, VLM
  misses) skip recognition — accepted trade-off.
- Deployment: the Picfort container must reach Immich ML (same Docker network or a published
  port); `IMMICH_ML_URL` stays empty until then, keeping the feature off by default.
- Person chips on the Videos feed and a bulk backfill of older videos remain follow-ups.