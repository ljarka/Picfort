# T-134 — Dashboard: video AI face statistics

**Status:** done (7827eea)  
**Component:** Picfort server (`video_ai.py`, `dashboard.py`, `dashboard_page.html`)  
**Origin:** owner request (2026-12-05): the admin panel shows photo tagging stats; add video AI stats  
**Depends on:** T-122 (video section), T-131 (face gate + matching)

## Summary

The dashboard's video section already showed transcription/description counts. It now also shows
the face pipeline: whether matching is on (and with which model), how many face references are
cached, how many analyzed videos the LLM gate saw a face on, and how many got people tagged.

## Design

- `video_ai.db` **schema v4**: `people_json` on `video_insights` — matched person names persisted
  at analysis time (`_match_faces` returns them, `process` saves them); migration 3→4 per ADR 0016.
- `dashboard_stats()`: `with_face`, `with_people`, `face_references`, `face_references_at`.
- `video_ai_section()`: `face_matching` (ML URL + describer configured), `face_model`.
- `dashboard_page.html`: rows "Face matching" (on/off · model · references) and "Faces"
  (gate count · with people tagged), after "Described".

## Acceptance criteria

- [x] Dashboard video section shows face matching status, references, gate and people counts.
- [x] v3→v4 migration keeps transcripts and gate flags; stats correct after save with people.
- [x] Server suite green (323 tests).