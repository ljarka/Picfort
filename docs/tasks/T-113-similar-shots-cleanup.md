# T-113 — Similar shots: AI picks the best photo of a burst

**Status:** done (`5a4083e`, `0e82827`, `82a51eb`, `a31e675`)  
**Component:** Picfort server (`photo_ai.py`, `app.py`), Android (`:feature:timeline` cleanup)  
**Depends on:** T-089 (photo insights, ADR 0019), T-104 (per-member libraries), T-108 (`owner_id` isolation)

> Built without a task brief on 2026-11-28 evening; this file is the record written afterwards.

## Summary

Clean up gets a **Similar** tab: near-duplicate bursts of one owner's photos are grouped, the
Vision LLM picks the best shot, and the user keeps it and deletes the rest (or dismisses the group).

## Design

- **Detection (server):** each analyzed camera photo stores a 64-bit `dhash` of its Immich preview
  and `taken_at`. `cluster_similar_photos` groups photos taken within `SIMILAR_MAX_GAP_SECONDS` (180 s)
  whose dHash distance is ≤ `SIMILAR_MAX_DHASH_DIST` (14), up to `SIMILAR_MAX_GROUP_SIZE` (6).
- **Best shot:** `refresh_similar_groups` (after each worker batch, max 10 new groups) asks Ollama
  with `SIMILAR_PICK_SCHEMA` whether it is the same moment and which photo is best (+ reason).
  Groups live in `similar_groups`, per `owner_id`.
- **API (owner-only):** `GET /photo-insights/similar`, `POST /photo-insights/similar/<key>/dismiss`,
  `POST /photo-insights/similar/<key>/resolve` ([API.md](../../picfort-server/API.md)). Deleting an
  asset removes it from its groups.
- **Backfill:** photos analyzed before dHash existed get `dhash` + `taken_at` without an Ollama call
  (`backfill_dhashes`, 80 photos / ≤ 10 Immich pages per cycle, page cursor in `worker_state`).
  An unreadable preview stores `-` so it is not retried. It exits before any Immich call when
  `has_unhashed` finds nothing, and a backfill error is logged without skipping that cycle's
  Similar groups or album suggestions (`a31e675`).
- **App:** `CleanupScreen` Similar tab (`PhotoInsightsClient`, `CleanupViewModel`); Paparazzi
  `cleanup_similar`.

## Follow-ups

- Rows with a dHash but no `taken_at` (asset without a date) never join a group; acceptable.
- Move dHash/Similar code out of `photo_ai.py` as part of T-110.

## Verification

```bash
cd picfort-server && .venv/bin/python -m unittest discover -s tests -t tests   # test_similar_photos
./gradlew :feature:timeline:verifyPaparazziDebug
```
