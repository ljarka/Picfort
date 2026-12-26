# ADR 0026 — Joining the family with one-time invites from the Picfort server

**Status:** accepted (2026-12-13, owner decisions, T-148)

## Context

A new phone needs the Immich address, the Picfort server's address and `PICFORT_API_KEY`, and the
school server's address and key (ADR 0017). Typing them is the hardest part of setting up Picfort
for a family member. A QR code shown by a configured phone could carry them, but a photo of the
screen would then give lasting access to every server.

## Decision

1. **The QR carries no secrets that last.** It is `picfort://join?server=<Picfort URL>&code=<code>`.
   The code is random (`token_urlsafe(24)`), valid 15 minutes and redeemable once.
2. **The Picfort server holds the invite.** The inviting phone sends what only it knows (the
   Immich address it uses, the feature servers' addresses and keys) with `POST /invites`; the new
   phone gets them, plus the server's own API key, from `POST /join`. Invites live in memory: the
   server is one process, and losing open invites on a restart is harmless.
3. **`/join` is open** (no API key, no Immich token): the new phone has neither. Wrong codes count
   towards the same per-address limit as wrong API keys.
4. **The server never reads the feature servers' entries** (`servers: {id: {url, key}}`): the
   school journal stays removable (ADR 0017) on the server too. On the phone, features contribute
   through `JoinableServer` (`:core:model`), bound with `@IntoSet` inside the feature module.
5. **Immich credentials are never shared**: each person signs in with their own account.
6. **Google code scanner** (Play services) reads the QR: no camera permission, no scanner screen.
   Phones without Play services use the system camera (the deep link) or type the addresses.
   On an iPhone (T-170) Picfort has a small scanner page of its own, which needs the camera permission; the
   Camera app opens the link too. An iPhone can join but not invite.

## Consequences

- Anyone who photographs the QR within 15 minutes, before the family member scans it, can join.
  Leaving the QR screen withdraws the invite (`DELETE /invites`).
- Picfort now depends on Google Play services for scanning (optional at run time).
