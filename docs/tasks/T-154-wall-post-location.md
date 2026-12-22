# T-154 — A place on a Family Wall post

**Status:** ready (mockup approved by the owner, 2026-12-22)
**Component:** server (`wall.py`, `routes/wall.py`) and Android (`:feature:wall`, `:feature:map`, `:core:model`)
**Depends on:** T-150 (order only), T-151 (location permission), T-152 (map)  
**Decisions:** [ADR 0027](../decisions/0027-family-map.md) §8  
**Mockup:** https://claude.ai/artifact/QaTbxyeDEqtopuUHmy9JKq (private to the owner)

## Goal

When writing a post, a person can add where they are. The post shows the place; tapping it opens the
family map there.

## Design

- **Opt in per post:** a pin button next to the photo buttons in `ComposeSheet`. Off for every new
  post, also when "Share my location" is on. The two are independent.
- **Before posting** a chip shows the place name, with × to remove it.
- **Permission:** location while using the app is enough; ask on the first tap.
- **Place name:** Immich `GET /api/map/reverse-geocode?lat&lon` with the person's token (city, state,
  country), so no outside service. No name: the chip says "Location added".
- **Precision:** the post keeps coordinates rounded to 3 decimals (about 100 m), not the exact fix.
- **Server:** `POST /wall` takes optional `lat`, `lon`, `place` (at most 100 characters; `lat` and `lon`
  only together). `posts` gets three nullable columns: next schema version with a migration (ADR 0016).
  Older apps ignore the new fields.
- **Post card:** pin icon and place under the text. Tap → `:app` opens the family map centred there
  with a marker for the post. `:feature:wall` only gets a callback, `onOpenPlace(lat, lon, place)`.
- **Lifetime:** the place belongs to the post: it doesn't expire after 7 days and goes with the post
  when that is deleted. The author can remove the place alone from the ⋮ menu.
- **Shared code:** getting a position moves behind a `CurrentLocation` contract in `:core:model`,
  implemented by `:feature:map` (T-151's code).

## Done when

- [x] Mockup approved by the owner (2026-12-22).
- [ ] Server tests: post with and without a place, validation, migration keeps old posts, removing a place.
- [ ] Unit tests: rounding, no name, no fix, permission refused (the post can still be sent).
- [ ] Paparazzi: compose sheet with a place, post card with a place, light and dark.
- [ ] Maestro on the test server: add a place, post, tap it → map.
- [ ] `API.md` and the touched modules' `AGENTS.md` updated; the Definition of Done in the root
  `AGENTS.md` is met.
