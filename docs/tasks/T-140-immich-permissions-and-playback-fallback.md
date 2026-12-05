# T-140 — Missing Immich permissions once on the dashboard; original video when playback is unreadable

**Status:** done (4a6df4a)  
**Component:** Picfort server (`immich.py`, `video_ai.py`, `face_match.py`, `slideshow.py`, `dashboard.py`)  
**Origin:** owner report (2026-12-05): the dashboard's recent log was full of
`Face matching of … failed: 403 … /api/people`, one `Frame partners lookup failed: 403 … /api/partners`
and `ffprobe failed: Invalid data found when processing input` for three videos

## Causes

- The server key lacked `person.read` and `partner.read`; neither was in the README's permission
  table. Each video logged the same 403 again.
- The frame cached its owners for the day even when the partners lookup failed, so adding the
  permission took effect only the next day.
- Video AI downloads Immich's transcoded `/video/playback` and falls back to `/original` only on
  400/404. Playback that answers 200 with an unreadable file (e.g. a failed transcode) failed
  the video three times.

## Design

- `immich.MissingPermissions`: one warning per (permission, library) until a call works again;
  `problems()` lists them. `MissingPermission` / `forbidden()` helpers.
- Video AI: `person.read` (raised by `PersonFaceIndex.for_library` on 403) and `asset.update`
  (replaces `_update_warned`) go through `worker.permissions`; face matching is skipped quietly.
- Frame picker: 403 on partners → `partner.read` reported; owners not cached after a failed
  partners lookup, so the next photo retries.
- Dashboard: `frame.missing_permissions`, `video_ai.missing_permissions`, each one a warning in
  `problems`.
- `download_video(..., original=True)`; `process` retries with the original when `ffprobe` can't
  read the playback file. A video whose original is unreadable too still fails as before.
- README table: `person.read`, `partner.read`; INSTALL points at it.

## Acceptance criteria

- [x] Tests: playback → original fallback; `person.read` warned once, listed, cleared after the fix;
  `asset.update` listed and cleared; partners 403 not cached; dashboard problem line. Server suite
  green (332).
- [ ] After deploy (owner): no repeated 403 lines in the dashboard log; the three `ffprobe` videos
  are analyzed (the one already at 3/3 after `POST /video-insights/<id>/retry`), or fail on their
  original as well.
