# T-125 — Best videos: LLM picks the good and interesting ones

**Status:** draft  
**Component:** Picfort server (`video_ai.py`), Android (`:feature:timeline` Videos screen)  
**Origin:** owner question (2026-12-04): can an LLM detect good-quality, interesting videos?  
**Depends on:** T-122 (video AI worker), T-124 (descriptions only in Immich)

## Summary

Like the photo AI's stricter "Best" (T-103), the video AI scores each analyzed video for
**quality** (sharp, well-lit, steady — not a pocket recording) and **interest** (a moment worth
replaying: first steps, a birthday, a funny line). The best videos get an Immich tag
(`ai/best/video`) and surface on the Videos screen — e.g. a "Best" filter chip or a strip above
the feed — without any cloud service.

## Open design questions (why `draft`)

- One combined score or separate quality/interest thresholds? Photo AI uses quality 1–5 + a
  selective prompt; videos add motion/shake, which keyframes alone judge poorly.
- More keyframes than today's three (3) for a fair quality judgement? Cost on the family's Ollama.
- Where the tag lives: `ai/best/video` in Immich (consistent with T-094/T-103) vs. a column in
  `video_ai.db` (descriptions moved out of it in T-124, but scores are not descriptions).
- UI: filter chip on the Videos feed, a "Best videos" strip, or both; partner videos included?
- Backfill for already-analyzed videos (like T-113's dHash backfill).

## Notes

- Immich itself recognizes faces on videos only on the extracted thumbnail frame, so "interesting"
  cannot rely on per-frame face data from Immich.
- The worker already sends keyframes + transcript to Ollama for the description; scoring can ride
  the same call (extra JSON fields) instead of a second pass.