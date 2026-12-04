# T-130 — One Ollama slot: staggered starts and a shared batch lock for photo/video AI

**Status:** done (cd6ea06)  
**Component:** Picfort server (`photo_ai.py`, `video_ai.py`, `app.py`)  
**Origin:** owner question/request (2026-12-05): the two AI workers share one Ollama and must not
run at the same time; best start at an offset from each other  
**Depends on:** T-089/T-104 (photo AI), T-122 (video AI)

## Problem

Two independent daemon threads, same default interval (30 min) and the same active-hours window;
both ran their first batch at boot and later batches could overlap. One GPU, two concurrent
request streams: contention, slower batches, and video `TranscribeTimeout` failures blamed on the
video (ADR 0022's "shares the GPU" claim relied on overlapping hours, not separation).

## Fix (ADR 0024)

- **Staggered start:** video AI waits `VIDEO_AI_START_DELAY_MINUTES` (default 15) after boot before
  its first batch; photo AI starts immediately.
- **Shared lock:** `app.py` creates one `threading.Lock` passed to both workers (`ollama_lock=`);
  each `run_batch()` holds it for the whole batch (analysis/transcription, tagging, store writes).
  A tick landing inside the other's batch waits, then runs — nothing skipped. Without a shared
  lock each worker keeps a private one (tests unchanged).
- README env table documents the new variable; `VIDEO_AI_DB_PATH` row corrected (descriptions
  live in Immich since T-124).

## Acceptance criteria

- [x] Video batch waits while a photo batch holds Ollama, and vice versa (thread tests).
- [x] First video batch is delayed by the configured offset after `start()`; offset 0 runs at once.
- [x] Server suite green (308 tests, incl. `test_ai_serialization.py`).