# T-162 — Shopping in shared code

**Status:** in-progress (the code is ready; left: the emulator)
**Component:** Android (new `:shared:shopping`, `:feature:shopping`, `:core:model`, `:core:ui`, `:core:server`, `:core:network`)
**Depends on:** T-160 (the same move for Events)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

Lists, receipts and spending on Android run from code that also compiles for iOS. Nothing visible changes.

## Design

| `:shared:shopping` (Android + iOS) | `:feature:shopping` (Android) |
|---|---|
| `ShoppingApi`, `ShoppingRepository`, the lists, one list, the receipt sheet and spending with their view models, money and dates | Hilt, `FileOfflineCopy`, camera and photo picker, `reminders/*`, wishlist, on-device receipt reading, `ShoppingAssistantImpl`, all tests and screenshots |

Rules from T-157 and T-160 that apply again: the package stays `…picfort.ui.shopping`; no two files with the same name
in both modules; `:feature:shopping` exposes the shared module with `api`; `@HiltViewModel` subclasses pass plain
parameters in.

- **Slots:** the wishlist above the lists, the reminder's bell and its row. An empty slot leaves no gap or heading. What
  the wishlist needs leaves `ShoppingListsUi` for a state of its own.
- **Receipt reading:** `ReceiptReader` is an interface in shared code and optional. Without one, "Read again" doesn't show
  and shop, date and total are typed, as on Android phones without Gemini Nano.
- **A receipt's photo** reaches the view models as JPEG bytes; making them from a `Uri` stays on Android.
- **Server contract** (`:core:server`): a request can carry a photo form (`PhotoForm`) and an ETag (`ifNoneMatch`), in both
  clients. An open list asks every 10 s with its revision, and a new receipt is a form.
- **Money:** minor units as `Long`, no `BigDecimal`. The currency's format comes from the system (`expect`).
- **Repository:** `ConcurrentHashMap` becomes atomic updates of immutable maps; the order of changes stays the same.
- **Icons:** the camera and the bar chart join `PicfortIcons`.

In two pull requests, because of the change-scope limit: the server contract, then the move.

## Done when

- [x] Shopping's and spending's screenshots, and Shopping in `:app`'s, pass without re-recording.
- [x] `ShoppingRepositoryTest`, `ShoppingReceiptTest`, `SpendingTest`, `WishlistRepositoryTest` and
  `ShoppingReminderTimesTest` pass with only imports, dates and constructors changed.
- [ ] New in `commonTest`: method, path and body of every `ShoppingApi` call; money and dates in English and Polish.
  Green on both systems.
- [ ] Installed over the previous version, the app keeps the offline copy and a list's reminder.
- [ ] Maestro on the test server: `shopping-reminders.yaml`.
- [x] `AGENTS.md` of the touched modules and the root module map updated; the Definition of Done is met.
