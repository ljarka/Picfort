# T-171 — Installing and notifications on the iPhone: two decisions

**Status:** in-progress
**Component:** docs
**Depends on:** T-158
**Decisions:** [ADR 0029](../decisions/0029-installing-on-iphone.md), [ADR 0030](../decisions/0030-iphone-notifications.md) (both proposed)

## Goal

The owner decides how the app gets onto the family's iPhones, and how news reaches them. No code in this task.

## Proposed

- **Installing:** the Apple Developer Program ($99 a year) and TestFlight, built and uploaded by GitHub.
- **Notifications:** reminders planned on the iPhone, Wall news when iOS wakes the app; no push through Apple.

The two don't depend on each other: the proposed notifications should also work with a free Apple ID (not tried).

## Owner's answers

- Installing: *waiting*
- Notifications: *waiting*

## Done when

- [x] One ADR each, with the options, their price and what leaves the family's server.
- [ ] The owner's answers are written here, and both ADRs are accepted or changed.
- [ ] Briefs for the work that follows, in the order of ADR 0030, and one for the TestFlight upload; `specs/tech-stack.md`
  (*Notifications*, *Hosting and deployment*) says what was decided.
