# Picfort

[![CI](https://github.com/ljarka/Picfort/actions/workflows/ci.yml/badge.svg)](https://github.com/ljarka/Picfort/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/ljarka/Picfort)](https://github.com/ljarka/Picfort/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/ljarka/Picfort/total)](https://github.com/ljarka/Picfort/releases)
[![Lines of code](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/ljarka/Picfort/badges/loc.json)](.github/workflows/badges.yml)

Picfort is a private family hub on top of a self-hosted [Immich](https://immich.app) photo server. It shows your Immich library and the photos on your phone in one timeline, and adds what the family shares day to day: a Family Wall, shopping lists with receipts and spending, events and birthdays, and school timetables. Everything lives on your own small Picfort server next to Immich, which can also drive a picture frame; no cloud service is involved.

> **Status:** early, personal project.

**Install:** [INSTALL.md](INSTALL.md) takes you from a running Immich to every phone connected, in about 45 minutes.

## Screenshots

| Family Wall (frame & backdrop) | Family Wall (dark) | Photos (Best & backdrop) | Memories |
|---|---|---|---|
| <img src="feature/wall/src/test/snapshots/images/com.github.ljarka.picfort.ui.wall_WallScreenshotTest_wall_frame_backdrop.png" width="200" alt="Family Wall with frame photo and blurred backdrop"> | <img src="feature/wall/src/test/snapshots/images/com.github.ljarka.picfort.ui.wall_WallScreenshotTest_wall_frame_backdrop_dark.png" width="200" alt="Family Wall dark theme"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_timeline_best_backdrop.png" width="200" alt="Photos timeline with Best of the month and blurred backdrop"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_memories.png" width="200" alt="Memories"> |

| Albums | Suggested album | Search & people | AI Clean up (similar) |
|---|---|---|---|
| <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_albums.png" width="200" alt="Albums"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_suggested_album_preview.png" width="200" alt="Suggested album preview"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_search_people_with_text.png" width="200" alt="Search with people and text"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_cleanup_similar.png" width="200" alt="AI Clean up similar photos"> |

| Shopping & wishlist | Shopping list & receipts | Spending | Picture frame |
|---|---|---|---|
| <img src="feature/shopping/src/test/snapshots/images/com.github.ljarka.picfort.ui.shopping_ShoppingScreenshotTest_wishlist_carousel.png" width="200" alt="Shopping lists and wishlist"> | <img src="feature/shopping/src/test/snapshots/images/com.github.ljarka.picfort.ui.shopping_ShoppingScreenshotTest_shopping_list_with_receipts.png" width="200" alt="Shopping list with receipts"> | <img src="feature/shopping/src/test/snapshots/images/com.github.ljarka.picfort.ui.shopping_SpendingScreenshotTest_spending_with_data.png" width="200" alt="Monthly spending"> | <img src="feature/frame/src/test/snapshots/images/com.github.ljarka.picfort.ui.frame_FrameScreenshotTest_frame.png" width="200" alt="Picture frame settings"> |

| Events | Birthday photos | School timetable | Photo details & tags |
|---|---|---|---|
| <img src="app/src/test/snapshots/images/com.github.ljarka.picfort.screenshots_ScreenshotTest_events_upcoming.png" width="200" alt="Upcoming family events"> | <img src="feature/events/src/test/snapshots/images/com.github.ljarka.picfort.ui.events_EventsScreenshotTest_event_detail_birthday_photos.png" width="200" alt="Birthday event with photos by year"> | <img src="feature/school/src/test/snapshots/images/com.github.ljarka.picfort.ui.school_SchoolScreenshotTest_during_school.png" width="200" alt="School timetable"> | <img src="feature/timeline/src/test/snapshots/images/com.github.ljarka.picfort.ui.timeline_TimelineScreenshotTest_details.png" width="200" alt="Photo details and AI tags"> |

These are rendered from the app's UI code with sample photos by the [screenshot tests](#screenshot-tests). They are regenerated whenever the UI changes, so they always match the code.

## Features

- **Family hub.** The app opens on the Family Wall. A bottom bar switches between Wall, Shopping, Events, School and Photos; each tab keeps its place.
- **Shopping lists & wishlist.** Shared lists for the family, like Google Keep: check items off, checked ones fold away with the avatar of who checked them, add item after item without closing the keyboard, delete with Undo, archive. An open list updates every 10 seconds. Without a connection (in the shop) the last loaded lists stay readable. Lists live on the Picfort server. The bell on a list sets a reminder on your phone ("Tomorrow at 10:00", or any date and time): the notification lists what is left to buy, opens the list, or snoozes for an hour, and stays quiet when everything is already checked off. A shared **Wishlist** carousel sits above the lists with link previews, reservations, and event tags (e.g. birthdays).
- **Receipts and spending.** Add a receipt photo to a list; on phones with Gemini Nano the shop, date and total are read on the phone itself (otherwise typed by hand). The Spending screen (bar-chart icon on the Shopping tab) shows the month's total, the last six months as bars, spending by shop and by person, and the month's receipts.
- **One timeline.** Photos from Immich and from the phone's MediaStore (the last 24 months) are merged and grouped by month, newest first, over a blurred backdrop tinted by the top month's best photo. A cloud icon shows where each image comes from. The family's avatar row sits on top: tap a member to see only the photos with them (their face is chosen in Family settings). Optional **Best of the month** strips highlight standout shots, and screenshots/documents can be hidden in **Settings → Timeline**.
- **Aspect-ratio grid.** A 4-column grid where wide photos take more columns. The number of rows per month is cached so the scrollbar is right before the images load.
- **Fast scroll.** A draggable frosted-glass month pill (powered by Haze) with per-month haptic ticks that shows the month you're scrolling to.
- **Offline-first cache.** Months and assets are stored in Room. Cached data is shown at once and refreshed in the background. Pull down to refresh.
- **Viewer.** A swipeable full-screen pager with pinch-to-zoom and a shared-element transition from the grid.
- **Memories.** Immich "On this day" memories (Today, Saved, Earlier), accessible from the **Memories** button on the Family Wall's frame card.
- **Backup.** Uploads the phone's photos and videos to Immich in the background (WorkManager). You can limit it to Wi-Fi or to while charging. Files Immich already has are detected by SHA-1 checksum and not uploaded again, and phone copies of backed-up photos are hidden so nothing shows twice.
- **Video.** Phone and Immich videos play in the viewer (Media3), with a duration badge in the grid.
- **Details.** Immich tags, date, camera, lens, exposure, size, place, people and a map link for each item.
- **Selection actions.** Long-press to select items, then share, download to the phone, send to the frame, or delete. Deleted items go to Immich's or the phone's trash.
- **Albums & suggested albums.** Browse and delete your own Immich albums, and add selected items to an existing or new album. With Photo AI enabled, **Suggested albums** groups unassigned trips/events and lets you preview all photos before creating or dismissing an album.
- **Search.** Immich smart search ("dog on the beach"), with results that page in as you scroll, All / Photos / Videos filter, and Immich tag chips. Pick people recognised by Immich (the ones in most photos above the results, everyone under "All people", found by name): photos with all of them together, alone or with the text.
- **Optional Photo AI (Ollama).** Local Vision-LLM analysis on the Picfort server (no cloud): tags photos in Immich (`ai/*`), powers **Clean up** (Low quality, Screenshots & docs, and **Similar** — detects near-duplicate photo bursts via perceptual hashing and picks the best shot), suggests albums, and lets each family member opt in their own library under **Settings → Timeline → Photo AI for my photos** (the app creates their Immich key; **Renew key** there replaces a key made by an older app version that lacks a newer permission).
- **Family Wall.** A shared board for the family over a blurred backdrop of the photo currently on the frame: a **Frame photo** card with quick access to **Memories**, text posts as cards, photo posts in a grid, emoji reactions, and a row of family members to filter by person. A panel at the top shows today's date and the day's event (or the next one within 30 days). Write, pin and delete your own posts. Posts live on the Picfort server, so every phone and the frame see the same wall.
- **Events.** Trips, holidays and birthdays for the whole family, nearest first: ongoing trips under "Now", then by month, with "tomorrow" or "in 12 days"; past events in a second tab. Anyone can add or edit an event (dates, time, place, note, repeat every week, month or year, optionally until a date); only the person who added it can delete it. A repeating event shows its next occurrence. Birthdays from Family settings appear by themselves as "Ola's birthday · turns 9", also in the Wall's today panel. An event can say who it is for ("Swimming" → Ola, Staś): their avatars show in the list and the detail, and tapping a person above the list shows only their events. A birthday shows the photos taken on that day in every year since the birth, one section per year; tapping a year opens Photos on that day. Tap the place to open it in maps. The list updates every minute while open. Events live on the Picfort server.
- **School timetables (& optional e-journal).** Switch on "Goes to school" for each child under **Settings → Family** (the "+" in the School row opens it); then one child at a time: "Today Ola finishes school at 13:40", then the day's activities (swimming, music). The week day by day (chips or swipe, today first), lessons with period, room and teacher, activities marked with a star. Anyone in the family can edit (✎): a bell schedule filled in from the first lesson, length and break, "Save and add next" to enter a whole day at once, "Copy lessons to…" for other days. Away from home the last timetable stays readable. An optional `:feature:school-journal` module can also display grades and messages from a self-hosted school server.
- **Family settings.** Under **Settings → Family** (or by long-pressing an avatar on the wall), anyone in the family can set the display name shown for each Immich user, pick their avatar from the faces Immich recognised, or hide test accounts. Names and avatars are used everywhere in the app (Wall, Shopping) and cached on the phone for offline starts.
- **Settings.** Backup, Timeline & Photo AI, the Picfort server address, family members, and your account. Open them with ⚙ on any tab.
- **Send to frame.** Puts the photo you're viewing on an e-paper picture frame (see below).

## Repository layout

```
app/                     Thin Android shell: MainActivity, root navigation, Hilt assembly, backup
core/model/              Shared domain models and cross-feature contracts
core/ui/                 Design system: theme, avatars, shared UI components
core/database/           Room entities/DAOs for local cache and backup state
core/network/            OkHttp/Retrofit clients, secure stores, network policies
core/server/             The Picfort server for code shared with iOS: contract, errors, the iOS client
feature/wall/            Family Wall feed, reactions, frame photo card + today panel
feature/shopping/        Shared shopping lists + offline copy, receipts, spending, wishlist
feature/events/          Family events (upcoming/past, detail, form, reminders)
feature/school/          School timetables per child
shared/{school,events,shopping,family,wall}/  Screens and logic of the feature modules of the same name, for Android and iOS
iosApp/                  iPhone app, so far with setup, the Wall, Shopping, Events, School and Family (ADR 0028)
feature/school-journal/  Optional school e-journal grades & messages (ADR 0017)
feature/family/          Family member profiles, avatars, birth dates
feature/frame/           Picture-frame controls + server setup/pairing
feature/timeline/        Timeline, albums, suggested albums, memories, search, details, AI clean up, sync
benchmark/               Macrobenchmark suite (timeline scrolling)
picfort-server/          Python service: family data, Photo AI (Ollama) and the picture frame
  app.py                 Flask HTTP API (/run, /status, /slideshow, /wall, /lists, /photo-insights, …)
  store.py               Shared SQLite base with automatic migrations and .v<old>.bak backups (ADR 0016)
  photo_ai.py            Optional Ollama Vision-LLM insights, dHash similar-photo bursts, album suggestions
  video_ai.py            Optional video transcripts and descriptions in Ollama (ADR 0022)
  slideshow.py           Slideshow modes, schedule, quiet hours
  immich.py              Immich API client used by the slideshow and Photo AI
  tests/                 unittest suite (no hardware or Immich needed)
  frame.py               Fetches from Immich, renders for the panel, drives the display
  browser_frame.py       The frame in a web browser (/frame, frame_page.html), behind the key
  dashboard.py           Server dashboard (/dashboard, dashboard_page.html), behind the key
  wall.py, shopping.py, events.py, family.py, school.py, wishlist_preview.py, auth.py
  Dockerfile             Server image (ghcr.io/ljarka/picfort-server)
docker/                  docker-compose.yml and example.env for installing the server
docs/                    ADRs, roadmap, and implementation task briefs
```

## Architecture

```
Compose UI ──► ViewModel (Hilt) ──► TimelineRepository ──┬─► Room (month_buckets, assets)
                                                         ├─► Immich API (Retrofit)
                                                         └─► MediaStore (LocalImagesProvider)
```

- **Navigation:** `Init` → `Timeline` → `ImageDetails(assetId, assetType, imageIndex)`, using type-safe Navigation Compose routes.
- **Buckets:** monthly counts from `/api/timeline/buckets` are added to the local MediaStore counts. Each bucket stores a running global `index`, so the pager can turn a flat position into a month and an offset.
- **Assets:** loaded per month when needed (`/api/timeline/bucket` plus MediaStore), sorted by date taken and saved to Room. The ViewModel keeps at most 5 loads running and cancels the oldest.
- **Auth:** you log in with email and password and get an access token. The token is stored in encrypted preferences and added as `Authorization: Bearer …` to every request.

**AI-agent development report:** [docs/playbooks/ai-agent-mobile-development.md](docs/playbooks/ai-agent-mobile-development.md)

## Requirements

- Android Studio (recent stable), JDK 21+ (the Paparazzi plugin requires it)
- Android 8.0+ (minSdk 26, targetSdk 35)
- An Immich server you can reach from the phone

## Building and running

```bash
./gradlew assembleDebug          # build a debug APK
./gradlew installDebug           # install on a connected device or emulator
```

Or open the project in Android Studio and run the `app` configuration.

The first time you start the app:

1. On one screen, enter your Immich address (for example `photos.example.com`), your Immich email and
   password, and, optionally, your Picfort server's address. Without `http://` or `https://`, addresses
   on your local network (`192.168.0.10:2283`, `nas`, `*.local`) use http://, all others https://; each
   field shows the address it will use. A local Immich address offers "Same computer: …:5000".
2. Tap **Connect**. If the Picfort server doesn't answer, fix it and try again, or skip it for now.
3. Allow photo access so photos on the phone appear in the timeline.

## Tests

```bash
./gradlew testDebugUnitTest           # unit tests (also renders the screenshots)
./gradlew verifyPaparazziDebug        # fails if a screen no longer matches its screenshot
```

### Screenshot tests

Paparazzi tests (`*ScreenshotTest`) render screens on the JVM with [Paparazzi](https://github.com/cashapp/paparazzi), with no device or emulator. They live in `app` and feature modules (`feature/*/src/test`). Photos come from a small generator that draws deterministic landscapes, so the images are stable. The reference images are checked in under `**/src/test/snapshots/images/` and are also used in this README.

After an intended UI change, re-record the screenshots and commit the updated images:

```bash
./gradlew recordPaparazziDebug
```

## CI

Every pull request and push to `main` runs [CI](.github/workflows/ci.yml):
- **Android:** architecture boundaries, code style (ktlint), unit tests, Paparazzi screenshot comparison, lint and a debug APK.
- **Picfort server:** Python unit and API contract tests on Python 3.11 and 3.13, plus a Docker image build and smoke test.

Signed release APKs and multi-arch server images (`ghcr.io/ljarka/picfort-server`) are published automatically from version tags by [release.yml](.github/workflows/release.yml).

## Picfort server

A small Flask service that stores family data (Wall, shopping lists, events, school timetables), optionally runs local Photo AI via Ollama, and drives a picture frame (browser frame or a Raspberry Pi with a Waveshare 13.3" e-Paper HAT+ (E)). The frame downloads photos from Immich with its own API key, while family endpoints verify each caller's Immich login token.

**Don't expose the Picfort server to the internet without an API key.** By default the frame endpoints have no authentication: use it on your home network or over a VPN such as Tailscale. To reach it from outside through a tunnel, set `PICFORT_API_KEY` first (see [Reaching the server from outside](#reaching-the-server-from-outside)).

### Install with Docker (recommended)

Step by step, with checks and fixes for common mistakes: [INSTALL.md](INSTALL.md). In short:

Like Immich: two files ([`docker-compose.yml`](docker/docker-compose.yml) and the example [`.env`](docker/example.env), with every setting explained) and `docker compose up -d`. Run it on any always-on machine on your home network, for example the one that runs Immich.

```bash
mkdir picfort && cd picfort
wget -O docker-compose.yml https://github.com/ljarka/Picfort/releases/latest/download/docker-compose.yml
wget -O .env https://github.com/ljarka/Picfort/releases/latest/download/example.env
vim .env                          # fill in IMMICH_URL and IMMICH_API_KEY
docker compose up -d
```

Then in the app: **Settings → Picfort server**, enter `<this machine's IP>:5000` and tap **Test**.

- Schema changes come with a migration, and the old file is first copied to `<name>.v<old>.bak` (ADR 0016; all SQLite stores: `wall.db`, `shopping.db`, `family.db`, `events.db`, `school.db`, `photo_ai.db`, `locations.db`).
- The Family Wall and its photos, the shopping lists and receipts, the family profiles, the events, the school timetables and the slideshow settings are stored in `./data` (`DATA_LOCATION` in `.env`). Back up that folder.
- Update: `docker compose pull && docker compose up -d`. Pin a version with `PICFORT_VERSION=v0.3.0` in `.env`.
- Logs: `docker compose logs -f`.
- The image is built for `amd64` and `arm64` (64-bit Raspberry Pi OS). Any variable from the table below can go in `.env`.
- On macOS, port 5000 is taken by AirPlay Receiver: set another `PICFORT_PORT` (e.g. `5050`) in `.env`.
- If Immich runs in Docker on the same machine, `IMMICH_URL=http://host.docker.internal:2283` works on Docker Desktop.
- The server runs as an unprivileged user (uid 1000), not root, on the production WSGI server waitress. On start the container hands files left in `./data` by older images (owned by root) over to that user; nothing to do by hand.
- In Docker the server runs in **preview mode** (no e-paper panel), which is all the Family Wall and the app need. To drive a Waveshare panel, install it directly on the Raspberry Pi (below).

### Immich API key

Create it in Immich under **Account settings → API keys**, logged in as the user whose photos the frame should show: the key only sees that user's photos and albums (their own and those shared with them). Give it only these permissions:

| Permission | Used for |
|---|---|
| `asset.read` | Picking photos for the slideshow (random, album, "On this day") |
| `asset.view` | Preview image, the fallback when the original can't be decoded (e.g. HEIC) |
| `asset.download` | Downloading the original photo for the frame |
| `album.read` | Listing albums for the slideshow settings |
| `user.read` | *(Optional)* Identifying the key's owner for Photo AI isolation and dashboard coverage |
| `asset.statistics` | *(Optional)* Showing total library size and Photo AI coverage on `/dashboard` |
| `tag.read`, `tag.create`, `tag.asset` | *(Optional)* Writing `ai/*` tags back to Immich when Photo AI (`OLLAMA_URL`) is enabled |
| `asset.update` | *(Optional)* Filling empty video descriptions in Immich when Video AI (`VIDEO_AI_TRANSCRIBE_MODEL`) is enabled |
| `person.read` | *(Optional)* Face matching in videos (`IMMICH_ML_URL`): the owner's Immich people are the references |
| `face.read` | *(Optional)* Face matching in videos: exactly which face on a photo is whose; without it Picfort uses the face that recurs across a person's photos |
| `partner.read` | *(Optional)* "Best only" on the frame also picks from partners' libraries shared with the key's owner |

A missing optional permission is logged once and listed under problems on `/dashboard` until Immich allows the call (T-140).
Without the optional `tag.*` permissions the key is read-only. The Family Wall doesn't use it: it checks each user's own Immich login.

### Reaching the server from outside

With [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/) the server gets an `https://` address without opening a port on your router.

1. Generate a key and put it in `.env`, then restart (`docker compose up -d`):
   ```bash
   echo "PICFORT_API_KEY=$(openssl rand -hex 32)" >> .env
   ```
2. In Cloudflare Zero Trust → **Networks → Tunnels**, create a tunnel, run the `cloudflared` command it shows on the server machine, and add a public hostname (for example `picfort.example.com`) pointing to `http://localhost:5000` (your `PICFORT_PORT`).
3. In the app: **Settings → Picfort server**, enter `https://picfort.example.com` and the key, tap **Test**, then **Save**.

Every request needs the key; the Family Wall also still needs your Immich login. With a key set the server marks all responses `Cache-Control: private`, so Cloudflare doesn't keep wall photos at its edge.

### Frame in a browser

A tablet or computer can show the frame too: open `https://picfort.example.com/frame` (or `http://<server>:5000/frame` at home). It shows the frame's current photo in full colour and follows it as it changes. It works only on a server with `PICFORT_API_KEY` (ADR 0014): the page asks for the key once and the browser remembers it ("Forget key" at the bottom, shown on a tap). Tap the photo for full screen.

- Over `https://` the page keeps the screen on (Screen Wake Lock). Over plain `http://`, keep it on with the device's power settings.
- Windows tablet (e.g. Surface) as a dedicated frame: Settings → System → Power → screen and sleep **Never**, then start Edge full screen, for example from a shortcut in the Startup folder:
  ```
  msedge --start-fullscreen https://picfort.example.com/frame
  ```
  This is your normal Edge profile, so the key entered once stays. Edge's kiosk mode (`--kiosk … --edge-kiosk-type=fullscreen`) also works, but it may not keep the key between starts.
- 10 wrong keys from one address within 15 minutes block that address for a while.
- The app shows the link under **Settings → Picture frame → Frame in a browser**.

### Server dashboard

`http://<server>:5000/dashboard` (or `https://picfort.example.com/dashboard`) shows how the server is doing: version and uptime, the Immich connection, the frame, how far the photo AI is (ADR 0019), the size and schema of each database, migration backups, and the last warnings and errors. It is read-only and shows counts only, never names, texts or amounts. It uses the same key as `/frame`: entered on one page, the other opens too. Immich's library size needs `asset.statistics` on `IMMICH_API_KEY` (optional; without it the dashboard leaves the coverage out).

### Video AI: transcripts and descriptions in Ollama

Optional (ADR 0022). The server transcribes family videos with a speech model in **your own
Ollama**, never a cloud service: a transcription or Ollama URL that points to a public address is
refused and the dashboard says why. Gemma 4's small models take audio (`gemma4:31b` doesn't):

```bash
ollama pull gemma4:e4b        # or gemma4:e4b-mlx on Apple Silicon
```

Then add to `.env` and `docker compose up -d`:

```
VIDEO_AI_TRANSCRIBE_MODEL=gemma4:e4b
VIDEO_AI_LANGUAGE=pl
```

The audio is cut at pauses into pieces of a few seconds, so each transcribed piece is a caption
with its own time. With `OLLAMA_MODEL` set too, each video also gets a title and a short
description from three keyframes and the transcript. Results are served on `/video-insights/*`; an
empty Immich description is filled in (needs `asset.update`), one written by the family never is.

### Install without Docker

Use Python 3.11+ (same versions as CI: 3.11 and 3.13).

```bash
cd picfort-server
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt     # exact versions; again after every update
cp .env.example .env              # then fill in IMMICH_URL and IMMICH_API_KEY
set -a; . ./.env; set +a
python3 app.py                    # listens on 0.0.0.0:5000
```

Create the API key in Immich under **Account settings → API keys** (see [Immich API key](#immich-api-key) for its permissions).

Without `FRAME_DRIVER` the server runs in **preview mode**: every frame is dithered and saved to `last_frame.png`, which you can view at `/current`. That way you can try it on any computer.

### Raspberry Pi + Waveshare 13.3" e-Paper HAT+ (E)

The frame uses Waveshare's 13.3" E Ink Spectra 6 panel (1200×1600, 6 colours, about 19 s full refresh).

1. Enable SPI: `sudo raspi-config` → *Interface Options* → *SPI* → enable. Add these lines to `/boot/firmware/config.txt` (`/boot/config.txt` on older OS versions), then reboot:
   ```
   gpio=7=op,dl
   gpio=8=op,dl
   ```
2. Install the system packages: `sudo apt install python3-pil python3-numpy python3-spidev`.
3. Download Waveshare's driver. It isn't bundled here because it ships prebuilt `DEV_Config_*.so` files:
   ```bash
   wget "https://files.waveshare.com/wiki/13.3inch%20e-Paper%20HAT%2B/13.3inch_e-Paper_E.zip"
   unzip 13.3inch_e-Paper_E.zip -d ~/13.3inch_e-Paper_E
   ```
   You can check the wiring with Waveshare's demo: `cd ~/13.3inch_e-Paper_E/RaspberryPi/python/examples && python3 epd_13in3E_test.py`.
4. In `.env`, set:
   ```
   FRAME_DRIVER=epd13in3E
   FRAME_DRIVER_PATH=/home/pi/13.3inch_e-Paper_E/RaspberryPi/python/lib
   ```
   If you use a venv, create it with `--system-site-packages` so it can use `spidev`.

**Colour.** Photos are Floyd-Steinberg dithered against an approximation of how the six inks actually look, after a small saturation and contrast boost. The result is then mapped to the driver's pure colours, so the driver doesn't dither a second time. If colours look off, adjust `FRAME_SATURATION`, `FRAME_CONTRAST` or `FRAME_PALETTE`, and compare the panel with `/current`.

| Variable | Default | Meaning |
|---|---|---|
| `IMMICH_URL` | (required) | Immich base URL, e.g. `https://photos.example.com` |
| `IMMICH_API_KEY` | (required) | Immich API key |
| `FRAME_WIDTH` / `FRAME_HEIGHT` | `1200` / `1600` | Panel resolution in the driver's buffer orientation |
| `FRAME_ORIENTATION` | `auto` | `auto` rotates each photo to fill the panel. Use `portrait` or `landscape` for a frame mounted one way. |
| `FRAME_FIT` | `cover` | `cover` fills the panel and crops the edges evenly. `contain` shows the whole photo with padding. |
| `FRAME_BACKGROUND` | `white` | Padding colour |
| `FRAME_DRIVER` | (empty) | Driver module, `epd13in3E` for the 13.3" (E). Leave empty for preview mode. |
| `FRAME_DRIVER_PATH` | (empty) | Directory containing the driver (Waveshare's `RaspberryPi/python/lib`) |
| `FRAME_DITHER` | `spectra6` | `spectra6` dithers to the six inks; `none` sends full colour to the driver |
| `FRAME_PALETTE` | built-in | Six hex colours (black, white, yellow, red, blue, green) as they look on your panel |
| `FRAME_SATURATION` / `FRAME_CONTRAST` | `1.3` / `1.1` | Adjustments applied before dithering |
| `FRAME_MIN_INTERVAL` | `30` | Minimum number of seconds between refreshes (protects the e-paper panel) |
| `FRAME_STATE_PATH` | `slideshow.json` | Where slideshow settings are saved |
| `WALL_DB_PATH` | `wall.db` | Family Wall database (SQLite) |
| `WALL_PHOTOS_PATH` | `wall_photos` | Directory for photos attached to wall posts |
| `SHOPPING_DB_PATH` | `shopping.db` | Shopping lists, receipts, wishlist (SQLite) |
| `RECEIPTS_PATH` | `receipts` | Directory for receipt photos |
| `CURRENCY` | `PLN` | Currency code for receipt totals and spending |
| `FAMILY_DB_PATH` | `family.db` | Family member profiles (SQLite) |
| `PROFILE_PHOTOS_PATH` | `profile_photos` | Directory for family profile photos |
| `EVENTS_DB_PATH` | `events.db` | Family events (SQLite) |
| `SCHOOL_DB_PATH` | `school.db` | School timetables (SQLite) |
| `LOCATIONS_DB_PATH` | `locations.db` | Family map: each member's last position (SQLite) |
| `CHILD_PHOTOS_PATH` | `child_photos` | Directory for children's photos (school timetables) |
| `PHOTO_AI_DB_PATH` | `photo_ai.db` | Photo AI insights, album suggestions, similar-photo groups (SQLite) |
| `OLLAMA_URL` | (empty) | Optional local Ollama base URL (e.g. `http://host.docker.internal:11434`) to enable Photo AI (ADR 0019) |
| `OLLAMA_MODEL` | `gemma4:31b-mlx` | Ollama multimodal model used for photo analysis, album naming and best-shot selection |
| `OLLAMA_BATCH_SIZE` / `OLLAMA_INTERVAL_MINUTES` | `10` / `30` | Photos analyzed per batch and minutes between batches |
| `OLLAMA_ACTIVE_HOURS` | `23-7` | Local hours window when Photo AI batches run (empty = always) |
| `OLLAMA_TAG_IMMICH` | `true` | Mirror `ai/*` tags back to Immich when the key has `tag.*` permissions |
| `VIDEO_AI_TRANSCRIBE_MODEL` | (empty) | Audio-capable Ollama model for video transcription, e.g. `gemma4:e4b` (`gemma4:e4b-mlx` on Apple Silicon); empty = Video AI off (ADR 0022) |
| `VIDEO_AI_TRANSCRIBE_URL` | `OLLAMA_URL` | Local OpenAI-compatible `/v1/audio/transcriptions` server; public addresses are refused |
| `VIDEO_AI_LANGUAGE` | (empty) | Spoken language code, e.g. `pl` (also the language of the descriptions) |
| `VIDEO_AI_TRANSCRIBE_TIMEOUT_SECONDS` | `120` | Longest wait for one piece (a few seconds of audio); a timeout counts as a failed attempt |
| `VIDEO_AI_DB_PATH` | `video_ai.db` | Video transcripts and captions (SQLite); descriptions live in Immich (T-124) |
| `VIDEO_AI_BATCH_SIZE` / `VIDEO_AI_INTERVAL_MINUTES` | `5` / `30` | Videos analyzed per batch and minutes between batches |
| `VIDEO_AI_START_DELAY_MINUTES` | `15` | Minutes after server start before the first video batch; Photo AI starts at boot. Both workers also share one Ollama lock, so they never analyze at once (T-130) |
| `IMMICH_ML_URL` | (empty) | Immich machine-learning URL (e.g. `http://immich_machine_learning:3003`) for face matching: the LLM gates face presence, then keyframe faces are matched to the owner's Immich people and tagged `ai/face` + `ai/person/<name>` (T-131); public addresses refused; needs `OLLAMA_MODEL` |
| `IMMICH_ML_FACE_MODEL` | `buffalo_l` | Face model name passed to Immich ML (Immich's default) |
| `VIDEO_AI_FACE_MAX_DISTANCE` | `0.5` | Cosine distance threshold for a face match (Immich's clustering distance) |
| `VIDEO_AI_ACTIVE_HOURS` | `OLLAMA_ACTIVE_HOURS` | Local hours window when video batches run |
| `VIDEO_AI_MAX_DURATION_SECONDS` | `600` | Longer videos are marked `too_long` and skipped |
| `VIDEO_AI_WRITE_IMMICH_DESCRIPTION` | `true` | Write the AI description (or transcript) into an **empty** Immich description; needs `asset.update` |
| `FRAME_PREVIEW_PATH` | `last_frame.png` | Where the last rendered frame is saved (shown at `/current`) |
| `PORT` | `5000` | HTTP port |
| `PICFORT_API_KEY` | (empty) | When set, every request needs `X-Picfort-Key: <key>` (enter it in the app next to the address). Required before exposing the server outside your network (ADR 0007) and for the browser frame (ADR 0014). |

HEIC originals need `pip install -r requirements-heif.txt` (included in the Docker image). Otherwise the server falls back to Immich's preview image.

### Slideshow

The frame can change photos on its own:

| Mode | Shows |
|---|---|
| `off` | Only what you send from the app |
| `album` | Random photos from one album, avoiding recent repeats |
| `memories` | "On this day": photos taken on today's date in earlier years (random photos when there are none) |
| `random` | Random photos from the whole library |

It changes every 15 min to 24 h and can pause during quiet hours (for example 22:00–07:00). A photo sent from the app stays up for a full interval. Set this up in the app under **Settings → Picture frame**, or through the API. The API key needs permission to read assets and albums and to search.

### API

Full HTTP API documentation for the server lives in [picfort-server/API.md](picfort-server/API.md).

Run the server tests with `cd picfort-server && python3 -m unittest discover -s tests -t tests`, or render a single frame from the CLI with `python3 frame.py <assetId>`.

### Using it from the app

The **Picfort server** (`picfort-server/`) is one address for the frame, the Family Wall and the other family tabs. The setup screen asks for it with the Immich login (you can skip). Later, set it under **Settings → Picfort server** (⚙ on any tab), with **⚙** in the photo viewer, or with **Set up server** on the Wall, Shopping, Events or School tab. Enter the address (for example `192.168.0.105:5000`), and the API key if the server has `PICFORT_API_KEY` set, then tap **Test**: it says whether the frame and the Family Wall both work, or what's wrong (for example a server that uses another Immich). Then tap **Save**. After that, the **Send** button puts the photo you're viewing on the frame. Phone-only photos are uploaded to Immich first.

## Security notes

- Plain `http://` is only allowed to local network and VPN addresses (private IPs, `.local`/`.lan`, Tailscale). Use `https://` for servers on the internet.
- HTTP logging is only on in debug builds, with credentials redacted.
- The access token is stored in encrypted preferences. If the server rejects it, the app returns to the login screen.

## Known limitations

- Backup covers every photo and video on the phone; you can't pick albums yet.
- Saving to the phone needs Android 10+, and deleting phone photos needs Android 11+.
- Months that were never opened while online show placeholders offline.

See [specs/roadmap.md](specs/roadmap.md) and [docs/STATUS.md](docs/STATUS.md) for the current roadmap.
