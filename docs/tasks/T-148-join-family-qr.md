# T-148 — Join the family with a QR code; one "Servers" screen

**Status:** in-progress  
**Component:** server (`picfort-server/invites.py`, `app.py`) + app (`:app` setup & settings,
`:core:model` contract, `:feature:school-journal`, `:feature:frame`)  
**Origin:** Setting up a new family phone means typing the Immich address, the Picfort server's
address and API key, and the school server's address and key. The owner wants one QR code: a
configured phone shows it, the new phone scans it, and the new person types only their own Immich
email and password. Decisions in [ADR 0026](../decisions/0026-join-invites.md).

## Decisions (owner, 2026-12-13)

- **One-time invite from the server** (not keys in the QR): the QR carries the Picfort address and
  a short-lived, single-use code; the new phone gets the rest from the Picfort server.
- **Google code scanner** (Play services, no camera permission, no own scanner screen).
- The QR is a link `picfort://join?server=…&code=…`, so the system camera opens Picfort too.
  No "share link" button (the code is a secret for 15 minutes).
- Settings: "Picfort server" becomes **"Servers"**, a full screen (not a dialog) with Immich,
  Picfort and the school server, and "Invite to the family" (the QR). "Server" moves there from
  Account; **Log out** stays in Account. The school journal keeps its own server settings too.
- The school server is **optional when joining**: the new person can untick it.
- **Every** signed-in family member can show the QR.

## Design

### Server

- `invites.py`: in-memory invites (the server is one process; a restart drops open invites).
  `create(by, payload)` → `{code, expires_at}`: `secrets.token_urlsafe(24)`, 15 minutes, one open
  invite per Immich user (a new one replaces the old). `redeem(code)` → the payload, once.
- `POST /invites` (Immich token + API key like every family call) with
  `{immich_url, servers: {<id>: {url, key}}}` (opaque: the server never reads `servers`).
  `DELETE /invites` withdraws the caller's open invite (the QR screen closes).
- `POST /join {code}`: open path (no API key, no Immich token: the new phone has neither). Answers
  `{immich_url, api_key, servers}` (`api_key` = `PICFORT_API_KEY`, "" without). Wrong or used
  codes: 404, counted like wrong API keys (10 per address in 15 minutes → 429).
- `API.md` and the route list in `app.py`.

### App

- `:core:model`: `JoinableServer` (id, label, `current()`, `connect(url, key)`) — a server a feature
  connects to on its own; `:feature:school-journal` binds its own `@IntoSet` (removal needs no
  extra step), `:app` declares the `@Multibinds` set.
- `:app` setup: "Scan QR code to join" (Google code scanner, `play-services-code-scanner`), and the
  `picfort://join` deep link on `MainActivity`. Redeem → Immich address, Picfort server and key
  are filled in and locked (with "Enter manually" to undo), each joinable server is a checked row
  ("School journal · school.example.com", untick to skip). The person types email + password;
  Connect signs in, saves the Picfort server, then connects each ticked server.
- `:app` settings: `ServersScreen` (route `Screen.Servers`): Immich (address, signed-in email),
  Picfort (address, API key; the old `FrameSettingsDialog` form), every `JoinableServer` (address
  or "Not connected"), "Invite to the family" → `POST /invites`, QR (ZXing core) for 15 minutes
  with a countdown, `DELETE /invites` on leaving.

## Verification

- Server: `tests/test_invites.py` (create, redeem once, expiry, replace, wrong-code limit, open path).
- App: unit tests for the join link parser and setup prefill; Paparazzi for `ServersScreen`, the
  QR sheet and the setup screen with an invite.
- Device: invite on the test server, redeem on the emulator through the deep link.

## Done so far (2026-12-13)

- [x] Server: `invites.py`, `POST/DELETE /invites`, open `POST /join`; `tests/test_invites.py`.
- [x] App: setup "Scan QR code to join the family", `picfort://join` deep link, invite card with
  the school journal tickable; Settings → Servers with the QR code; unit tests and Paparazzi.
- [x] Emulator, test server: `maestro/join-family.yaml` (invite → deep link → email/password →
  Wall → Servers shows the school server and a new QR); `smoke.yaml`, `setup-errors.yaml` green.
- [ ] **Owner, on phones:** scan the QR with the Google code scanner (no camera on the emulator),
  and with the system camera app. Then mark this task `done`.
