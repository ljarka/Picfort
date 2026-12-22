# T-154 — A place on a Family Wall post, and notes on the map

**Status:** in-progress (notes on the map added by the owner, 2026-12-22)
**Component:** server (`wall.py`, `routes/wall.py`) and Android (`:feature:wall`, `:feature:map`, `:core:model`)
**Depends on:** T-150 (order only), T-151 (location permission), T-152 (map)  
**Decisions:** [ADR 0027](../decisions/0027-family-map.md) §8  
**Mockup:** https://claude.ai/artifact/QaTbxyeDEqtopuUHmy9JKq (private to the owner)

## Goal

When writing a post, a person can add where they are. The post shows the place; tapping it opens the
family map there. The same posts are notes on the map (owner decision, 2026-12-22): they can be added from
the map too, always at the place where the person is now, and show both on the Wall and on the map.

## Notes on the map

- **One thing, not two:** a note is a Wall post with a place. Comments, reactions, notifications and
  deleting work as for any post.
- **Add:** an "Add note" button on the map opens the Wall's `ComposeSheet` (text, photo) with the place
  already attached. No fresh position: it says so, and nothing is posted without a place.
- **Only here:** the place is always the phone's current position. There is no way to pick or move it.
  The app enforces this; the server can't check it.
- **Pins:** the post's photo, or a note icon, clearly different from people's pins and below them. Notes
  close together form a cluster with a count.
- **Tap a note:** a card with text, author, date and place, and "Open on the Wall" (the post's comments).
- **"Notes" switch** on the map, on by default, remembered on the phone.
- **Server:** `GET /wall/places` returns all posts with a place, without paging.
- **Isolation:** `:feature:map` reads notes through `MapNotes` in `:core:model`, implemented by
  `:feature:wall` and bound with Hilt. The compose sheet (`WallNoteSheet`) is a slot filled by `:app`.

## Design

- **Opt in per post:** a pin button next to the photo buttons in `ComposeSheet`. Off for every new
  post, also when "Share my location" is on. The two are independent.
- **Before posting** a chip shows the place name, with × to remove it.
- **Permission:** location while using the app is enough; ask on the first tap.
- **Place name:** Immich `GET /api/map/reverse-geocode?lat&lon` with the person's token (city, state,
  country), so no outside service. No name: the chip says "Location added".
- **Precision:** exact when the note is added from the map, where the spot is the point; rounded to
  3 decimals (about 100 m) when a place is added to a post on the Wall.
- **Server:** `POST /wall` takes optional `lat`, `lon`, `place` (at most 100 characters; `lat` and `lon`
  only together). `posts` gets three nullable columns: next schema version with a migration (ADR 0016).
  Older apps ignore the new fields.
- **Post card:** pin icon and place under the text. Tap → `:app` opens the family map centred there
  with a marker for the post. `:feature:wall` only gets a callback, `onOpenPlace(postId)`: no coordinates in the navigation.
- **Lifetime:** the place belongs to the post: it doesn't expire after 7 days and goes with the post
  when that is deleted. The author can remove the place alone from the ⋮ menu.
- **Shared code:** getting a position moves behind a `CurrentLocation` contract in `:core:model`,
  implemented by `:feature:map` (T-151's code).

## Done when

- [x] Mockup approved by the owner (2026-12-22).
- [x] Server tests: post with and without a place, validation, migration keeps old posts, removing a place.
- [x] Unit tests: rounding, no name, no fix, permission refused (the post can still be sent).
- [x] Paparazzi: compose sheet with a place, post card with a place, light and dark.
- [x] Maestro on the test server: add a place, post, tap it → map.
- [x] `API.md` and the touched modules' `AGENTS.md` updated; the Definition of Done in the root
  `AGENTS.md` is met.

## Notes from the work

- `GET /wall/<id>` was added: a map note can be older than the 100 posts the Wall loads.
- "Now" for a place means a last known position under 2 minutes old (the 15-minute job accepts 15).
- With only approximate location allowed, the chip says how rough the place is ("within about 2 km").
- The home server has to be updated first. On an older one the map hides notes, and a post from the Wall
  goes without its place and says so.
