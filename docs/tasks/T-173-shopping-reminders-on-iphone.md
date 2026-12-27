# T-173 — Shopping reminders on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`, `:shared:shopping`), Android (`:feature:shopping`)
**Depends on:** T-163, T-172, T-040
**Decisions:** [ADR 0030](../decisions/0030-iphone-notifications.md)

## Goal

The bell on a shopping list also works on the iPhone: the same times to choose from, "Snooze 1h", and a tap opens the list.
Nothing visible changes on Android.

## Design

- Move to `:shared:shopping`: the times, the texts, which lists lose their reminder, the sheet. Android keeps AlarmManager.
- The text is written when the reminder is planned, so it is planned again each time the list on the phone changes.
- With the last item checked off, the planned reminder is removed, and a shown one goes away.
- "Snooze 1h" is an action of the notification; iOS starts the app in the background for it.
- At most 16 planned, the soonest ones: event reminders take 48 of iOS's 64.
- Each time the app opens, if there are reminders, the lists are refreshed: a deleted or archived list loses its reminder. With
  the app closed the text stays as it was, and a reminder of a finished or deleted list still shows (ADR 0030).
- One place in `:iosApp` gets the taps, with T-172's.

## Done when

- [x] Android's tests pass with only imports and date types changed; Shopping's screenshots without re-recording.
- [ ] New tests on both systems for what moved; signing out removes the reminders. (written; iOS runs them on GitHub)
- [ ] An update on Android keeps the reminders set before it (`maestro/shopping-reminders.yaml` on an emulator).
- [ ] Simulator (`maestro/ios/shopping-reminders.yaml`), then the owner's iPhone: the reminder, "Snooze 1h", a tap.
