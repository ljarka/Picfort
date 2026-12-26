# T-174 — Wall news on an iPhone, and the background refresh

**Status:** ready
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
- The Keychain must be readable with the iPhone locked: check how the token is saved.
- Opening the app asks as well. What is on the screen doesn't also come as a notification.

## Done when

- [ ] Android's tests pass with only imports and date types changed.
- [ ] New tests: the first run is silent, a failed one keeps the cursor, one notification per post.
- [ ] Simulator: a run started by hand from Xcode shows a notification; a tap opens the post.
- [ ] The owner's iPhone, for a few days: how late the news comes, written here.
