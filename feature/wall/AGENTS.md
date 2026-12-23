# feature:wall — AGENTS.md

Family wall vertical slice: one feed of post cards, today panel (events/trips/birthdays), photo posting, reactions, comments, filtering.

## Scope & Files

| File | Purpose |
|---|---|
| `ui/wall/FamilyWallScreen.kt`, `WallOverlays.kt` | UI: `FamilyWallScreen`, `FamilyWallContent`, `WallFeed` (one `LazyColumn`: today panel, frame card, post cards; T-146), `FramePhotoCard` (`/frame/photo`, T-091), `PhotoBackdrop` (T-106); overlays in `WallOverlays.kt` (`FramePhotoViewer`, `PhotoViewer`, T-110) |
| `ui/wall/ComposeSheet.kt`, `ComposePlaceViewModel.kt` | `ComposeSheet` (text, photo, link, place chip), `rememberPlaceRequest` (permission while in use), `WallNoteSheet` = a note from the map: exact place, never posted without one (T-154) |
| `ui/wall/WallPlace.kt`, `WallMapNotes.kt` | `PostPlace`, `PlaceFinder` (`CurrentLocation`, rounded to 3 decimals on the Wall), names from Immich `/api/map/reverse-geocode`; `MapNotes` for the family map (T-154) |
| `ui/wall/WallPostCard.kt` | `WallPostCard` (T-146): header + ⋮ (pin/delete own), text, inset photo, quiet React/Comment pills, latest comment; no divider lines; `CommentLine`, `PostMenu`, `relativeTime` |
| `ui/wall/WallPostWindow.kt` | `WallPostWindow`: full-screen comments window (Dialog, top bar Back), `WallPostDetail` (post, `ReactionBar`, all comments, long-press delete, field above the keyboard) |
| `ui/wall/WallLinkCard.kt` | `WallLinkCard` (T-147): page = wide image over site/title; YouTube (not Shorts, `isWideVideo`) = 16:9 image + ▶ over title; reel = tall 128 dp thumbnail + ▶; no image = initial; tap → `ACTION_VIEW` (Instagram app opens reels); `linkified` (clickable URLs), `wallImage` (first GIF frame when "Remove animations" is on) |
| `ui/wall/WallLinks.kt` | `urlsIn`/`firstUrl` (same rule as the server's `wall_links.first_url`), `linkDomain`, `isWideVideoUrl`, `withoutUrl`, `isGif`, `readUpTo` (API 26) |
| `ui/wall/WallComments.kt` | Pure helpers: `withComments`/`withComment`/`withCommentReplaced`/`withoutComment` (optimistic), card preview |
| `ui/wall/WallReactions.kt` | `ReactionBar` (six emojis, counts, mine highlighted, who reacted), `ReactionSummary` (T-084) |
| `ui/wall/WallReactionNotifications.kt` | `WallNotificationChecker` (`@IntoSet` `NotificationChecker`), cursors per Immich user: "Tata reacted ❤️" (ADR 0018) and comments, one per post (`comments:` cursor, tag `wall-comments`, T-146); taps carry `EXTRA_OPEN_WALL_POST_ID` |
| `ui/wall/TodayPanel.kt` | Today overview panel at the top of the wall (events, ongoing trips, next big event); events' `kotlinx-datetime` dates become `java.time` here |
| `ui/wall/FamilyWallViewModel.kt` | ViewModel: wall stream, polling, new post, pin, `toggleReaction`, `openComments`/`addComment`/`deleteComment` (instant, then the server's answer; open post reloads comments when the count changes) |
| `ui/wall/WallRepository.kt` | Repository: server fetch & polling; photos compressed to JPEG, GIFs (by header) sent unchanged ≤10 MB (T-147) |
| `ui/wall/WallAssistantImpl.kt` | `WallAssistantProvider` for Gemini AppFunctions (T-074) |
| `ui/wall/WallApi.kt` | Server HTTP client: `/wall`, `/wall/{id}` (delete, pin), `/wall/{id}/reactions` (PUT/DELETE), `/wall/first-reactions`, `/wall/{id}/comments` (GET/POST/DELETE), `/wall/new-comments`, `/wall/places`, `/wall/{id}/place` (DELETE); `WALL_REACTIONS` |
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
- Depends on `:core:network` (`PicfortServerClient`, `PicfortServerException`); `coil-gif` (decoders registered in `:app`).
- **NEVER** depends directly on other feature modules (`:feature:events`, `:feature:shopping`, `:feature:family`).
- Consumes family members via `FamilyMemberProvider.allMembers` (bound in `:app` from `:feature:family`): the avatar row shows manual members too; they just have no posts.
- Consumes upcoming events for `TodayPanel` via `FamilyEventsProvider` interface (bound in `:app` from `:feature:events`).
- `todayPanel`: timed events first, then ongoing trips, then one-day events (birthdays before others).

## Verification

```bash
./gradlew :feature:wall:testDebugUnitTest
./gradlew :feature:wall:verifyPaparazziDebug
./gradlew :feature:wall:recordPaparazziDebug # on intentional UI changes
./scripts/maestro-smoke.sh maestro/wall-reactions.yaml   # device, test server: react, count, take back
./scripts/maestro-smoke.sh maestro/wall-comments.yaml    # device, test server: comment, card shows it, delete
./scripts/maestro-smoke.sh maestro/wall-links.yaml       # device, test server (needs internet): link → preview
./scripts/maestro-smoke.sh maestro/map-notes.yaml        # device, test server: place on a post → map, note on the map → Wall
```
