# T-172 — Event reminders on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`, `:shared:events`), Android (`:feature:events`)
**Depends on:** T-161, T-039
**Decisions:** [ADR 0015](../decisions/0015-event-reminders-on-the-phone.md), [ADR 0030](../decisions/0030-iphone-notifications.md)

## Goal

The iPhone reminds of events and birthdays like Android: the same defaults, the same choices on an event, on time and
without a connection. Nothing visible changes on Android.

## Design

- **Shared:** the plan, the stored choices and the re-planning move to `:shared:events`, with the reminder row and the default
  reminders' list. Android keeps AlarmManager, its receivers and WorkManager.
- **iPhone:** each reminder is a planned notification of iOS, at a clock time without a time zone. iOS shows it without
  telling the app, so a planned one whose time has passed counts as shown.
- **At most 48 planned**, the soonest ones: iOS holds 64 for the whole app, and shopping needs some.
- **Re-planned** when the list, a default, a choice or a name changes, and each time the app opens, on any tab. In the
  background only from T-174 on.
- **The question about notifications** comes when the Events tab has something to remind of, not at the first start.
- **Defaults** are behind the gear: "Event reminders". After a no they show "Notifications are off", which opens the iPhone's
  Settings.
- **A tap** opens the event; with an event form open, after it closes.
- **A form open in another tab** (a receipt, a post) is dropped when a reminder is tapped; Android keeps it.
- **Signing out** removes planned and shown reminders and the choices. The defaults stay.

## Owner steps

On a real iPhone, with the test account, together with the other screens:

1. Open Events and allow notifications. Add an event a quarter of an hour ahead, choose "At the start time", close the app and
   lock the iPhone. The reminder comes on time; tapping it opens the event.
2. The same in airplane mode.
3. Turn notifications off in the iPhone's Settings: "Event reminders" says so, and a tap leads back there.

## Done when

- [x] `ReminderPlanTest` passes with only imports and date types changed; Events' screenshots without re-recording.
- [ ] New tests on both systems: re-planning, the limit, a reminder shown by the system isn't planned again, signing out.
- [ ] An update on Android keeps the defaults and choices (`maestro/events-reminders.yaml` on an emulator).
- [ ] Simulator, test server only, new `maestro/ios/event-reminders.yaml`: allow, choose, the reminder comes, a tap opens the event.
- [ ] The owner's steps on a real iPhone.
- [ ] `AGENTS.md` of the touched modules (done); GitHub's `iphone.yml` green.
