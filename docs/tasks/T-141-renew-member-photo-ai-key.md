# T-141 — Member photo AI keys: `person.read` and "Renew key"

**Status:** done (8c5962f)  
**Component:** app (`:feature:timeline`), Picfort server (`app.py`, `immich.py`, `video_ai.py`)  
**Origin:** after T-140 the face-matching 403s went on: they came from the members' own keys
("Picfort photo AI", created by the app, T-104), whose permission list had no `person.read`.

## Design

- `PHOTO_AI_KEY_PERMISSIONS` + `person.read`: new keys can read the owner's Immich people.
- Existing keys can't gain permissions from the app, so **Settings → Timeline → Photo AI for my
  photos → Renew key** creates a new key, `PUT /photo-insights/my-library` swaps it in, then the old
  key is deleted in Immich. If the server refuses the new key, the new key is deleted and the old
  one stays.
- Server: `MissingPermissions` keyed by the member's user id (`owner`); `GET my-library` answers
  `missing_permissions` for the caller's own key; `PUT`/`DELETE` forget that member's refusals
  (the dashboard line goes away with the old key). The app shows them in red under the item.

## Acceptance criteria

- [x] Server test: the member's missing permission is listed, cleared by a new key; others' are not
  shown. Server suite green (333).
- [x] Paparazzi: `timeline_settings_my_library_key_lacks_permission`; `my_library_on` with Renew key.
- [ ] Owner, after deploy and app update: each member taps **Renew key**; the dashboard has no
  `person.read` line and videos with faces get `ai/person/*` tags.
