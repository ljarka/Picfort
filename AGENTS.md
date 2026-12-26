# Picfort — AGENTS.md

Android family photo ecosystem: unified Immich + local photo timeline, e-paper frame mode,
shared Family Wall, shopping lists, recurring family events, and member profiles.

This file is the index. Keep it short (< 150 lines); details live where the table below says.

## Start here (first time in this repo)

1. Read this file, then [docs/tasks/README.md](docs/tasks/README.md).
2. Run `./scripts/check-modular-boundaries.sh` and `./gradlew testDebugUnitTest`. Must be green before any change.
   Run `./scripts/install-git-hooks.sh` once: the pre-commit hook runs `ktlintFormat` on staged Kotlin files.
3. Before touching an area, read its module `AGENTS.md` and the ADRs it links ([ADR 0011](docs/decisions/0011-modular-architecture.md)).
4. Finish with the Definition of Done below; leave the next task specified.

## Where knowledge lives

| Need | Read |
|---|---|
| **Why, how, what next (constitution)** | [specs/mission.md](specs/mission.md), [specs/tech-stack.md](specs/tech-stack.md), [specs/roadmap.md](specs/roadmap.md) |
| **What to do next, exactly** | [docs/tasks/](docs/tasks/README.md) (task queue) |
| Architecture & Modularization | [ADR 0011](docs/decisions/0011-modular-architecture.md) |
| Architecture decisions | [docs/decisions/](docs/decisions/README.md) (ADRs) |
| Roadmap & Status | [docs/STATUS.md](docs/STATUS.md) |
| Module scope & details | `<module>/AGENTS.md` |
| Procedures: device test, new feature module, finishing a task | [.agents/skills/](.agents/skills/) (`picfort-*`, [Agent Skills](https://agentskills.io) format) |

Do not load the whole project. Each module's `AGENTS.md` tells you what to read.

## Module map

| Module | Scope | Status |
|---|---|---|
| `:core:model` | Pure domain models (`FamilyMember`, `ShoppingList`, `FamilyEvent`, provider interfaces); Android + iOS | done |
| `:core:ui` | Design tokens, `PicfortTheme`, `MemberAvatar`, `ServerRequiredContent`, shared drawables; Android + iOS | done |
| `:core:database` | Room DB v29, DAOs (`BackupDao`, `RemoteAssetsDao`, `UsersDao`), Entities | done |
| `:core:network` | `PicfortServerClient`, `ServerUrlStore`, `AccessTokenStore`, `FrameSettingsStore` | done |
| `:core:server` | The server as shared code sees it: `PicfortServer`, `PicfortServerException`, the plain http rule, the iOS client; Android + iOS | done |
| `:feature:wall` | Family Wall posts feed, photo posting, reactions, today summary panel | done |
| `:feature:shopping` | Shared shopping lists, checklist items, categories, receipts & spending (wishlist: T-041/42) | done |
| `:feature:events` | Family events, birthdays, recurring countdowns, detail & form | done |
| `:feature:family` | Family members management, nickname/color editing, hidden toggles | done |
| `:feature:frame` | Ambient e-paper frame control, photo push via `FrameSender`, pairing setup | done |
| `:feature:school` | School timetables: child chips, "finishes at" card, week by day, bell schedule, editing | done |
| `:shared:events` | Lists, detail, form, logic and server calls of `:feature:events`; Android + iOS | done |
| `:shared:shopping` | Lists, receipts, spending, logic and server calls of `:feature:shopping`; Android + iOS | done |
| `:shared:family` | Members and their settings, logic and server calls of `:feature:family`; Android + iOS | done |
| `:shared:school` | Screens, logic and server calls of `:feature:school`; Android + iOS | done |
| `:shared:setup` | The one-page setup and the family's QR code, used by `:app` and `:iosApp`; Android + iOS | done |
| `:shared:wall` | Feed, posts, comments, reactions, logic and server calls of `:feature:wall`; Android + iOS | done |
| `:feature:timeline` | Photo timeline, justified layout, full-screen viewer, albums, search, sync | done |
| `:feature:school-journal` | School-server grades & messages, "new" dot on Wall/School, notifications; removable (ADR 0017) | done |
| `:feature:map` | Family map: everyone's last position, notes (Wall posts with a place), my best photos, sending this phone's, Settings → "Location" | in progress |
| `:iosApp` | The iPhone app ([ADR 0028](docs/decisions/0028-iphone-shared-kotlin.md)): setup, Wall, Shopping, Events, School and Family so far; Gradle module and Xcode project in one | in progress |
| `:app` | Thin shell: `MainActivity`, root navigation graph, `AppShell`, Hilt assembly | done |

## Architecture rules

1. **Strict Feature Isolation** — Features **NEVER** depend directly on each other ([ADR 0011](docs/decisions/0011-modular-architecture.md)).
2. **Cross-Feature Contracts in `:core:model`** — Interfaces like `FamilyMemberProvider`, `FamilyEventsProvider`, `FrameSender`, and `ImmichUsersSync` bridge features via Hilt in `:app`.
3. **Core Layer Boundaries** — `:core:model` has zero UI/network/db dependencies; `:core:ui` has no db/network dependencies.
4. **Fast Isolated Tests** — Run tests per module: `./gradlew :feature:<name>:testDebugUnitTest :feature:<name>:verifyPaparazziDebug` (takes ~2s).
5. **Enforced Boundaries** — Verified by `./scripts/check-modular-boundaries.sh`.
6. **Code shared with iOS** ([ADR 0028](docs/decisions/0028-iphone-shared-kotlin.md)) — modules with the `picfort.kmp.library` plugin; no `java.*`, `android.*`, Hilt or OkHttp in `commonMain`. A `:shared:<name>` is used only by `:feature:<name>` and `:iosApp` (`:shared:setup` by `:app` and `:iosApp`).

## Definition of Done (every task)

- [ ] `./scripts/check-modular-boundaries.sh` green.
- [ ] `./gradlew ktlintCheck` green (`./gradlew ktlintFormat` fixes most; rules in `.editorconfig`, [ADR 0013](docs/decisions/0013-ktlint.md)).
- [ ] `./gradlew testDebugUnitTest` and relevant Paparazzi tests green.
- [ ] Module `AGENTS.md` updated for every module touched (< 80 lines).
- [ ] New decision → ADR; task queue updated: task `done` with commit hash.

## Environment

- JDK 21, Android SDK (API 37 compileSdk, 26 minSdk).
- Picfort server (Python) in `picfort-server/`.
- Code intelligence: prefer MCP `serena` (`.serena/project.yml`, `kotlin` + `python`) for symbol
  lookup, references and symbol-level edits across Android and `picfort-server/`. When Android
  Studio is open, MCP `android-studio-index` (`ide_find_references`, `ide_refactor_rename`; call
  `ide_sync_files` after edits) and `android-studio` (`get_file_problems`, `build_project`) are
  also available. Fallback → grep.
- Device smoke test: `./scripts/maestro-smoke.sh` (Maestro flows in `maestro/`; test account from
  `~/.config/picfort/test.env`, test server `picfort_test` on :5051 — never the family's server).
  Feature flows set up their own data with `maestro/scripts/test-data.js` (test server only).
