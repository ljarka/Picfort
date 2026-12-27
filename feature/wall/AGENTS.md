# feature:wall — AGENTS.md

Family wall vertical slice: one feed of post cards, today panel (events/trips/birthdays), photo posting, reactions, comments, filtering.
The screen, its logic and the server calls live in [`:shared:wall`](../../shared/wall/AGENTS.md) (Android + iOS, T-167); here is what only Android has.

## Scope & Files

| File | Purpose |
|---|---|
| `ui/wall/FamilyWallScreen.kt` | `FamilyWallScreen`: the Android wiring of `:shared:wall`'s screen; `FamilyWallHiltViewModel`; `rememberPlaceRequest` (permission while in use); `WallNoteSheet` = a note from the map: exact place, never posted without one (T-154) |
| `ui/wall/WallPhotoFiles.kt` | `UriWallPhotos`: photos compressed to JPEG, GIFs (by header) sent unchanged ≤10 MB (T-147); `rememberComposePhoto`: camera, picker, pictures from the keyboard |
| `ui/wall/WallPlace.kt`, `ComposePlaceViewModel.kt` | `PlaceFinder` (`CurrentLocation`, rounded to 3 decimals on the Wall), names from Immich `/api/map/reverse-geocode` |
| `ui/wall/WallMapNotes.kt` | `MapNotes` for the family map, `/wall/places` (T-154) |
| `ui/wall/WallModule.kt` | Hilt: `WallApi` and `WallRepository` of `:shared:wall`, the notification checker |
| `ui/wall/WallReactionNotifications.kt` | `WallNotificationChecker` (`@IntoSet` `NotificationChecker`): asks and words it with `WallNews.kt` of `:shared:wall`, cursors per Immich user: "Tata reacted ❤️" (ADR 0018) and comments, one per post (`comments:` cursor, tag `wall-comments`, T-146); taps carry `EXTRA_OPEN_WALL_POST_ID` |
| `ui/wall/WallAssistantImpl.kt` | `WallAssistantProvider` for Gemini AppFunctions (T-074) |
| `test/…/WallScreenshotTest.kt` | Paparazzi: wall feed, post cards (0/1/5 comments), comments window (light, dark, empty, loading), frame card, reaction bar, filtered, today panels |

## Public Contract / Navigation Entry Points

- `FamilyWallScreen(openPostId, onPostOpened, onSettingsClick, onEditMember, onOpenFamily, onOpenEvent, onOpenEvents, onOpenFrame, onOpenMemories, onSetUpServer, topBarActions)`;
  `onOpenMemories` (T-096) & `onOpenFrame`: actions in the full-screen `FramePhotoViewer` opened by tapping `FramePhotoCard`, routed by `:app` to `MemoriesScreen` / `FrameScreen`;
  `topBarActions`: icons from `:app` before Settings (the school journal's, ADR 0017), unknown here;
  `onOpenFamily` is the "+" circle at the end of the avatar row (opens Family settings);
  `openPostId` (T-146): `:app` passes a tapped notification's post or map note, the Wall opens its comments and
  fetches a post the feed no longer reaches (`olderPostId`);
  `onOpenPlace(postId)` (T-154): `:app` opens the family map there.
- `WallNoteSheet(onDismiss, onPosted)`: `:app` shows it over the family map.
- `WallNotificationChecker`: bound `@IntoSet` as `NotificationChecker` for `:app`'s shared notification poll.

## Dependencies & Boundaries

- **Never log coordinates** (ADR 0027).
- Depends on `:core:model` (`FamilyMember`, `FamilyMemberProvider`, `FamilyEventsProvider`).
- Depends on `:core:ui` (`PicfortTheme`, `MemberAvatar`, `MemberCarousel`, `SettingsAction`, `ServerRequiredContent`).
- Depends on `:shared:wall` and `:core:network` (`PicfortServerClient`); GIF decoders are registered in `:app`.
- A file here must not share its name with one in `:shared:wall`: the package is the same.
- **NEVER** depends directly on other feature modules (`:feature:events`, `:feature:shopping`, `:feature:family`).
- Consumes family members via `FamilyMemberProvider.allMembers` (bound in `:app` from `:feature:family`): the avatar row shows manual members too; they just have no posts.
- Consumes upcoming events for `TodayPanel` via `FamilyEventsProvider` interface (bound in `:app` from `:feature:events`).

## Verification

```bash
./gradlew :feature:wall:testDebugUnitTest :shared:wall:testDebugUnitTest
./gradlew :feature:wall:verifyPaparazziDebug
./gradlew :feature:wall:recordPaparazziDebug # on intentional UI changes
./scripts/maestro-smoke.sh maestro/wall-reactions.yaml   # device, test server: react, count, take back
./scripts/maestro-smoke.sh maestro/wall-comments.yaml    # device, test server: comment, card shows it, delete
./scripts/maestro-smoke.sh maestro/wall-links.yaml       # device, test server (needs internet): link → preview
./scripts/maestro-smoke.sh maestro/map-notes.yaml        # device, test server: place on a post → map, note on the map → Wall
```
