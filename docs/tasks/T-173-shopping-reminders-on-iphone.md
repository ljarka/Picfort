# T-173 — Shopping reminders on an iPhone

**Status:** ready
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
- One place in `:iosApp` gets the taps, with T-172's.

## Done when

- [ ] Android's tests pass with only imports and date types changed; Shopping's screenshots without re-recording.
- [ ] New tests on both systems for what moved; signing out removes the reminders.
- [ ] Simulator, then the owner's iPhone: the reminder, "Snooze 1h", a tap.
