# T-171 — Installing and notifications on the iPhone: two decisions

**Status:** in-progress
**Component:** docs
**Depends on:** T-158
**Decisions:** [ADR 0029](../decisions/0029-installing-on-iphone.md), [ADR 0030](../decisions/0030-iphone-notifications.md)

## Goal

The owner decides how the app gets onto the family's iPhones, and how news reaches them. No code in this task.

## Proposed

- **Installing:** the Apple Developer Program ($99 a year) and TestFlight, built and uploaded by GitHub.
- **Notifications:** reminders planned on the iPhone, Wall news when iOS wakes the app; no push through Apple.

The two don't depend on each other: the proposed notifications should also work with a free Apple ID (not tried).

## Owner's answers (2026-12-26)

- **Installing:** free for now, from the Mac. TestFlight waits until the family is to use the app every day.
- **Notifications:** as proposed, without push, when iOS allows.

## Done when

- [x] One ADR each, with the options, their price and what leaves the family's server.
- [x] The owner's answers are written here, and both ADRs say what was decided.
- [x] Briefs for the work that follows: T-172, T-173, T-174.
- [x] `specs/tech-stack.md` says what was decided.
