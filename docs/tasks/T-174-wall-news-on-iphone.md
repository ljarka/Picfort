# T-174 — Wall news on an iPhone, and the background refresh

**Status:** in-progress
**Component:** iOS (`:iosApp`, `:shared:wall`), Android (`:feature:wall`)
**Depends on:** T-168, T-172
**Decisions:** [ADR 0018](../decisions/0018-wall-reaction-notifications.md), [ADR 0030](../decisions/0030-iphone-notifications.md)

## Goal

The author of a Wall post gets a notification for the first reaction and for comments, when iOS lets the app ask. The
same wake re-plans the reminders.

## Design

- Move to `:shared:wall`: the two questions to the server, their cursors, the texts. Android keeps its 15-minute job.
- `BGAppRefreshTask`: registered before the app finishes launching, asked for again each time it runs and each time the
  app goes to the background, at the earliest in 15 minutes. It needs `BGTaskSchedulerPermittedIdentifiers` and
  `UIBackgroundModes` in `Info.plist`.
- One run: Wall news, then the events and their reminders. It stops when iOS says so and keeps the cursor.
- The Keychain is readable with the iPhone locked, after the first unlock since a restart (`AfterFirstUnlockThisDeviceOnly`).
  Before it a run finds nobody signed in and deletes nothing.
- Opening the app asks as well. With the Wall on the screen, posts it has loaded bring no notification, then or later; a
  comment on an older post does.
- iOS asks about notifications after a post too: not everyone opens Events.
- Signing out deletes the cursors: the next login starts from "now".

## Done when

- [x] Android's tests pass with only imports and date types changed.
- [ ] New tests: the first run is silent, a failed one keeps the cursor, one notification per post. (written; iOS runs them on GitHub)
- [ ] iPhone, a run started by hand from Xcode (`iosApp/AGENTS.md`; the simulator refuses background refresh): it shows a notification; a tap opens the post.
- [ ] The owner's iPhone, for a few days: how late the news comes, written here.
