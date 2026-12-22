# Picfort Server — HTTP API

All family endpoints require `Authorization: Bearer <Immich access token>` (verified against `GET /api/users/me` on `IMMICH_URL`, cached for 5 minutes). When `PICFORT_API_KEY` is set, every request also requires `X-Picfort-Key: <key>`.

## Frame, Wall, Photo AI & Wishlist

| Endpoint | Response |
|---|---|
| `GET /status` | `{"status":"ok","busy":false,"currentAsset":…,"lastError":…,"slideshow":{…}}` |
| `GET /run?assetId=<id>` | `202` once the photo is fetched and rendered; the panel then refreshes in the background. Errors: `400` bad id, `404` asset not found, `409` still refreshing, `429` too soon (with `retry_after` and a `Retry-After` header), `502` Immich problem. |
| `GET /current` | PNG of the last rendered frame |
| `GET /slideshow` | `{"mode","album_id","interval_minutes","quiet_start","quiet_end","next_change_at",…}` |
| `PUT /slideshow` | Update any of those fields (JSON). `400` with a message if invalid. |
| `POST /next` | Show the next slideshow photo now (`409` if the slideshow is off) |
| `GET /albums` | `[{"id","name"}]`, for choosing a slideshow album |
| `GET /frame/photo` | Current frame photo metadata and preview for the Family Wall card |
| `GET /wall?limit=20` | Family Wall posts, pinned first, then newest first (`limit` 1–100) |
| `POST /wall` | New post by the caller, `multipart/form-data`: `text` and/or `photo` (JPEG, PNG, HEIC or GIF, max 10 MB; GIFs are stored unchanged so memes stay animated). Optional `lat`, `lon` (only together) and `place` (its name, ≤100 characters) say where it was written (T-154); `400` if they are wrong. The first `http(s)://` URL in `text` gets a link preview (T-147), fetched once by the server (public addresses only, ≤3 redirects, 8 s). `201` with the post; `400` neither text nor photo, `413` photo too large, `415` not a supported image. |
| `GET /wall/<id>` | One post, also one older than the list reaches (T-154); `404` if no such post |
| `DELETE /wall/<id>` | `204`; also deletes the photo. Own posts only (`403`), `404` if no such post. |
| `PUT /wall/<id>/pin` | Toggles `pinned` and returns the post. Own posts only (`403`). |
| `GET /wall/places` | `{"items": [{"id","author_id","author","text","photo_url","created","location"}]}`: every post with a place, newest first, no paging: the notes on the family map (T-154) |
| `DELETE /wall/<id>/place` | Removes the place and returns the post, which stays. Own posts only (`403`), `404` if no such post |
| `POST /wall/<id>/reactions`, `DELETE /wall/<id>/reactions/<emoji>` | Add or remove the caller's emoji reaction on a post. |
| `GET /wall/<id>/comments` | `{"items": [...]}` all comments on the post, oldest first (T-146); `404` if no such post |
| `POST /wall/<id>/comments` | The caller's comment `{"text"}` (1–1000 characters, any post). `201` with the comment; `400` empty or too long |
| `DELETE /wall/<id>/comments/<cid>` | `204`. The comment's author or the post's author only (`403`); `404` if no such comment on that post |
| `GET /wall/new-comments?since=<ISO>` | `{"items": [{"id","post_id","post_text","has_photo","by","text","at"}]}`: comments by others on the caller's posts after `since`, for notifications |
| `GET /wall/photo/<file>` | The photo attached to a post (`photo_url` in the post) |
| `GET /photo-insights/status`, `GET /photo-insights/labels` | Photo AI status/counts and compact asset labels (`[id, category, sensitive]`) for the caller; labels carry an `ETag` (304 on `If-None-Match`) |
| `GET /photo-insights/cleanup`, `POST /photo-insights/<id>/dismiss`, `DELETE /photo-insights/<id>`, `POST /photo-insights/delete-batch` (`{"asset_ids": [...]}`, max 500) | Cleanup candidates (owner-only); `?filter=all\|low_quality\|documents\|sensitive\|corrupted` (`sensitive`: photos the AI marked `is_sensitive`, any quality, until kept; `low_quality` and `all` also include unreadable corrupted videos/photos tagged `ai/cleanup/low-quality`, T-142) |
| `GET /photo-insights/similar`, `POST /photo-insights/similar/<key>/dismiss`, `POST /photo-insights/similar/<key>/resolve` | Near-duplicate photo bursts with AI-selected best shot (owner-only) |
| `GET /photo-insights/album-suggestions`, `POST /photo-insights/album-suggestions/<key>/created\|dismiss` | Suggested albums from unassigned location/date clusters (owner-only) |
| `GET /photo-insights/my-library`, `PUT /photo-insights/my-library`, `DELETE /photo-insights/my-library` | Per-member Immich API key opt-in so Photo AI analyzes and tags their own library; `GET` lists `missing_permissions` Immich refused on that key, and a `PUT` with a new key replaces the old one (renew, T-141) |
| `GET /video-insights/status` | `{"enabled","transcription_configured","ollama_configured","problem","running","analyzed_count","failed_count"}` for the caller's videos; `problem` says why a configured worker is off (non-local transcription or Ollama URL, no ffmpeg) |
| `POST /video-insights/batch` | `{"asset_ids": [...]}` (max 200) → `{"items": {id: {"asset_id","status","language","transcript","segments":[{"start","end","text"}],"duration_sec","quality","interest","is_best","updated_at"}}}`; only the caller's and their partners' videos; missing ids are not analyzed yet. `status`: `done`, `no_audio`, `too_long` |
| `GET /video-insights/<id>` | One video's insight (same shape); `404` if not analyzed yet or not visible to the caller |
| `POST /video-insights/<id>/retry` | Forgets the caller's own video's result or failures so the next cycle analyzes it again; `404` otherwise |
| `GET /wishlist`, `POST /wishlist`, `PATCH /wishlist/<id>`, `DELETE /wishlist/<id>`, `POST /wishlist/preview` | Shared family wishlist items, reservations and link metadata preview |

