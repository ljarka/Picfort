# Architecture decision records (ADRs)

Each file in this directory documents one major technical decision.

## Index

| ADR | Topic |
|---|---|
| [0001](0001-architecture-overview.md) | Three-tier architecture: Immich + Android + Picfort server (formerly ImageFrameServer) |
| [0002](0002-family-wall-storage.md) | Family Wall storage in the Picfort server's SQLite |
| [0003](0003-display-strategy.md) | ~~Tablet-first display strategy~~ — superseded by 0014 |
| [0004](0004-network-auth.md) | Frame endpoints open on trusted home network |
| [0005](0005-timeline-sync-stream.md) | Timeline from a local copy synced from Immich stream |
| [0006](0006-family-wall-auth.md) | Family Wall requires Immich token validation |
| [0007](0007-server-api-key.md) | Optional `PICFORT_API_KEY` for externally reachable server |
| [0008](0008-family-hub-storage.md) | Family-hub feature storage on Picfort server (schema changes: see 0016) |
| [0009](0009-receipts-gemini.md) | On-device receipt reading with Gemini Nano (when supported by phone) |
| [0010](0010-family-members-birthdays-recurring-events.md) | Manual members, birthdays, recurring events with additive migrations |
| [0011](0011-modular-architecture.md) | Multi-module architecture for focused, agent-friendly development |
| [0012](0012-serial-ksp.md) | One KSP task at a time (KSP2 in parallel left modules without Hilt code) |
| [0013](0013-ktlint.md) | ktlint for Kotlin code style, checked in CI |
| [0014](0014-browser-frame.md) | The frame in a web browser (`/frame`), only behind the server key |
| [0015](0015-event-reminders-on-the-phone.md) | Event reminders planned and stored on each phone (AlarmManager + 6-hourly re-plan) |
| [0016](0016-schema-migrations.md) | Data survives schema changes: a migration for every bump (server SQLite and Room state) |
| [0017](0017-school-journal-removable-module.md) | School journal in one removable module, own server and key, no `:core` changes |
| [0018](0018-wall-reaction-notifications.md) | Wall reaction notifications: the author's phone asks every 15 min, no push service |
| [0020](0020-member-immich-keys-for-photo-ai.md) | Family members' own narrow Immich API keys, added from the app, so the photo AI tags every library |
| [0021](0021-crash-reports-to-own-server.md) | Crash reports to the family's own server, without exception messages (proposed) |
| [0022](0022-video-ai-whisper-and-feed.md) | Dedicated Videos feed (Instagram/TikTok) & optional local speech-to-text + Ollama video AI (proposed) |
| [0023](0023-video-descriptions-only-in-immich.md) | Video descriptions live only in Immich; `video_ai.db` keeps transcripts (amends 0022) |
| [0024](0024-one-ollama-slot.md) | One Ollama slot: photo AI and video AI staggered starts + shared batch lock |
| [0025](0025-video-faces-immich-ml.md) | Video faces: LLM presence gate, Immich ML embeddings matched to Immich people, `ai/person/*` tags |
| [0026](0026-join-invites.md) | Joining the family: one-time invite codes from the Picfort server in a `picfort://join` QR, open `/join`, `JoinableServer` |
| [0027](0027-family-map.md) | Family map: last position only, sent by the shared 15-min job; MapLibre + OpenFreeMap tiles as an exception to "no cloud" |
| [0028](0028-iphone-shared-kotlin.md) | Picfort on iPhone: family features in shared Kotlin (Compose Multiplatform); photos, backup, map and frame stay on Android |
| [0029](0029-installing-on-iphone.md) | Installing on the family's iPhones: Apple Developer Program and TestFlight, uploaded by GitHub (proposed) |
| [0030](0030-iphone-notifications.md) | iPhone notifications: reminders planned on the phone, Wall news when iOS wakes the app, no push (proposed) |
