# Picfort — Roadmap & Status

> What comes next, in order: [specs/roadmap.md](../specs/roadmap.md). This file keeps the history
> and each task's status. Why and how: [mission](../specs/mission.md), [tech stack](../specs/tech-stack.md).

## Vision

Privacy-first family hub on top of Immich. Unified timeline of Immich + phone photos,
picture frame control, and the family's shared Wall, shopping lists and receipts, events and
birthdays, and school timetables — all on the family's own server, without any cloud service.
Data the family typed in survives updates (ADR 0016).

---

## Phases

### Phase 1 — Family Wall (new major feature)
The defining feature that sets Picfort apart from every other Immich client.
A shared digital board for the family: notes, photos, fridge-magnet-style messages.

| Task                                        | Description                                                                                                                       | Status   |
| ------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------- | -------- |
| [T-001](tasks/T-001-family-wall-backend.md) | Family Wall — Picfort server backend                                                                                              | `done`   |
| [T-002](tasks/T-002-family-wall-android.md) | Family Wall — Android screen (approved mockup, members = Immich users)                                                            | `done`   |
| [T-003](tasks/T-003-frame-mode-tablet.md)   | Frame mode on Android tablet (parent's account, settings from the Picfort server) — closed, replaced by the browser frame (T-072) | `closed` |

### Phase 2 — Fix known limitations
Gaps documented in the [README](../README.md#known-limitations) that affect day-to-day use.

| Task | Description | Status |
|------|-------------|--------|
| [T-112](tasks/T-112-local-duplicates-own-assets-only.md) | Photos — restrict checksum/name-time deduplication to the signed-in user's assets; device verification pending | `in-progress` |
| [T-004](tasks/T-004-phone-only-to-frame.md) | Send phone-only photos to frame | `done` |
| [T-005](tasks/T-005-backup-album-filter.md) | Backup: filter by album | `in-progress` |
| [T-006](tasks/T-006-backup-foreground-service.md) | Backup: fix Android 12+ 10-min background limit | `done` |

### Phase 3 — Content discovery
Surface more of what Immich already knows.

| Task | Description | Status |
|------|-------------|--------|
| [T-007](tasks/T-007-memories-screen.md) | Memories screen ("On This Day") — superseded by T-096 | `closed` |
| [T-008](tasks/T-008-people-screen.md) | People screen (browse by face) | `dropped` (reverted, Search covers it) |
| [T-009](tasks/T-009-map-view.md) | Map view (photos by location) — closed, low daily value vs MapLibre SDK weight & OSM tiles | `closed` |
| [T-015](tasks/T-015-timeline-sync-stream.md) | Timeline from Immich's sync stream (local copy, offline) | `done` |
| [T-016](tasks/T-016-justified-timeline-layout.md) | Justified timeline layout from known aspect ratios (after T-015) | `done` |

### Phase 4 — Frame enhancements
Make the picture frame smarter and more connected.

| Task | Description | Status |
|------|-------------|--------|
| [T-010](tasks/T-010-bidirectional-frame-status.md) | Show live frame status in app — closed, already shown on Family Wall (written for old frame server) | `closed` |
| [T-011](tasks/T-011-multi-frame.md) | Multi-frame support — closed, not needed (one frame per family is enough) | `closed` |

### Phase 5 — Android ecosystem
Deeper integration with Android platform features.

| Task | Description | Status |
|------|-------------|--------|
| [T-012](tasks/T-012-android-widget.md) | Home screen widget (Glance API) | `closed` |
| [T-013](tasks/T-013-material-you.md) | Material You / dynamic color & visual rebranding | `done` |

### Phase 6 — Quality & CI
Automated checks and architecture guardrails.

| Task | Description | Status |
|------|-------------|--------|
| [T-014](tasks/T-014-ci-github-actions.md) | GitHub Actions: build + screenshot tests | `done` |

### Phase 7 — Family hub
The app opens on the Family Wall; bottom tabs Wall · Shopping · Events · School · Photos.
Shared shopping lists with receipts and spending, a family events timeline linked to
Immich albums, and a school timetable per child. Data on the Picfort server (ADR 0008);
on phones with Gemini Nano (AICore), receipts can be read locally on-device (ADR 0009),
keeping everything 100% free of cloud services.

Delivery order (each milestone is usable on its own):
- **M1 shell:** T-017.
- **M2 lists:** T-018 → T-019.
- **M2b family profiles:** T-031 → T-032 (names, photos from Immich people, hidden accounts;
  after T-018). Small, and the wall is the home screen, so it goes early.
- **M3 events:** T-022 → T-023 → T-026 (albums), T-027 (today panel on the wall).
- **M3b members, birthdays, recurring events** (ADR 0010): T-033 → T-034 (add people, birth dates),
  T-035 (recurring, server) → T-036 (birthday events, server) → T-037 (Android). T-026 (albums) is independent.
- **M4 school timetable:** T-028 → T-029 → T-030 (children from Immich people).
- **M5 receipts & spending:** T-020 → T-021 → T-024 (on-device Gemini Nano) → T-025.

Events and school before receipts: no external dependency, daily use, and receipts are the
largest block. M3 and M4 are independent of each other and can swap. Server tasks T-020,
T-022, T-028 and T-031 need T-018's foundations (`store.py`, token auth for the new paths). Every
Android task except T-017 and T-026 starts with a mockup the owner approves.

| Task                                                        | Description                                                                                         | Status        |
| ----------------------------------------------------------- | --------------------------------------------------------------------------------------------------- | ------------- |
| [T-017](tasks/T-017-app-shell-bottom-nav.md)                | App shell: Wall as home, bottom navigation (5 tabs)                                                 | `done`        |
| [T-018](tasks/T-018-shopping-lists-backend.md)              | Shopping lists — server API, `shopping.db`, shared store/auth foundations                           | `done`        |
| [T-019](tasks/T-019-shopping-lists-android.md)              | Shopping lists — Android, Keep-like checklist, read-only offline copy                               | `done`        |
| [T-020](tasks/T-020-receipts-backend.md)                    | Receipts + `/spending` — server, totals typed by hand                                               | `done`        |
| [T-021](tasks/T-021-receipts-android.md)                    | Receipts — Android: add to a list, check, correct                                                   | `done`        |
| [T-022](tasks/T-022-events-backend.md)                      | Events — server API (`events.db`)                                                                   | `done`        |
| [T-023](tasks/T-023-events-android.md)                      | Events — Android: upcoming / past, add, edit                                                        | `done`        |
| [T-024](tasks/T-024-receipt-reading-gemini.md)              | Receipts — read shop, date, total on-device with Gemini Nano (Android, when supported)              | `done`        |
| [T-025](tasks/T-025-spending-summary-android.md)            | Spending summary — Android: month, 6-month bars, by shop and person                                 | `done`        |
| [T-026](tasks/T-026-event-albums-android.md)                | Events — link or create a family-shared Immich album (Android)                                      | `done`        |
| [T-027](tasks/T-027-wall-today-panel.md)                    | Family Wall — today panel: date and the day's event                                                 | `done`        |
| [T-028](tasks/T-028-school-timetable-backend.md)            | School timetable — server API (`school.db`): children, bell schedule, lessons, activities           | `done`        |
| [T-029](tasks/T-029-school-timetable-android.md)            | School timetable — Android: child chips, "finishes at", week by day, editing                        | `done`        |
| [T-030](tasks/T-030-children-immich-people.md)              | Children from Immich people: face photo, per-parent link, "Photos of Ola"                           | `closed`      |
| [T-031](tasks/T-031-family-profiles-backend.md)             | Family profiles — server (`family.db`): display name, photo, hidden, per Immich user                | `done`        |
| [T-032](tasks/T-032-family-settings-android.md)             | Family settings — Android: rename, photo from Immich people, hide; one source of members            | `done`        |
| [T-033](tasks/T-033-family-members-birthdays-server.md)     | Family members without Immich + birth dates — server (`family.db` v2)                               | `done`        |
| [T-034](tasks/T-034-family-add-members-birthday-android.md) | Family settings — Android: add people, Immich badge, birth date                                     | `done`        |
| [T-035](tasks/T-035-recurring-events-server.md)             | Recurring events — server (weekly / monthly / yearly, end date; `events.db` v2)                     | `done`        |
| [T-036](tasks/T-036-birthday-events-server.md)              | Birthdays as events — server (`events.db` v3)                                                       | `done`        |
| [T-037](tasks/T-037-events-repeat-birthdays-android.md)     | Events — Android: repeat, birthdays with age                                                        | `done`        |
| [T-038](tasks/T-038-visual-rebranding-and-icon.md)          | Visual rebranding — app icon, warm palette & floating nav bar                                       | `done`        |
| [T-039](tasks/T-039-event-reminders-android.md)             | Event & birthday reminders — Android notifications                                                  | `done`        |
| [T-040](tasks/T-040-shopping-reminders-android.md)          | Shopping list reminders — Android notifications                                                     | `done`        |
| [T-041](tasks/T-041-wishlist-backend.md)                    | Wishlist & link preview — server API (`shopping.db` v2)                                             | `done`        |
| [T-042](tasks/T-042-wishlist-android.md)                    | Wishlist carousel & event linking — Android                                                         | `done`        |
| [T-052](tasks/T-052-photos-family-carousel.md)              | Photos — family carousel, photos of one person (per-parent link to Immich people)                   | `done`        |
| [T-053](tasks/T-053-events-who.md)                          | Events — who the event is for (family members on an event)                                          | `done`        |
| [T-054](tasks/T-054-events-member-filter.md)                | Events — filter the list by family member                                                           | `done`        |
| [T-055](tasks/T-055-birthday-photos.md)                     | Events — photos from past birthdays in a birthday's detail                                          | `done`        |
| [T-056](tasks/T-056-birthday-year-to-timeline.md)           | Events — a birthday's year opens Photos on that day                                                 | `done`        |
| [T-057](tasks/T-057-search-by-people.md)                    | Photos — search by Immich people                                                                    | `done`        |
| [T-058](tasks/T-058-one-page-setup.md)                      | First start on one screen (Immich + Picfort server); https:// by default                            | `done`        |
| [T-059](tasks/T-059-timeline-local-duplicates.md)           | Photos — phone copies already in Immich show once (checksum, name + time)                           | `done`        |
| [T-060](tasks/T-060-search-people-row-order.md)             | Search — people row keeps its order; picks from "All people" join at the end                        | `done`        |
| [T-061](tasks/T-061-album-video-duration.md)                | Albums with a video wouldn't open (bucket duration in ms since Immich v3)                           | `done`        |
| [T-062](tasks/T-062-immich-v3-contract.md)                  | Immich v3 contract tests (real 3.3 responses), unexpected errors named and logged                   | `done`        |
| [T-063](tasks/T-063-backup-count-queue-stop.md)             | Backup — right "in Immich" count, upload queue with thumbnails, Stop                                | `done`        |
| [T-064](tasks/T-064-backup-home-network.md)                 | Backup — large videos via the home-network address (Cloudflare 100 MB limit); debug logger OOM fix  | `done`        |
| [T-065](tasks/T-065-wall-waits-for-timeline-sync.md)        | Family Wall slow after an update: no longer waits for the Immich users sync                         | `done`        |
| [T-066](tasks/T-066-school-children-from-family.md)         | School: children picked from family members, avatar row with "+" as on the Wall                     | `done`        |
| [T-067](tasks/T-067-backup-original-files.md)               | Backup uploads originals (ACCESS_MEDIA_LOCATION): no duplicates, locations kept                     | `done`        |
| [T-068](tasks/T-068-goes-to-school-in-family.md)            | "Goes to school" switch in Family settings; School's "+" opens Family; "+" without caption          | `done`        |
| [T-069](tasks/T-069-school-weekend-flicker.md)              | School: no flicker after editing with Saturday/Sunday chosen                                        | `done`        |
| [T-070](tasks/T-070-delete-album.md)                        | Photos: delete an Immich album (⋮ in the album, owner only; photos stay)                            | `done`        |
| [T-071](tasks/T-071-search-media-type.md)                   | Search: All / Photos / Videos switch (with text, people, or alone)                                  | `done`        |
| [T-072](tasks/T-072-browser-frame.md)                       | The frame in a web browser (`/frame`, full colour, behind the server key; tablet as a second frame) | `done`        |
| [T-073](tasks/T-073-per-viewer-member-faces.md)             | Family: each Immich user sees members' faces from their own Immich people                           | `done`        |
| [T-074](tasks/T-074-gemini-app-functions.md)                | Gemini Assistant integration via Android AppFunctions (school, events, birthdays, shopping, wall)   | `done`        |
| [T-075](tasks/T-075-schema-migrations.md)                   | Schema migrations everywhere: no store starts empty (ADR 0016); **before T-041**                    | `done`        |

### Phase 8 — Modular Architecture (Agentic Pair Programming)
Deconstruct monolithic `:app` into isolated feature slices and core foundations (ADR 0011).
Enables AI agents to operate within compact, focused context windows with per-module `AGENTS.md`
and fast isolated snapshot testing (`./gradlew :feature:<name>:verifyPaparazziDebug`).

| Task | Description | Status |
|------|-------------|--------|
| [T-043](tasks/T-043-modularization-foundation-core-model.md) | Build-logic convention plugins & pure domain `:core:model` | `done` |
| [T-044](tasks/T-044-modularization-core-ui.md) | Design system & shared UI components `:core:ui` | `done` |
| [T-045](tasks/T-045-modularization-core-network-database.md) | Network infrastructure `:core:network` & persistence `:core:database` | `done` |
| [T-046](tasks/T-046-modularization-feature-shopping.md) | Feature slice `:feature:shopping` (lists, offline copy, local snapshots) | `done` |
| [T-047](tasks/T-047-modularization-feature-events.md) | Feature slice `:feature:events` (upcoming, form, detail, local snapshots) | `done` |
| [T-048](tasks/T-048-modularization-feature-family.md) | Feature slice `:feature:family` (settings, members, birth dates, local snapshots) | `done` |
| [T-049](tasks/T-049-modularization-feature-wall.md) | Feature slice `:feature:wall` (dashboard, today panel, member chips, local snapshots) | `done` |
| [T-050](tasks/T-050-modularization-feature-timeline-frame.md) | Feature slices `:feature:timeline` & `:feature:frame` | `done` |
| [T-051](tasks/T-051-modularization-app-shell-cleanup.md) | Thin `:app` shell, root navigation assembly & architecture boundary guard | `done` |

Decided by the owner (2026-11-11), as recommended:
- ~~**Schema changes:** no migrations, `.bak` and start empty (ADR 0008).~~ Reversed by the
  owner on 2026-11-16: every schema change ships a migration, nothing starts empty (ADR 0016, T-075).
- **Shopping away from home:** a connection is not assumed; T-019 keeps a read-only copy of
  the lists on the phone; checking items off offline is v2.
- **Deleting** a list, event or receipt: the creator only; anyone can edit, and archive a list.
- **Currency:** one for the whole server (`CURRENCY=PLN`); a receipt from abroad is typed in PLN.
- **Today panel without an event today** (T-027): "Next: …" for an event within 30 days,
  otherwise only the date.
- **"Ola finishes at 13:40" in the wall's today panel:** not in T-027 or T-029; a small
  follow-up task once both are done.
- **Family members beyond Immich, birthdays, recurring events** (ADR 0010, owner request 2026-11-11): manual
  members live in `family.db`; a birth date creates a yearly birthday event; events repeat weekly, monthly
  or yearly with an optional end date; `family.db` and `events.db` get additive migrations (ADR 0008's
  "no migrations" no longer applies to them).
- **Children are not linked to Immich users;** the server keeps an unused `immich_user_id`
  column so a later link needs no schema change.
- **Children can be chosen from Immich people** (face recognition), with the face as their
  photo, and each parent can browse the child's photos from their own library (T-030). The
  link is per parent, because Immich people are per user.
- **Family members can be renamed, get a photo from Immich people, and be hidden** (T-031,
  T-032). It is family-wide configuration: anyone can change it for any member. The "test" in
  the name rule (PR #37) stays as the default for members without a setting.
- **Deleting a child** (and its timetable): anyone, after a confirmation (either parent must
  be able to).
- **Five tabs:** Wall · Shopping · Events · School · Photos. It is the Material maximum: a sixth
  section later needs a "More" tab or moving something out.

---

### Phase 9 — School journal (optional, removable)
Grades and messages (with a "new" dot and notifications) from the family's [school-server](https://github.com/ljarka/school-server),
in one removable module `:feature:school-journal` ([spec](specs/school-journal.md), ADR 0017).

| Task | Description | Status |
|------|-------------|--------|
| [T-076](tasks/T-076-school-journal-module-setup.md) | Module, API client, setup screen, icon on Wall & School, fake server | `done` |
| [T-077](tasks/T-077-school-journal-badge.md) | Red dot badge when there is something new | `done` |
| [T-078](tasks/T-078-school-journal-messages.md) | Messages: list, unread, read/unread, read all, message screen | `done` |
| [T-079](tasks/T-079-school-journal-grades.md) | Grades: by subject with averages, New markers, details | `done` |
| [T-080](tasks/T-080-school-journal-sync-status.md) | Sync now, status sheet, last successful sync | `done` |
| [T-081](tasks/T-081-school-journal-offline-device-test.md) | Offline copy, Maestro flows, removal dry run | `done` |
| [T-082](tasks/T-082-school-journal-notifications.md) | Notifications: new grades, changed grades, new messages | `done` |

---

### Phase 10 — Family touches
Small things the family asked for while using the app.

| Task | Description | Status |
|------|-------------|--------|
| [T-083](tasks/T-083-wishlist-photo-from-phone.md) | Wishlist: take a photo or choose one from the phone | `done` |
| [T-084](tasks/T-084-wall-reactions.md) | Family Wall: reactions (❤️ 👍 …) and a notification for the first one | `done` |
| [T-088](tasks/T-088-hide-screenshots-documents.md) | Hide screenshots & documents on Photos timeline and frame slideshow (EXIF + Immich OCR) | `done` |
| [T-089](tasks/T-089-ollama-photo-insights-cleanup.md) | Ollama photo insights, Immich `ai/*` tagging & Clean up screen (ADR 0019) | `done` |
| [T-090](tasks/T-090-search-tags-and-best-frame-mode.md) | Immich tag chips in Search & "Best photos only" frame mode | `done` |
| [T-091](tasks/T-091-wall-frame-photo.md) | Family Wall: show the current `/frame/photo` card (tapping opens Frame) | `done` |
| [T-092](tasks/T-092-timeline-settings-and-tags.md) | Settings -> Timeline: hide screenshots/documents & delete Immich tags | `done` |
| [T-093](tasks/T-093-photo-ai-review-fixes.md) | Review fixes: photo AI worker robustness, sensitive photos off the frame, `ai/*` tags | `done` |
| [T-094](tasks/T-094-best-of-month-carousel.md) | Timeline: "Best of the month" strip from `ai/best/frame-worthy` | `done` |
| [T-095](tasks/T-095-server-dashboard.md) | Server dashboard: `/dashboard` page (health, version, photo AI coverage, stores, recent problems) | `done` |
| [T-096](tasks/T-096-memories-screen.md) | Memories screen from Immich, opened by a "Memories" button on the Wall's frame card | `done` |
| [T-097](tasks/T-097-photo-details-tags.md) | Photo details: Immich tags as chips on top | `done` |
| [T-098](tasks/T-098-suggested-albums.md) | Suggested albums from location/date clusters & Ollama naming on Albums screen | `done` |
| [T-099](tasks/T-099-ai-labels-beat-guesses.md) | "Hide screenshots & documents": the AI's category beats the EXIF/OCR guesses (timeline, frame) | `done` |
| [T-100](tasks/T-100-tag-opens-search.md) | Tapping a tag in Details opens Search filtered by it | `done` |
| [T-101](tasks/T-101-device-check-and-fast-scroll.md) | Maestro check of Best/tags/search; fast scroll fixes (tab bar, dead zone, haptics) | `done` |
| [T-102](tasks/T-102-memories-hide-sensitive.md) | Memories never show photos the AI marked sensitive (`/photo-insights/labels`, Room `ai_labels`) | `done` |
| [T-103](tasks/T-103-stricter-best.md) | Stricter "Best": quality 5, selective prompt, old Best tags removed | `done` |
| [T-104](tasks/T-104-member-libraries-photo-ai.md) | Photo AI for every family member: own Immich key from the app, libraries in turn (ADR 0020) | `done` |
| [T-105](tasks/T-105-wall-frame-photo-stale.md) | Wall frame card showed an old photo after a server restart (versions now unique) | `done` |
| [T-106](tasks/T-106-wall-frame-backdrop.md) | Family Wall background: the frame's photo, blurred (like album art in a music player) | `done` |
| [T-107](tasks/T-107-timeline-best-backdrop.md) | Timeline background: the month's first Best photo, blurred (`PhotoBackdrop` in `:core:ui`) | `done` |
| [T-113](tasks/T-113-similar-shots-cleanup.md) | Clean up "Similar" tab: dHash bursts per owner, AI picks the best shot; backfill for earlier analyses | `done` |
| [T-114](tasks/T-114-timeline-polish-and-album-suggestions.md) | Glass fast scroll pill (`MM, yyyy`), suggested album photo preview, legacy suggestions given an owner | `done` |

---

### Phase 11 — Easy self-hosting
Another family installs Picfort in under an hour, without help ([roadmap](../specs/roadmap.md#1-easy-self-hosting)).

| Task | Description | Status |
|------|-------------|--------|
| [T-085](tasks/T-085-install-guide.md) | Install guide: from "I have Immich" to "the app is connected" (`INSTALL.md`) | `in-progress` |
| [T-086](tasks/T-086-first-run-checks.md) | First-run checks: each setup mistake says what to fix (app and server log) | `done` |
| [T-087](tasks/T-087-release-notes-upgrades.md) | Release notes & upgrades: grouped changelog + upgrade guide on every release page | `done` |

---

### Phase 12 — Hardening, performance & review fixes
Follow-up items from the 2026-11-28 review of T-088..T-107 and earlier server/Android code.

| Task | Description | Status |
|------|-------------|--------|
| [T-108](tasks/T-108-hardening-privacy-and-review-fixes.md) | Hardening & P0 fixes: `owner_id` isolation in `/photo-insights/*` & frame, wishlist SSRF, `SecurePreferencesStore` Keystore recovery, cache bounds, `PhotoBackdrop` & `server_user()` fixes | `done` |
| [T-109](tasks/T-109-server-and-timeline-performance.md) | Performance & reliability (P1): SQLite WAL + safe backups, `requests.Session`, `PhotoAiWorker` locks & chunking, decoupled `SyncTimelineSource` refresh + ETag, backdrop debounce | `done` |
| [T-110](tasks/T-110-monolith-cleanup-and-di.md) | Split oversized files (`photo_ai.py`, `app.py`, `MainActivity.kt`, large screens) & minor DI/naming cleanup | `done` |
| [T-111](tasks/T-111-coroutines-runtest-migration.md) | Migrate coroutine unit tests from `runBlocking` to `runTest` | `done` |
| [T-115](tasks/T-115-task-ids-and-docs-only-ci.md) | Process: `scripts/next-task-id.sh` (no reused task numbers) and no Android CI run for docs-only pushes | `done` |
| [T-116](tasks/T-116-crash-reports.md) | Crash & ANR reports from the phones to the own server, grouped on the dashboard, no messages; `mapping.txt` on releases + `retrace.sh` ([ADR 0021](decisions/0021-crash-reports-to-own-server.md)) | `in-progress` |
| [T-117](tasks/T-117-device-flows-green.md) | All Maestro device flows green again (test server rebuild script, permissions, exact alarms, stale data); new album and Trash/Clean up flows; `http://` autocorrect and Add person fixes | `done` |
| [T-118](tasks/T-118-sensitive-cleanup-and-viewer-trash.md) | Clean up "Sensitive" filter (AI `is_sensitive`), Move to trash in the full-screen viewer, photo-frame icon for "Show on frame" | `done` |
| [T-119](tasks/T-119-share-upload-and-dateless-photos.md) | Share → "Upload to Picfort" from a file manager or gallery; phone photos without a date taken show under the file date | `in-progress` |
| [T-120](tasks/T-120-viewer-partner-badge.md) | Partner badge in the full-screen viewer; no trash for partners' photos | `done` |

---

### Phase 13 — Dedicated Videos & Video AI
Video-first browsing from the Photos tab (Instagram-style auto-play feed → TikTok-style vertical pager) with optional local transcription and descriptions in the family's Ollama ([ADR 0022](decisions/0022-video-ai-whisper-and-feed.md)).

| Task | Description | Status |
|------|-------------|--------|
| [T-121](tasks/T-121-videos-feed-and-reels-android.md) | Videos screen (Android): icon next to Albums, Instagram-style muted auto-play feed & TikTok-style full-screen vertical pager with sound | `done` |
| [T-122](tasks/T-122-video-ai-whisper-server.md) | Video AI worker (`picfort-server`): `ffmpeg` extraction, transcription in Ollama (`gemma4:e4b`, cut at pauses into captions) & optional descriptions (`video_ai.db`) | `done` |
| [T-123](tasks/T-123-video-transcripts-and-captions-android.md) | Videos screen (Android): Room cache for `/video-insights/*`, AI descriptions, tap-to-seek transcript sheet & live CC captions | `done` |
| [T-124](tasks/T-124-videos-polish-and-immich-descriptions.md) | Videos: location & description on feed cards, top-first auto-play, dimmed inactive cards, blurred backdrops, hairline progress, no Share; descriptions only in Immich | `done` |
| [T-125](tasks/T-125-best-videos-llm.md) | Best videos: LLM scores quality & interest, `ai/best/video` tag, Best filter on the Videos screen | `done` |
| [T-126](tasks/T-126-videos-two-cards-per-screen.md) | Videos feed: each card reserves half the viewport — two videos per screen, location & description under the video | `done` |
| [T-127](tasks/T-127-videos-date-under-video.md) | Videos feed: date under the video, location flush right on its line, hairline progress bar on the card | `done` |
| [T-128](tasks/T-128-video-exif-backfill.md) | Bug: older videos show no location/description on the feed — Immich checkpoints EXIF; one-time REST backfill | `in-progress` |
| [T-129](tasks/T-129-videos-portrait-taller.md) | Videos feed: portrait cards reserve 3/4 of the viewport, landscape half — vertical videos get more space | `done` |
| [T-130](tasks/T-130-one-ollama-slot.md) | One Ollama slot: video AI starts 15 min after photo AI; shared lock — never two batches at once (ADR 0024) | `done` |
| [T-131](tasks/T-131-video-faces-immich-people.md) | Video AI: LLM gates face presence (`ai/face`), then Immich ML matches keyframe faces to people; `ai/person/*` tags | `done` |
| [T-132](tasks/T-132-videos-feed-crop.md) | Videos feed: playing video cropped to fill its card (ZOOM), no blurred letterbox bars | `done` |
| [T-133](tasks/T-133-face-matching-fresh-install.md) | Face matching for fresh installs: compose network blocks, example.env, INSTALL.md guide, ML startup ping hint | `done` |
| [T-134](tasks/T-134-dashboard-video-ai-stats.md) | Dashboard: video AI face stats — matching on/off, references, gate count, people tagged (`people_json`, v4) | `done` |
| [T-135](tasks/T-135-feed-card-stable-size.md) | Videos feed: card video area = slot minus text in both thumbnail and playing state (`SubcomposeLayout`, clip) | `done` |
| [T-136](tasks/T-136-video-exif-backfill-unblocked.md) | EXIF backfill beside the sync + refresh on Videos visit — locations/descriptions reach the phone | `done` |
| [T-137](tasks/T-137-video-ai-playable-first.md) | Video AI picks playable-length videos first; deep scan advances every batch | `done` |
| [T-138](tasks/T-138-video-backfill-resumable.md) | Video EXIF backfill saved in chunks and single-flight; video AI stays on a full page | `done` |
| [T-139](tasks/T-139-video-ai-more-keyframes.md) | Video AI: 3–8 keyframes by duration (one per 15 s) for descriptions and faces | `done` |
| [T-140](tasks/T-140-immich-permissions-and-playback-fallback.md) | Missing Immich permissions (`person.read`, `partner.read`, `asset.update`) once on the dashboard; original video when playback is unreadable | `done` |
| [T-141](tasks/T-141-renew-member-photo-ai-key.md) | Member photo AI keys get `person.read`; "Renew key" in Settings swaps in a new key; `missing_permissions` per member | `done` |
| [T-142](tasks/T-142-corrupted-files-in-cleanup.md) | Corrupted unreadable videos & photos in Clean up (Low quality + `ai/cleanup/low-quality` tag, v4→v5 backfill) + Trash empty-slots fix (`timeline/buckets?isTrashed=true`) | `done` |
| [T-143](tasks/T-143-locked-folder.md) | Immich Locked Folder tile in Albums (PIN unlock/lock, `visibility=locked`) & open/closed padlock toggle in full-screen viewer | `done` |
| [T-144](tasks/T-144-share-and-lock-from-timeline.md) | Share in the full-screen viewer (incl. Search) & "Lock" in the timeline selection sheet — moves to Locked Folder and deletes phone copies (like Clean up) | `done` |
| [T-145](tasks/T-145-memories-refresh-on-new-day.md) | Memories re-fetch on ON_START / new day (≤1/min) — overnight-generated memories no longer need a manual Refresh | `in-progress` |
| [T-146](tasks/T-146-wall-post-card-comments.md) | Family Wall: one feed of light post cards (React/Comment pills, last 2 comments), flat comments in a full-screen window, comment notifications | `done` |
| [T-147](tasks/T-147-wall-links-memes-reels.md) | Family Wall: link previews (server unfurl, SSRF-safe), GIF memes (keyboard stickers), reels as link cards opening the app | `done` |
| [T-148](tasks/T-148-join-family-qr.md) | Join the family with a QR code (one-time invite, `picfort://join`, Google code scanner); Settings → Servers screen | `in-progress` |
| [T-149](tasks/T-149-readable-crash-traces.md) | Readable crash traces: the server deobfuscates release reports with the release's `mapping.txt`, groups across releases, Copy on the dashboard ([ADR 0021](decisions/0021-crash-reports-to-own-server.md)) | `done` |

---

### Phase 14 — Family map
Where the family is now, on a map opened from the Family Wall's toolbar ([ADR 0027](decisions/0027-family-map.md)).

| Task | Description | Status |
|------|-------------|--------|
| [T-150](tasks/T-150-locations-server.md) | Server: last position per member (`/locations`), no history, deleted when sharing stops | `done` |
| [T-151](tasks/T-151-location-sharing-android.md) | Phone sends its position in the shared 15-min job; "Share my location" switch (on by default) & permissions | `in-progress` |
| [T-152](tasks/T-152-family-map-screen.md) | Map screen: photo pins, people row, age of the position; icon in the Family Wall toolbar; "Find things" opens Find Hub | `done` |
| [T-153](tasks/T-153-photos-on-family-map.md) | "Photos" switch on the map: best Immich photos by location, clustered, of everyone or one person | `done` |
| [T-154](tasks/T-154-wall-post-location.md) | Place on a Wall post, by hand; the same posts are notes on the map, also added there, only where you are now | `done` |
| [T-155](tasks/T-155-map-controls-and-my-location.md) | Map controls: glass filters apart from icon-only actions, "My location" button | `done` |

---

### Phase 15 — Picfort on iPhone
The family features on an iPhone, from the same code as on Android. The pilot with School worked and the owner said
yes on 2026-12-23 ([ADR 0028](decisions/0028-iphone-shared-kotlin.md)). What comes next: [roadmap](../specs/roadmap.md#4-picfort-on-iphone).

| Task | Description | Status |
|------|-------------|--------|
| [T-156](tasks/T-156-shared-core-modules.md) | `:core:model` and `:core:ui` also compile for iOS; server contract in the new `:core:server`; CI runs all unit tests | `done` |
| [T-157](tasks/T-157-school-shared-code.md) | School moves to `:shared:school`; Android looks and works the same | `done` |
| [T-158](tasks/T-158-school-on-iphone.md) | School on a real iPhone against the test server, then the owner's decision | `done` |
| [T-159](tasks/T-159-iphone-code-on-main.md) | The pilot's branch on `main`; CI compiles and tests the iPhone app on a Mac | `done` |
| [T-160](tasks/T-160-events-shared-code.md) | Events moves to `:shared:events`; Android looks and works the same | `done` |
| [T-161](tasks/T-161-events-on-iphone.md) | Events on the iPhone: a tab bar, members with names, colors and photos | `in-progress` |
| [T-162](tasks/T-162-shopping-shared-code.md) | Shopping moves to `:shared:shopping`; Android looks and works the same | `in-progress` |
| [T-163](tasks/T-163-shopping-on-iphone.md) | Shopping on the iPhone: lists with the offline copy, receipts, spending | `in-progress` |
| [T-164](tasks/T-164-gift-ideas-on-iphone.md) | Gift ideas on the iPhone, above the lists and in an event | `draft` |
| [T-165](tasks/T-165-family-shared-code.md) | Family moves to `:shared:family`; Android looks and works the same | `in-progress` |
| [T-166](tasks/T-166-family-on-iphone.md) | Family on the iPhone: members, their settings, children in School | `in-progress` |
| [T-167](tasks/T-167-wall-shared-code.md) | The Family Wall moves to `:shared:wall`; Android looks and works the same | `in-progress` |
| [T-168](tasks/T-168-wall-on-iphone.md) | The Wall on the iPhone: posts with photos, reactions, comments, moving GIFs | `in-progress` |
| [T-169](tasks/T-169-setup-shared-code.md) | The setup page moves to `:shared:setup`; Android looks and works the same | `in-progress` |
| [T-170](tasks/T-170-setup-on-iphone.md) | The setup page on the iPhone, joining with the family's QR code | `in-progress` |
| [T-171](tasks/T-171-iphone-installing-and-notifications-decisions.md) | Installing and notifications on the iPhone: the owner's two decisions (ADR 0029, 0030) | `done` |
| [T-172](tasks/T-172-event-reminders-on-iphone.md) | Event reminders on the iPhone, planned by code shared with Android | `in-progress` |
| [T-173](tasks/T-173-shopping-reminders-on-iphone.md) | Shopping reminders on the iPhone, with times, texts and the sheet shared with Android | `in-progress` |
| [T-174](tasks/T-174-wall-news-on-iphone.md) | Wall news on the iPhone when iOS wakes the app | `in-progress` |

---

## Task statuses

- `draft` — idea captured, not yet designed
- `ready` — fully designed, an agent can implement without further questions
- `in-progress` — currently being implemented
- `done` — implemented and verified

---

## Architecture decisions

| ADR | Decision |
|-----|----------|
| [0001](decisions/0001-architecture-overview.md) | Three-tier architecture: Immich + Android + Picfort server |
| [0002](decisions/0002-family-wall-storage.md) | Family Wall lives in the Picfort server's SQLite |
| [0003](decisions/0003-display-strategy.md) | ~~Tablet as primary display target~~ — superseded by 0014 |
| [0004](decisions/0004-network-auth.md) | No auth on the frame endpoints (trusted local network; see 0006, 0007) |
| [0005](decisions/0005-timeline-sync-stream.md) | Timeline from a local copy synced with Immich's sync stream |
| [0006](decisions/0006-family-wall-auth.md) | Family Wall checks the caller's Immich token (supersedes 0004 for `/wall`) |
| [0007](decisions/0007-server-api-key.md) | Optional `PICFORT_API_KEY` for a server reachable from outside (e.g. Cloudflare Tunnel) |
| [0008](decisions/0008-family-hub-storage.md) | Shopping lists, receipts, events, school timetables on the Picfort server, one SQLite file per feature (schema changes: 0016) |
| [0009](decisions/0009-receipts-gemini.md) | Receipts read on-device with Gemini Nano when supported by the phone |
| [0010](decisions/0010-family-members-birthdays-recurring-events.md) | Manual family members, birth dates & recurring events with additive migrations |
| [0011](decisions/0011-modular-architecture.md) | Multi-module architecture optimized for AI Agent pair programming |
| [0012](decisions/0012-serial-ksp.md) | One KSP task at a time |
| [0013](decisions/0013-ktlint.md) | ktlint for Kotlin code style, checked in CI |
| [0014](decisions/0014-browser-frame.md) | The frame in a web browser (`/frame`), only behind the server key |
| [0015](decisions/0015-event-reminders-on-the-phone.md) | Event reminders planned and stored on each phone (AlarmManager + 6-hourly re-plan) |
| [0016](decisions/0016-schema-migrations.md) | Data survives schema changes: a migration for every bump |
| [0017](decisions/0017-school-journal-removable-module.md) | School journal in one removable module, own server and key, no `:core` changes |
| [0018](decisions/0018-wall-reaction-notifications.md) | Wall reaction notifications: the author's phone asks every 15 min, no push service |
| [0019](decisions/0019-ollama-photo-insights.md) | Optional server-side Ollama photo insights, `ai/*` Immich tags & Clean up screen |
| [0020](decisions/0020-member-immich-keys-for-photo-ai.md) | Family members' own Immich API keys for the photo AI, added from the app |
| [0021](decisions/0021-crash-reports-to-own-server.md) | Crash reports to the family's own server, without exception messages |
| [0022](decisions/0022-video-ai-whisper-and-feed.md) | Dedicated Videos feed (Instagram/TikTok) & optional local speech-to-text + Ollama video AI |
| [0023](decisions/0023-video-descriptions-only-in-immich.md) | Video descriptions live only in Immich; `video_ai.db` keeps transcripts (amends 0022) |
| [0024](decisions/0024-one-ollama-slot.md) | One Ollama slot: photo AI and video AI staggered starts + shared batch lock |
| [0025](decisions/0025-video-faces-immich-ml.md) | Video faces: LLM presence gate, Immich ML embeddings matched to Immich people, `ai/person/*` tags |
| [0026](decisions/0026-join-invites.md) | Joining the family: one-time invite codes from the Picfort server in a `picfort://join` QR, open `/join`, `JoinableServer` |
| [0027](decisions/0027-family-map.md) | Family map: last position only, sent by the shared 15-min job; MapLibre + OpenFreeMap tiles as an exception to "no cloud" |
| [0028](decisions/0028-iphone-shared-kotlin.md) | Picfort on iPhone: family features in shared Kotlin (Compose Multiplatform); photos, backup, map and frame stay on Android |
| [0029](decisions/0029-installing-on-iphone.md) | Installing on an iPhone: a free Apple ID and the owner's Mac for now; TestFlight when the family is to use it daily |
| [0030](decisions/0030-iphone-notifications.md) | iPhone notifications: reminders planned on the phone, Wall news when iOS wakes the app, no push |