A post looks like `{"id","author_id","author","text","photo_url","photo_width","photo_height","pinned","created","reactions","comment_count","comments_preview","link","location"}`; `location` is `null` or `{"lat","lon","place"}` (`place` may be `null`), never logged; `comments_preview` holds the latest comment, each `{"id","post_id","author_id","author","text","created"}`. `link` is `null` or `{"url","title","site","kind","image_url"}`: `kind` is `video` for Instagram reels/posts, TikTok and YouTube, else `page`; `image_url` (or `null`) is a copy kept on this server under `/wall/photo/`. `photo_width`/`photo_height` are the upright size, so the app can lay out photos before they load. Stored in `wall.db`.

## Shopping lists

Shared lists with checkable items; everyone in the family can edit every list. Stored in `shopping.db`.

| Endpoint | Result |
|---|---|
| `GET /lists` | Active lists with all their items, newest first. `?archived=1` returns the archived ones. |
| `POST /lists` | `{"title", "items"?: [text]}` → `201` with the list. |
| `GET /lists/<id>` | The list. Sends `ETag: "<id>-<revision>"`; with a matching `If-None-Match` it answers `304`. |
| `PATCH /lists/<id>` | `{"title"?, "archived"?}`. Anyone. |
| `DELETE /lists/<id>` | `204`. The creator only (`403`). Its items go with it. |
| `POST /lists/<id>/uncheck-all`, `POST /lists/<id>/delete-checked` | The updated list. |
| `POST /lists/<id>/items` | `{"text", "position"?}` → `201` with the item; without `position` it goes last. |
| `PATCH /lists/<id>/items/<item>` | `{"text"?, "checked"?, "position"?}`. Checking records `checked_by` and `checked_at`. |
| `DELETE /lists/<id>/items/<item>` | `204`. |

A list looks like `{"id","title","archived","revision","created_by","created","updated","item_count","checked_count","items"}`; `items` are unchecked by `position`, then checked with the latest first.

## Family profiles

Shared display name, profile photo and hidden flag for each Immich user; anyone in the family can update any member's profile. Stored in `family.db` and `profile_photos/`.

| Endpoint | Result |
|---|---|
| `GET /family` | `{"profiles": [profile, …]}`: Immich users that have a custom profile, plus every manual member. |
| `POST /family/members` | `{"display_name", "birth_date"?}`: a manual member (e.g. a grandmother, a baby). `201` with `"manual": true`. |
| `PATCH /family/<user_id>` | `{"display_name"?, "hidden"?, "birth_date"?}` (`null` clears a field). `birth_date` is `YYYY-MM-DD` or `--MM-DD`. |
| `DELETE /family/<user_id>` | `204`; manual members only (`409` for an Immich user). |
| `PUT /family/<user_id>/photo` | `multipart/form-data` `photo` (JPEG or PNG, max 2 MB). Replaces previous photo. |
| `DELETE /family/<user_id>/photo` | `204`; reverts to the Immich profile picture. |
| `GET /family/photo/<file>` | The profile photo (`photo_url`), `Cache-Control: private`. |

## Events

Family events (trips, holidays, birthdays) with plain calendar dates, recurrence, birthdays and an optional Immich album. Anyone can add and edit; only the creator deletes. Stored in `events.db`.

