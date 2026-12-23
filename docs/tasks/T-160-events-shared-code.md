# T-160 — Events in shared code

**Status:** ready
**Component:** Android (new `:shared:events`, `:feature:events`, `:core:model`, `:core:ui`)
**Depends on:** T-157 (the same move for School)
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The Events tab on Android runs from code that also compiles for iOS. Nothing visible changes.

## Design

| `:shared:events` (Android + iOS) | `:feature:events` (Android) |
|---|---|
| `EventsModels`, `EventsApi`, `EventsRepository`, `EventMembers`, the list, detail and form with their view models | Hilt, lifecycle, back button, opening a map, `reminders/*`, birthday photos, album and wishlist UI, all tests and screenshots |

Rules from T-157 that apply again: the package stays `…picfort.ui.events`; no two files with the same name in both
modules; `:feature:events` exposes the shared module with `api`; `@HiltViewModel` subclasses pass plain parameters in.

### What only Android has: slots

Reminders, albums, wishlist and birthday photos stay in `:feature:events`. The shared detail and form take them as
composable slots; an empty slot leaves no gap or heading. The detail is one `LazyColumn`, so birthday photos need a
`LazyListScope` slot. View models: what those four need moves to the Android subclasses.

### Dates

`FamilyEvent` moves to common code with `kotlinx-datetime`'s `LocalDate` and `LocalTime`, and `EventsSegment`,
`EventRepeat` and `FamilyEventsProvider` go with it. `:core:model` gets `kotlinx-datetime` as `api`.

- **Changed outside Events:** the Wall's `TodayPanel` and `FamilyWallViewModel`, `:app`'s `PicfortAssistantHandler`.
  They convert with `toJavaLocalDate()` where an event comes in and keep `java.time` inside.
- **Not moved:** `DayPhotosProvider`, `EventAlbumsProvider`, `WishlistProvider`.
- Month names, "12 Mar 2027" and similar: `expect` functions as in `SchoolTime` (`java.time` / `NSDateFormatter`).
  Compare old and new text in every JVM locale. `YearMonth` becomes a year and a month.
- "Today" still comes from the phone's time zone.

### Icons

Shared code can't use `R.drawable`. `ic_cake` and `ic_repeat` become `ImageVector`s in `:core:ui`'s common code;
the XML files go when nothing uses them. No resources plugin for two icons.

### Server

`EventsApi` builds `ServerRequest`s for `PicfortServer`. The PATCH still sends only changed fields: an iPhone that knows
nothing about albums must not clear one.

## Done when

- [ ] Events' screenshots, and those of the Wall and `:app` that show events, pass without re-recording.
- [ ] `EventsModelsTest`, `EventsRepositoryTest`, `EventAlbumSharingTest`, `ReminderPlanTest` and `TodayPanelTest` pass
  with only imports, dates and constructors changed.
- [ ] New in `commonTest`: method, path and JSON of every `EventsApi` call; the PATCH leaves an unchanged album out;
  month names and dates. Green on both systems.
- [ ] Installed over v1.4.0, the app keeps reminder settings and a reminder chosen for one event.
- [ ] Maestro on the test server: `events-member-filter.yaml`, `events-birthday-photos.yaml`, `events-reminders.yaml`.
- [ ] `AGENTS.md` of the touched modules and the root module map updated; the Definition of Done is met.
