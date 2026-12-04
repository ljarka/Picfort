# ADR 0024 — One Ollama slot: photo AI and video AI staggered and serialized

**Status:** accepted (2026-12-05, owner request)

## Context

The photo AI (ADR 0019) and the video AI (ADR 0022) run as two independent daemon threads, each
with its own interval (default 30 min) and the same active-hours window by default. Both started
their first batch at server boot, and later batches could overlap: two concurrent requests to the
family's single Ollama (one GPU) queue or contend, slowing both and turning video transcription
waits into `TranscribeTimeout` failures counted against the video. ADR 0022's "shares the GPU with
Photo AI" relied on the active-hours window, which overlaps rather than separates.

## Decision

1. **Staggered starts:** the photo AI starts at boot; the video AI waits
   `VIDEO_AI_START_DELAY_MINUTES` (default 15) before its first batch, so the two cycles begin
   half an interval apart instead of together.
2. **One batch at a time:** both workers receive the same `threading.Lock` from `app.py`
   (`ollama_lock`) and hold it for the whole `run_batch()` — analysis, transcription, tagging and
   store writes. A worker whose tick lands inside the other's batch waits for the lock, then runs;
   nothing is skipped or blamed on the media. Without a shared lock (tests, embeddings) each
   worker keeps a private one.
3. Intervals and active hours stay per-worker; the lock only serializes, the offset only phases
   the starts. Drift after long batches is absorbed by the lock.

## Consequences

- The family's Ollama sees one request stream: predictable latency, no timeout failures caused by
  the sibling worker, and the GPU is never double-booked.
- A long photo batch delays the video tick (and vice versa) by at most its remaining runtime;
  with batch sizes 10/5 this is minutes, not hours.
- Dashboard "running" reflects the worker actually holding the slot; the other shows idle while
  it waits, which matches what Ollama is doing.