| Endpoint | Result |
|---|---|
| `GET /events?after=2026-11-11` | Upcoming and ongoing events, including repeating events and birthdays. |
| `GET /events?before=2026-11-11&limit=50&offset=0` | Past events, latest end first (`limit` 1–100, default 50). |
| `POST /events` | `{"title", "start_date", "end_date"?, "start_time"?, "location"?, "note"?, "album_id"?, "repeat"?, "repeat_until"?}` → `201`. |
| `GET /events/<id>[?on=2026-11-11]` | One event (for repeating events, `on` returns the ongoing or next occurrence). |
| `PATCH /events/<id>` | Any of those fields (`null` clears an optional one). On birthdays (`kind: "birthday"`), date/title/repeat return `409`. |
| `DELETE /events/<id>` | `204`. Creator only (`403`), `409` on birthdays. Does not touch the Immich album. |

## School timetables

Weekly timetable per child: bell schedule (period times), lessons and extracurricular activities. Stored in `school.db` and `child_photos/`.

| Endpoint | Result |
|---|---|
| `GET /school` | `{"children": [child, …]}` by name, each with its `periods` and `entries`. |
| `POST /school/children` | `{"name", "color", "immich_user_id"?}` → `201` child. |
| `PATCH /school/children/<id>` | `{"name"?, "color"?, "immich_user_id"?}`. |
| `DELETE /school/children/<id>` | `204`; deletes bell schedule, entries, links and photo. |
| `PUT /school/children/<id>/photo`, `DELETE …/photo`, `GET /school/children/photo/<file>` | Child profile photo (JPEG/PNG, max 2 MB). |
| `PUT /school/children/<id>/person`, `DELETE …/person` | Caller's link to an Immich person (`my_person_id`). |
| `PUT /school/children/<id>/periods` | `[{"number", "start_time", "end_time"}, …]` (`number` 0–15, `HH:MM`). Replaces bell schedule. |
| `POST /school/children/<id>/entries` | `{"kind": "lesson"\|"activity", "weekday": 1–7, "title", "period"? or "start_time"+"end_time", "place"?, "teacher"?, "note"?}` → `201`. |
| `PATCH /school/children/<id>/entries/<entry>`, `DELETE …/<entry>` | Edit or delete an entry. |
| `POST /school/children/<id>/copy-day`, `POST /school/children/<id>/copy-periods` | Copy a day's entries or another child's bell schedule. |

## Family map

Each member's last position (T-150, [ADR 0027](../docs/decisions/0027-family-map.md)): one per person, no history. Stored in `locations.db` (`LOCATIONS_DB_PATH`); positions older than 7 days are deleted. Coordinates are never logged.

| Endpoint | Result |
|---|---|
| `GET /locations` | `{"locations": [{"user_id", "lat", "lon", "accuracy_m", "recorded_at"}, …]}` for everyone who shares (`accuracy_m` may be `null`; `recorded_at` in UTC). |
| `PUT /locations/me` | `{"lat", "lon", "accuracy_m"?, "recorded_at"}` → `204`; replaces the caller's position. `recorded_at` is ISO 8601 with a time zone; a future time becomes the server's, a time older than the saved position is ignored. |
| `DELETE /locations/me` | `204`; deletes the caller's position (sharing turned off). |

## Crash reports

Crash and ANR reports from family phones, without exception messages (T-116, ADR 0021). Stored in `crashes.db` (90 days / newest 500 rows) and surfaced grouped on `/dashboard` (via `/dashboard/data`, guarded by `PICFORT_API_KEY`). Release builds' frames are deobfuscated in the background with the `mapping.txt` of their GitHub release (T-149; `CRASH_MAPPINGS_PATH`, `CRASH_MAPPINGS_URL`, empty = off).

| Endpoint | Result |
|---|---|
| `POST /crashes` | `{"reports": [{time, app_version, version_code, android, device, kind: "crash"\|"anr"\|"native", thread?, exception?, frames?, causes?: [{exception, frames}]}]}` (≤ 20 reports, ≤ 64 KB each, no free-text/message fields) → `201 {"accepted": n}`. |

## Joining the family (invites)

A signed-in phone shows a QR code `picfort://join?server=<Picfort URL>&code=<code>`; the new phone redeems the code once (T-148, [ADR 0026](../docs/decisions/0026-join-invites.md)). Invites live in memory for 15 minutes, one open invite per Immich user.

| Endpoint | Result |
|---|---|
| `POST /invites` | Immich token (+ API key). `{immich_url, immich_home_url?, servers?: {<id>: {url, key}}}` (≤ 10 servers; never read by the server) → `201 {"code","expires_at","ttl_seconds"}`. Replaces the caller's open invite. |
| `DELETE /invites` | `204`: the caller's open invite no longer works. |
| `POST /join` | **Open** (no API key, no token). `{"code"}` → `{"immich_url","immich_home_url","api_key","servers"}` (`api_key` is `PICFORT_API_KEY`, `""` without), once. `404` unknown, used or expired; `429` (with `Retry-After`) after 10 wrong codes from one address in 15 minutes. |
