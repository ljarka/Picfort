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
- **Optional Photo AI (Ollama, ADR 0019).** Local Vision-LLM analysis on the Picfort server (no cloud): tags photos in Immich (`ai/*`), powers **Clean up** (Low quality, Screenshots & docs, and **Similar** — detects near-duplicate photo bursts via perceptual hashing and picks the best shot), suggests albums, and lets each family member opt in their own library under **Settings → Timeline → Photo AI for my photos**.
- **Family Wall.** A shared board for the family over a blurred backdrop of the photo currently on the frame: a **Frame photo** card with quick access to **Memories**, text posts as cards, photo posts in a grid, emoji reactions, and a row of family members to filter by person. A panel at the top shows today's date and the day's event (or the next one within 30 days). Write, pin and delete your own posts. Posts live on the Picfort server, so every phone and the frame see the same wall (ADR 0002, 0006).
- **Events.** Trips, holidays and birthdays for the whole family, nearest first: ongoing trips under "Now", then by month, with "tomorrow" or "in 12 days"; past events in a second tab. Anyone can add or edit an event (dates, time, place, note, repeat every week, month or year, optionally until a date); only the person who added it can delete it. A repeating event shows its next occurrence. Birthdays from Family settings appear by themselves as "Ola's birthday · turns 9", also in the Wall's today panel. An event can say who it is for ("Swimming" → Ola, Staś): their avatars show in the list and the detail, and tapping a person above the list shows only their events. A birthday shows the photos taken on that day in every year since the birth, one section per year; tapping a year opens Photos on that day. Tap the place to open it in maps. The list updates every minute while open. Events live on the Picfort server.
- **School timetables (& optional e-journal).** Switch on "Goes to school" for each child under **Settings → Family** (the "+" in the School row opens it); then one child at a time: "Today Ola finishes school at 13:40", then the day's activities (swimming, music). The week day by day (chips or swipe, today first), lessons with period, room and teacher, activities marked with a star. Anyone in the family can edit (✎): a bell schedule filled in from the first lesson, length and break, "Save and add next" to enter a whole day at once, "Copy lessons to…" for other days. Away from home the last timetable stays readable. An optional `:feature:school-journal` module (ADR 0017) can also display grades and messages from a self-hosted school server.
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
feature/wall/            Family Wall feed, reactions, frame photo card + today panel
feature/shopping/        Shared shopping lists + offline copy, receipts, spending, wishlist
feature/events/          Family events (upcoming/past, detail, form, reminders)
feature/school/          School timetables per child
feature/school-journal/  Optional school e-journal grades & messages (ADR 0017)
feature/family/          Family member profiles, avatars, birth dates
feature/frame/           Picture-frame controls + server setup/pairing
feature/timeline/        Timeline, albums, suggested albums, memories, search, details, AI clean up, sync
benchmark/               Macrobenchmark suite (timeline scrolling)
picfort-server/          Python service: family data, Photo AI (Ollama) and the picture frame
  app.py                 Flask HTTP API (/run, /status, /slideshow, /wall, /lists, /photo-insights, …)
  store.py               Shared SQLite base with automatic migrations and .v<old>.bak backups (ADR 0016)
  photo_ai.py            Optional Ollama Vision-LLM insights, dHash similar-photo bursts, album suggestions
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

## CI and releases

Every pull request and push to `main` runs [CI](.github/workflows/ci.yml):
- **Android:** architecture boundaries, change-scope guardrail, diff secret scan, code style (ktlint), unit tests, screenshot comparison, lint and a debug APK (downloadable from the run). When screenshots differ, the diffs are uploaded as an artifact.
- **Frame server:** the Python tests (including API contract checks) on 3.11 (Raspberry Pi OS Bookworm) and 3.13, and a build and smoke test of the Docker image.
- **Agent KPI snapshot:** each run uploads `agent-kpi-snapshot` (`build/agent-kpi/agent-kpi.json`) with first-pass-green and stability inputs.

