# T-133 — Face matching works for a fresh install (network, env, guide, startup hint)

**Status:** done (a356ab0)  
**Component:** Release assets (`docker/docker-compose.yml`, `docker/example.env`), `INSTALL.md`, server (`face_match.py`, `video_ai.py`)  
**Origin:** owner question (2026-12-05): will a family installing from scratch get the
Picfort↔Immich-ML face matching working?  
**Depends on:** T-131 (face matching)

## Problem

T-131's network join and `IMMICH_ML_URL` were added only to the owner's local compose/.env. A new
installer downloads the release `docker-compose.yml` (no Immich network) and `example.env` (no
`IMMICH_ML_URL`), so the feature is off; setting the URL without joining networks fails per video
with a DNS error and only a per-video warning.

## Fix

- Release `docker-compose.yml`: commented `networks:` blocks (service + external `immich_default`)
  with a pointer to INSTALL.md and `docker network ls` for other project names.
- `example.env`: commented `IMMICH_ML_URL` with the two-step explanation.
- `INSTALL.md` §11: "Face matching in videos" — join the network (compose blocks or
  `docker network connect`), set the URL, `up -d`; tags appear on new analyses, retry for older.
  Alternative path documented: publish ML's port in Immich's compose and use
  `http://host.docker.internal:3003` (the Immich API itself cannot run face inference).
- `FaceMatcher.ping()` (`GET /ping`); `VideoAiWorker.start()` pings once when configured and logs
  a warning naming INSTALL.md when unreachable — videos still transcribe/describe.

## Acceptance criteria

- [x] Fresh-install assets document and enable the network join; compose stays valid uncommented.
- [x] Unreachable ML at startup logs a hint pointing at INSTALL.md (thread test).
- [x] Server suite green (322 tests).