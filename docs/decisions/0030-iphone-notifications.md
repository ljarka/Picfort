# ADR 0030 — Notifications on the iPhone: planned on the phone, news when iOS wakes the app

**Status:** accepted (by the owner, 2026-12-26)  
**Date:** 2026-12-26  
**Task:** [T-171](../tasks/T-171-iphone-installing-and-notifications-decisions.md)

## Context

Android has two kinds of notifications, and neither uses a push service:

- **Reminders** of events, birthdays and shopping lists: planned and stored on each phone ([ADR 0015](0015-event-reminders-on-the-phone.md)).
- **News**: the first reaction and comments on my Wall posts. The phone asks the server every 15 minutes
  ([ADR 0018](0018-wall-reaction-notifications.md)).

On an iPhone the first kind works the same. The second doesn't: an app can't ask every 15 minutes. It can request a
background refresh, and iOS picks the time. Apple's engineers: "You have
[virtually no control](https://developer.apple.com/forums/thread/725675) over this", and an app that is rarely opened may
get none. One developer measured [6 to 12 hours](https://developer.apple.com/forums/thread/862563) overnight.

Instant news on an iPhone always passes through Apple's push service. The [mission](../../specs/mission.md) says: no cloud
services, push included.

## Options for news

| Way | How fast | What leaves the family's server | What it needs |
|---|---|---|---|
| **Background refresh** | when iOS decides: minutes to many hours; at once when the app is opened | nothing | nothing new; should also work with a free Apple ID (not tried) |
| **Our server → Apple → iPhone** | seconds | the iPhone's push address and "something is new" to Apple; the words can stay at home | the paid membership, an Apple key on the server, an exception in the mission |
| **ntfy** | seconds | [a message id and a hashed topic](https://docs.ntfy.sh/config/) through ntfy.sh, Google and Apple | one more container, and the ntfy app on every iPhone; a tap doesn't lead straight to Picfort |
| **Apple's Local Push Connectivity** | seconds, only on the home Wi-Fi | nothing | Apple's permission, for an app like ours ["not guaranteed or even likely"](https://developer.apple.com/forums/thread/770029) |

## Decision

1. **Reminders are planned on the iPhone**, by the same rules, defaults and choices as on Android. The planning moves to
   the shared modules; iOS gets its own scheduler (`UNUserNotificationCenter`).
2. **News comes with background refresh** (`BGAppRefreshTask`, asked for at the earliest in 15 minutes). The same wake
   also re-plans the reminders, so events added by others are included. Opening the app does both at once.
3. **No push through Apple for now.** The mission stays as it is. When late news starts to hurt, the next step is our
   server → Apple without any content, in an ADR that replaces point 3.

## Consequences

- **Reminders come on time**, without a connection and with the app closed.
- **Wall news can be hours late**, most of all on an iPhone where Picfort is rarely opened. After the app is swiped away in
  the app switcher, expect none until it is opened again.
- An event added by someone else shortly before its reminder can be missed. On Android that window is about 6 hours; here
  it has no fixed length.
- iOS keeps only [64 planned notifications](https://developer.apple.com/forums/thread/860039) for an app, and reports differ
  on which ones it drops. We plan only the soonest ones, below that number, and fill up at every wake.
- A reminder's text is written when it is planned. A shopping reminder can list something bought in the meantime by
  someone else; Android reads the list at the moment it shows it.
- The server must be reachable: at home, or over the family's tunnel, as on Android. In the background iOS allows the
  local network only [after a yes in the open app](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy).
- iOS asks about notifications once. We ask when the Events tab has something to remind of, with the first
  shopping reminder or after a Wall post, not at the start; after a no,
  the reminder settings lead to the iPhone's Settings.

## Rejected

- **Push through Apple, now:** it needs an exception to the first principle, and the server would hold our Apple key.
  Other families can't get that key, so for them we would have to run a relay.
- **ntfy:** a container and a second app for each person, against "simple to self-host", and still through Apple.
- **Local Push Connectivity:** depends on a permission Apple mostly gives to calling apps.

## Order of work

1. Event reminders ([T-172](../tasks/T-172-event-reminders-on-iphone.md)).
2. Shopping reminders ([T-173](../tasks/T-173-shopping-reminders-on-iphone.md)).
3. Wall news and the background refresh ([T-174](../tasks/T-174-wall-news-on-iphone.md)), with a real iPhone: the simulator
   doesn't show when iOS wakes an app.
