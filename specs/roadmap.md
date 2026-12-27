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

## 4. Picfort on iPhone

The family features on an iPhone, from the same code as on Android. The pilot with School (T-156 to T-158) worked and
the owner said yes on 2026-12-23 ([ADR 0028](../docs/decisions/0028-iphone-shared-kotlin.md)). Photos, backup, the map
and the frame stay on Android.

| Step | Goal | Done when… |
|---|---|---|
| **Events on iPhone** ([T-160](../docs/tasks/T-160-events-shared-code.md), [T-161](../docs/tasks/T-161-events-on-iphone.md)) | The second tab: a tab bar, and members with their names, colors and photos. | An event added on the iPhone shows on Android. The same trial covers what T-158 left: typing, the time picker, airplane mode, VoiceOver. |
| **Shopping on iPhone** ([T-162](../docs/tasks/T-162-shopping-shared-code.md), [T-163](../docs/tasks/T-163-shopping-on-iphone.md)) | Lists with the offline copy; receipts typed by hand. | The list opens in a shop without a connection. |
| **Gift ideas on iPhone** ([T-164](../docs/tasks/T-164-gift-ideas-on-iphone.md), draft) | The wishlist above the lists and in an event. | A gift reserved on the iPhone shows as reserved on Android. |
| **Family on iPhone** ([T-165](../docs/tasks/T-165-family-shared-code.md), [T-166](../docs/tasks/T-166-family-on-iphone.md)) | Members, their settings, children in School. | A child added on the iPhone shows in School on Android. |
| **Wall on iPhone** ([T-167](../docs/tasks/T-167-wall-shared-code.md), [T-168](../docs/tasks/T-168-wall-on-iphone.md)) | Posts with photos and reactions; animated GIFs with a decoder of our own. | A post with a photo goes both ways. |
| **Setup on iPhone** ([T-169](../docs/tasks/T-169-setup-shared-code.md), [T-170](../docs/tasks/T-170-setup-on-iphone.md)) | The real setup page and the family's invite instead of the pilot's form. | Someone in the family signs in without help. |
| **Reminders on iPhone** ([T-172](../docs/tasks/T-172-event-reminders-on-iphone.md), [T-173](../docs/tasks/T-173-shopping-reminders-on-iphone.md)) | Events, birthdays and shopping lists, planned on the iPhone ([ADR 0030](../docs/decisions/0030-iphone-notifications.md)). | A reminder comes on time with the app closed and without a connection. |
| **Wall news on iPhone** ([T-174](../docs/tasks/T-174-wall-news-on-iphone.md)) | The first reaction and comments, when iOS wakes the app; no push. | A comment made on Android shows as a notification on the iPhone. |

## Later, not planned yet

- The iPhone app for the family's daily use: TestFlight, which needs a paid Apple membership
  ([ADR 0029](../docs/decisions/0029-installing-on-iphone.md)).
- Self-hosted push (UnifiedPush/ntfy), only if polling delays start to hurt — needs an ADR first
  ([tech stack](tech-stack.md#notifications)).
