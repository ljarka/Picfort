# ADR 0023 — Video descriptions live only in Immich

**Status:** accepted (2026-12-04, owner decision) — amends [ADR 0022](0022-video-ai-whisper-and-feed.md) §3–4

## Context

ADR 0022's video AI wrote its title + description into an empty Immich description **and** kept a
copy in `video_ai.db`, which `/video-insights/*` served and the app preferred over the Immich one.
Two stores of the same text meant the app could show a description Immich did not have (e.g. the
write-back failed on a key without `asset.update`), and the family could not see or edit the AI's
text where all other descriptions live. The owner asked for one home: Immich.

## Decision

1. **Immich is the only place video descriptions live.** The worker still generates the title and
   description in the family's Ollama and writes them into the asset's empty Immich description
   (manual text always wins, as before). It no longer stores them in `video_ai.db`
   (`VideoAiStore` schema v2 drops `summary`/`description`; the `.v1.bak` backup keeps old copies),
   and `/video-insights/*` serves transcripts and segments only.
2. **`video_ai.db` keeps what Immich cannot hold:** transcript text, timestamped segments (live
   captions, tap-to-seek), language, model names, failure tracking.
3. **The app reads descriptions from the synced EXIF** (`remote_asset_exif.description`, already
   cached for T-123), offline like the rest of the timeline. The first paragraph of the Immich
   description is shown as the bold title, the rest as the description text
   (`splitVideoDescription`); a single paragraph is all description. The Room `video_insights`
   cache loses its `summary`/`description` columns (v29 migration recreates the cache).
4. **A failed write-back is visible, not hidden:** without `asset.update` on the Immich key the
   description is not stored anywhere; the worker warns once (as before) and the dashboard's
   "written to Immich" count shows the gap. Re-analyzing (`/video-insights/<id>/retry`) regenerates it.

## Consequences

- One source of truth: what the family sees in Picfort is what Immich (and any other Immich
  client) shows, searchable and editable there.
- Descriptions reach the phone through the normal EXIF sync — no extra fetch, works offline.
- Transcripts/CC are unchanged; the insights API stays backward compatible (old apps ignore the
  missing fields' defaults).
- AI descriptions that never reached Immich (failed write-back) are dropped from the live store
  by the migration; they remain in the `.v1.bak` backup and can be regenerated with retry.