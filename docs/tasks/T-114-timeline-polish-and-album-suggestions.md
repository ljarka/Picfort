# T-114 — Timeline polish: glass fast scroll pill, album suggestion preview, legacy suggestions

**Status:** done (`b787e89`, `0e82827`, `5a4083e`, `8216df5`)  
**Component:** Android (`:feature:timeline`), Picfort server (`app.py`, `photo_ai.py`)  
**Depends on:** T-098 (suggested albums), T-101 (fast scroll fixes), T-108 (`owner_id` isolation)

> Built without a task brief on 2026-11-28 evening; this file is the record written afterwards.

## Summary

- **Fast scroll pill** is frosted glass (Haze: `hazeSource` on the timeline, `hazeGlass` +
  `GlassStyle.regular.material3` on the pill, `b787e89`). It lines up with the month header and
  shows a compact `MM, yyyy` label (`MonthMarker.shortTitle`, `formatShortMonth`, `8216df5`).
- **People carousel** margins on Photos and person photos match the timeline grid (`b787e89`).
- **Suggested album preview:** tapping a suggestion in Albums shows its photos before creating
  it; a photo opens the full-screen viewer (`AlbumsScreen(onAssetClick)`, `0e82827`).
- **Legacy suggestions:** album suggestions created before T-108 had no `owner_id` and vanished
  from everyone's list. On start the server gives them to the `IMMICH_API_KEY` owner
  (`claim_unowned_album_suggestions`, `5a4083e`).

## Lessons

The pill took three passes in one day (T-101, `b787e89`, `8216df5`): check placement on a
device ([picfort-device-test](../../.agents/skills/picfort-device-test/SKILL.md)) before
committing a UI tweak rather than after.

## Verification

```bash
./gradlew :feature:timeline:testDebugUnitTest :feature:timeline:verifyPaparazziDebug
cd picfort-server && .venv/bin/python -m unittest discover -s tests -t tests   # test_album_suggestions
```
