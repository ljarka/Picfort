# T-139 — Video AI: more keyframes for longer videos

**Status:** done (9cc860c)  
**Component:** Picfort server (`video_ai.py`)  
**Origin:** owner request (2026-12-05): three frames (15/50/85 %) miss most of what happens in
longer clips, so descriptions lean on the transcript

## Design

- `keyframe_positions(duration)`: one frame per 15 s (`KEYFRAME_EVERY_SECONDS`), at least 3
  (`KEYFRAME_MIN`), at most 8 (`KEYFRAME_MAX`), each in the middle of an equal slice (skips the
  often-black first and last frame). 7 s → 3, 60 s → 4, ≥ 2 min → 8.
- Prompt says the frames are spread evenly over the video, in order (was "up to three").
- Face matching (ADR 0025) reuses the same frames: up to 8 Immich ML calls per video with a face
  instead of 3; face-less videos still cost none.
- No re-analysis needed: at deploy no video had been described yet (65 `too_long` only).

## Acceptance criteria

- [x] Tests for the count (3..8) and positions; server suite green (328).
- [ ] After deploy: descriptions of 1–10 min videos mention what happens across the whole clip.
