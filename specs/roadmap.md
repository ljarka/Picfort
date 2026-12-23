# Picfort — Roadmap

> Part of the project constitution: [mission](mission.md) (why) · [tech stack](tech-stack.md) (how) ·
> **roadmap** (what next). This file looks **ahead only**; what is done and each task's status
> live in [docs/STATUS.md](../docs/STATUS.md).

## How to read it

- **One step = one task** (`T-xxx`): one pull request, about one agent session, reviewed by the owner.
- Steps are in order; take the first one that is not done. Each has a goal and a *done when* line.
- A step marked *(to write)* has no task brief yet: writing it in `docs/tasks/` is the first part of
  the work, and Android screens start with a mockup the owner approves.
- Already shipped: wall, shopping, receipts & spending, events & birthdays, school timetables,
  school journal, timeline, backup, browser frame (see STATUS.md).

## 1. Easy self-hosting

So that another family can install Picfort in under an hour, without help.

| Step | Goal | Done when… |
|---|---|---|
| **T-085** Install guide | One page from "I have Immich" to "the app is connected": server, API key, APK, first run. | Someone follows it on a clean machine in under an hour; README links to it. |
| **T-087** Release notes & upgrades | Each release says what changed and how to update safely. | Releases carry notes; the update path (`docker compose pull`) is tested with a migration in CI. |

## 2. Backup gaps

| Step | Goal | Done when… |
|---|---|---|
| **T-005** Backup album filter | Back up only chosen phone albums. | The choice is in backup settings and respected by the worker. |

## 3. Family map

See where everyone is, from the Family Wall ([ADR 0027](../docs/decisions/0027-family-map.md)).

| Step | Goal | Done when… |
|---|---|---|
| **T-150** Positions on the server | Keep each member's last position, no history. | The family can read positions; turning sharing off deletes them. |
| **T-151** Sending from the phone | Send the position in the shared 15-minute job. | A closed app still sends; Settings has a switch. |
| **T-152** Map screen | Photo pins on a map, opened from the Wall's toolbar. | Tapping a person shows where they are and how old that is. |
| **T-153** Photos on the map | A switch that shows the best Immich photos by place. | Clusters open into the full-screen viewer. |
| **T-154** Place on a Wall post, notes on the map | Add where you are to a post, from the Wall or the map. | The post shows on the Wall and on the map. |

## 4. iPhone pilot

Find out whether the family features can run on an iPhone from the same code, before deciding on iOS
([ADR 0028](../docs/decisions/0028-iphone-shared-kotlin.md), proposed). On the branch `kmp-pilot`; the mission's
"Android only" stays until the owner decides in T-158.

| Step | Goal | Done when… |
|---|---|---|
| **T-156** Shared core | The core code School needs also compiles for iOS. | The Android app is unchanged: no screenshot re-recorded. |
| **T-157** School in shared code | School runs from code that both systems can use. | School's screenshots and Maestro flows pass as before. |
| **T-158** School on an iPhone | The owner tries School on a real iPhone. | The owner's decision is written in ADR 0028. |

## Later, not planned yet

- Self-hosted push (UnifiedPush/ntfy), only if polling delays start to hurt — needs an ADR first
  ([tech stack](tech-stack.md#notifications)).