Dependabot opens weekly update PRs for Gradle and pip, and monthly ones for GitHub Actions.

### Releasing

Push a version tag and the [release workflow](.github/workflows/release.yml) tests the app, builds a signed APK and publishes it as a GitHub release, together with `docker-compose.yml` and `example.env`. It also pushes the server image to `ghcr.io/ljarka/picfort-server` (tagged with the version and `latest`):

```bash
git tag v1.0.0 && git push origin v1.0.0
```

One-time setup: create a signing key and store it as repository secrets. **Keep the keystore and passwords safe**: updates must be signed with the same key.

```bash
keytool -genkeypair -keystore picfort-release.jks -alias picfort -keyalg RSA -keysize 4096 -validity 10000
gh secret set PICFORT_KEYSTORE_BASE64 < <(base64 -i picfort-release.jks)
gh secret set PICFORT_KEYSTORE_PASSWORD
gh secret set PICFORT_KEY_ALIAS --body picfort
gh secret set PICFORT_KEY_PASSWORD
```

Builds made before release signing used the debug key, so moving to a release APK means uninstalling the old app first (you'll log in again).

## Picfort server

A small Flask service that puts Immich photos on a picture frame. It is meant to run on the device that drives the display, a Raspberry Pi with a Waveshare 13.3" e-Paper HAT+ (E). The frame downloads photos from Immich with its own API key, so controlling the frame never needs your login token. Only the Family Wall does: the app sends its Immich token on `/wall` calls, and the server asks Immich who you are (ADR 0006).

**Don't expose the Picfort server to the internet without an API key.** By default the frame endpoints have no authentication (ADR 0004): use it on your home network or over a VPN such as Tailscale. To reach it from outside through a tunnel, set `PICFORT_API_KEY` first (see [Reaching the server from outside](#reaching-the-server-from-outside), ADR 0007).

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

- Schema changes come with a migration, and the old file is first copied to `<name>.v<old>.bak` (ADR 0016; all SQLite stores: `wall.db`, `shopping.db`, `family.db`, `events.db`, `school.db`, `photo_ai.db`).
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
| `CHILD_PHOTOS_PATH` | `child_photos` | Directory for children's photos (school timetables) |
| `PHOTO_AI_DB_PATH` | `photo_ai.db` | Photo AI insights, album suggestions, similar-photo groups (SQLite) |
| `OLLAMA_URL` | (empty) | Optional local Ollama base URL (e.g. `http://host.docker.internal:11434`) to enable Photo AI (ADR 0019) |
| `OLLAMA_MODEL` | `gemma4:31b-mlx` | Ollama multimodal model used for photo analysis, album naming and best-shot selection |
| `OLLAMA_BATCH_SIZE` / `OLLAMA_INTERVAL_MINUTES` | `10` / `30` | Photos analyzed per batch and minutes between batches |
| `OLLAMA_ACTIVE_HOURS` | `23-7` | Local hours window when Photo AI batches run (empty = always) |
| `OLLAMA_TAG_IMMICH` | `true` | Mirror `ai/*` tags back to Immich when the key has `tag.*` permissions |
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

| Endpoint | Response |
|---|---|
| `GET /status` | `{"status":"ok","busy":false,"currentAsset":…,"lastError":…,"slideshow":{…}}` |
| `GET /run?assetId=<id>` | `202` once the photo is fetched and rendered; the panel then refreshes in the background. Errors: `400` bad id, `404` asset not found, `409` still refreshing, `429` too soon (with `retry_after` and a `Retry-After` header), `502` Immich problem. |
| `GET /current` | PNG of the last rendered frame |
| `GET /slideshow` | `{"mode","album_id","interval_minutes","quiet_start","quiet_end","next_change_at",…}` |
| `PUT /slideshow` | Update any of those fields (JSON). `400` with a message if invalid. |
| `POST /next` | Show the next slideshow photo now (`409` if the slideshow is off) |
| `GET /albums` | `[{"id","name"}]`, for choosing a slideshow album |
| `GET /wall?limit=20` | Family Wall posts, pinned first, then newest first (`limit` 1–100) |
| `POST /wall` | New post by the caller, `multipart/form-data`: `text` and/or `photo` (JPEG, PNG or HEIC, max 10 MB). `201` with the post; `400` neither text nor photo, `413` photo too large, `415` not a supported image. |
| `DELETE /wall/<id>` | `204`; also deletes the photo. Own posts only (`403`), `404` if no such post. |
| `PUT /wall/<id>/pin` | Toggles `pinned` and returns the post. Own posts only (`403`). |
| `POST /wall/<id>/reactions`, `DELETE /wall/<id>/reactions/<emoji>` | Add or remove the caller's emoji reaction on a post. |
| `GET /wall/photo/<file>` | The photo attached to a post (`photo_url` in the post) |
| `GET /frame/photo` | Current frame photo metadata and preview for the Family Wall card |
| `GET /photo-insights/status`, `GET /photo-insights/labels` | Photo AI status/counts and compact asset labels (`[id, category, sensitive]`) for the caller |
| `GET /photo-insights/cleanup`, `POST /photo-insights/<id>/dismiss`, `DELETE /photo-insights/<id>` | Low-quality / screenshot cleanup candidates (owner-only) |
| `GET /photo-insights/similar`, `POST /photo-insights/similar/<key>/dismiss`, `POST /photo-insights/similar/<key>/resolve` | Near-duplicate photo bursts with AI-selected best shot (owner-only) |
| `GET /photo-insights/album-suggestions`, `POST /photo-insights/album-suggestions/<key>/created\|dismiss` | Suggested albums from unassigned location/date clusters (owner-only) |
| `GET /photo-insights/my-library`, `PUT /photo-insights/my-library`, `DELETE /photo-insights/my-library` | Per-member Immich API key opt-in so Photo AI analyzes and tags their own library |
| `GET /wishlist`, `POST /wishlist`, `PATCH /wishlist/<id>`, `DELETE /wishlist/<id>`, `POST /wishlist/preview` | Shared family wishlist items, reservations and link metadata preview |

A post looks like `{"id","author_id","author","text","photo_url","photo_width","photo_height","pinned","created"}`. `photo_width`/`photo_height` are the upright size, so the app can lay out photos before they load. The wall is stored in SQLite next to the server (ADR 0002). Every `/wall` call needs `Authorization: Bearer <Immich access token>` (an API key doesn't work). The server checks it with `GET /api/users/me` on its own `IMMICH_URL` and remembers the answer for 5 minutes. No token or a rejected one gives `401`; if Immich can't be reached, `502`. The author of a post is the user of the token.

#### Shopping lists

Shared lists with checkable items; everyone in the family can edit every list (T-018). Auth as `/wall`.

| Endpoint | Result |
|---|---|
| `GET /lists` | Active lists with all their items, newest first. `?archived=1` returns the archived ones. |
| `POST /lists` | `{"title", "items"?: [text]}` → `201` with the list. |
| `GET /lists/<id>` | The list. Sends `ETag: "<id>-<revision>"`; with a matching `If-None-Match` it answers `304`, so polling an open list is cheap. |
| `PATCH /lists/<id>` | `{"title"?, "archived"?}`. Anyone. |
| `DELETE /lists/<id>` | `204`. The creator only (`403`). Its items go with it. |
| `POST /lists/<id>/uncheck-all`, `POST /lists/<id>/delete-checked` | The updated list. |
| `POST /lists/<id>/items` | `{"text", "position"?}` → `201` with the item; without `position` it goes last. |
| `PATCH /lists/<id>/items/<item>` | `{"text"?, "checked"?, "position"?}`. Checking records who and when (`checked_by`, `checked_at`). |
| `DELETE /lists/<id>/items/<item>` | `204`. |

A list looks like `{"id","title","archived","revision","created_by","created","updated","item_count","checked_count","items"}`; `items` are unchecked by `position`, then checked with the latest first. Every change bumps `revision`. Lists are stored in `shopping.db` (ADR 0008). `400` for invalid input, `404` for an unknown list or an item of another list.

#### Family profiles

Shared display name, profile photo and hidden flag for each Immich user; anyone in the family can update any member's profile (T-031, ADR 0008). Auth as `/wall`.

| Endpoint | Result |
|---|---|
| `GET /family` | `{"profiles": [profile, …]}`: Immich users that have a custom profile, plus every manual member. |
| `POST /family/members` | `{"display_name", "birth_date"?}`: a member who isn't an Immich user (a grandmother, a baby). `201` with the profile and a new `user_id`, `"manual": true`. |
| `PATCH /family/<user_id>` | `{"display_name"?, "hidden"?, "birth_date"?}` (`null` clears a field; when every field is `null` the row of an Immich user is deleted; a manual member keeps its name). `birth_date` is `YYYY-MM-DD` (1900 up to today) or `--MM-DD` when the year is unknown. Returns the profile. |
| `DELETE /family/<user_id>` | `204`; only for manual members (their photo goes too). `409` for an Immich user: clear its fields instead. `404` unknown. |
| `PUT /family/<user_id>/photo` | `multipart/form-data` `photo` (JPEG or PNG, max 2 MB). Replaces and deletes any previous photo. Returns the profile. |
| `DELETE /family/<user_id>/photo` | `204`; reverts to the Immich profile picture. |
| `GET /family/photo/<file>` | The profile photo (`photo_url` in the profile), `Cache-Control: private`. |

A profile looks like `{"user_id","display_name","photo_url","hidden","manual","birth_date","updated_by","updated"}` (unset fields are `null`). Profiles are stored in `family.db` and photos in `profile_photos/` (ADR 0008).

#### Events

Family events (trips, holidays, birthdays) with plain calendar dates, recurrence, birthdays and an optional Immich album; anyone in the family can add and edit, only the creator deletes (T-022, T-035, T-036, ADR 0008, ADR 0010). Auth as `/wall`.

| Endpoint | Result |
|---|---|
| `GET /events?after=2026-11-11` | Upcoming and ongoing events, ordered by occurrence date, then `start_time` (untimed first), then `id`. Includes repeating events and birthdays. |
| `GET /events?before=2026-11-11&limit=50&offset=0` | Past events, latest end first (`limit` 1–100, default 50). |
| `POST /events` | `{"title", "start_date", "end_date"?, "start_time"?, "location"?, "note"?, "album_id"?, "repeat"?, "repeat_until"?}` → `201` with the event. |
| `GET /events/<id>[?on=2026-11-11]` | One event. For repeating events, `on` returns the ongoing or next occurrence. |
| `PATCH /events/<id>` | Any of those fields (`null` clears an optional one). Anyone. On a birthday event (`kind: "birthday"`), `title`, `start_date`, `end_date`, `repeat`, `repeat_until` return `409` (edit in Family settings). Returns the event. |
| `DELETE /events/<id>` | `204`. The creator only (`403`). `409` on birthday events. Does not touch the Immich album. |

An event looks like `{"id","title","start_date","end_date","start_time","location","note","album_id","repeat","repeat_until","kind","member_id","occurrence_start","occurrence_end","turns","created_by","created","updated"}` (unset fields are `null`; an `end_date` equal to `start_date` is stored as `null`). Events are stored in `events.db` (ADR 0008, ADR 0010).

#### School timetables

A weekly timetable per child: a bell schedule (period times) and lessons and extracurricular activities per day of the week. Anyone in the family can add, change and delete (T-028, ADR 0008). Auth as `/wall`.

| Endpoint | Result |
|---|---|
| `GET /school` | `{"children": [child, …]}` by name, each with its `periods` and `entries`. |
| `POST /school/children` | `{"name", "color", "immich_user_id"?}` (an Immich avatar color: primary, pink, red, yellow, blue, green, purple, orange, gray, amber; `immich_user_id`: the family member the child is, an id from `/family` or an Immich user's) → `201` child. |
| `PATCH /school/children/<id>` | `{"name"?, "color"?, "immich_user_id"?}`. Returns the child. |
| `DELETE /school/children/<id>` | `204`; with its bell schedule, entries, links and photo. |
| `PUT /school/children/<id>/photo` | `multipart/form-data` `photo` (JPEG or PNG, max 2 MB); replaces the old one. `DELETE` removes it (`204`). |
| `GET /school/children/photo/<file>` | The photo (`photo_url`), `Cache-Control: private`. |
| `PUT /school/children/<id>/person` | `{"person_id"}`: the caller's link to a person in their own Immich library (returned as `my_person_id`, only to that caller). `DELETE` removes the caller's link (`204`). |
| `PUT /school/children/<id>/periods` | `[{"number", "start_time", "end_time"}, …]` (`number` 0–15, `HH:MM`). Replaces the bell schedule: lessons on a kept period get its new times; lessons on a removed one keep their times and lose the period. Returns the child. |
| `POST /school/children/<id>/entries` | `{"kind": "lesson"\|"activity", "weekday": 1–7, "title", "period"? or "start_time" + "end_time", "place"?, "teacher"?, "note"?}` → `201` entry. A lesson with a `period` takes its times from the bell schedule. At most 20 entries a day. |
| `PATCH /school/children/<id>/entries/<entry>` | Same fields (`null` clears an optional one); `DELETE` → `204`. |
| `POST /school/children/<id>/copy-day` | `{"from", "to", "kinds"?}`: replaces the `to` day's entries of those kinds (default lessons) with copies of the `from` day's. Returns the child. |
| `POST /school/children/<id>/copy-periods` | `{"from_child"}`: copies another child's bell schedule. Returns the child. |

A child looks like `{"id","name","color","immich_user_id","photo_url","my_person_id","created_by","updated","periods","entries"}`; an entry like `{"id","kind","weekday","start_time","end_time","title","period","place","teacher","note"}`. Times are local wall-clock times. Stored in `school.db` and `child_photos/` (ADR 0008).

Run the tests with `cd picfort-server && python3 -m unittest discover -s tests -t tests`.

You can also run it from the command line: `python3 frame.py <assetId>`.

### Using it from the app

The **Picfort server** (`picfort-server/`, formerly ImageFrameServer) is one address for the frame, the Family Wall and the other family tabs. The setup screen asks for it with the Immich login (you can skip). Later, set it under **Settings → Picfort server** (⚙ on any tab), with **⚙** in the photo viewer, or with **Set up server** on the Wall, Shopping, Events or School tab. Enter the address (for example `192.168.0.105:5000`), and the API key if the server has `PICFORT_API_KEY` set, then tap **Test**: it says whether the frame and the Family Wall both work, or what's wrong (for example a server that uses another Immich). Then tap **Save**. After that, the **Send** button puts the photo you're viewing on the frame. Only photos on the Immich server can be sent, not photos that exist only on the phone.

## Security notes

- Plain `http://` is only allowed to local network and VPN addresses (private IPs, `.local`/`.lan`, Tailscale). Use `https://` for servers on the internet.
- HTTP logging is only on in debug builds, with credentials redacted.
- The access token is stored in encrypted preferences. If the server rejects it, the app returns to the login screen.

## Known limitations

- Photos that exist only on the phone can't be sent to the frame yet.
- Backup covers every photo and video on the phone; you can't pick albums yet.
- When Android doesn't allow backup to run in the foreground (it was started in the background on Android 12+), a run stops after about 10 minutes and the next run continues.
- Saving to the phone needs Android 10+, and deleting phone photos needs Android 11+.
- Months that were never opened while online show placeholders offline.

See the roadmap in the issues or project board.
