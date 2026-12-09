# feature:wall — AGENTS.md

Family wall vertical slice: one feed of post cards, today panel (events/trips/birthdays), photo posting, reactions, comments, filtering.

## Scope & Files

| File | Purpose |
|---|---|
| `ui/wall/FamilyWallScreen.kt` | UI: `FamilyWallScreen`, `FamilyWallContent`, `WallFeed` (one `LazyColumn`: today panel, frame card, post cards; T-146), `FramePhotoCard` (`/frame/photo`, T-091; "Memories" button, T-096), `PhotoBackdrop` (T-106), photo viewer (reaction bar), compose sheet |
| `ui/wall/WallPostCard.kt` | `WallPostCard` (T-146): header + ⋮ (pin/delete own), text, inset photo, quiet React/Comment pills, last 2 comments; no divider lines; `CommentLine`, `PostMenu`, `relativeTime` |
| `ui/wall/WallPostWindow.kt` | `WallPostWindow`: full-screen comments window (Dialog, top bar Back), `WallPostDetail` (post, `ReactionBar`, all comments, long-press delete, field above the keyboard) |
| `ui/wall/WallComments.kt` | Pure helpers: `withComments`/`withComment`/`withCommentReplaced`/`withoutComment` (optimistic), card preview |
| `ui/wall/WallReactions.kt` | `ReactionBar` (six emojis, counts, mine highlighted, who reacted), `ReactionSummary` (T-084) |
| `ui/wall/WallReactionNotifications.kt` | `WallReactionNotifyWorker` (15 min) + scheduler, cursors per Immich user: "Tata reacted ❤️" (ADR 0018) and comments, one per post (`comments:` cursor, tag `wall-comments`, T-146); taps carry `EXTRA_OPEN_WALL_POST_ID` |
| `ui/wall/TodayPanel.kt` | Today overview panel at the top of the wall (events, ongoing trips, next big event) |
| `ui/wall/FamilyWallViewModel.kt` | ViewModel: wall stream, polling, new post, pin, `toggleReaction`, `openComments`/`addComment`/`deleteComment` (instant, then the server's answer; open post reloads comments when the count changes) |
| `ui/wall/WallRepository.kt` | Repository: server fetch & polling, optimistic updates |
| `ui/wall/WallAssistantImpl.kt` | `WallAssistantProvider` for Gemini AppFunctions (T-074) |
| `ui/wall/WallApi.kt` | Server HTTP client: `/wall`, `/wall/{id}` (delete, pin), `/wall/{id}/reactions` (PUT/DELETE), `/wall/first-reactions`, `/wall/{id}/comments` (GET/POST/DELETE), `/wall/new-comments`; `WALL_REACTIONS` |
| `test/…/WallScreenshotTest.kt` | Paparazzi: wall feed, post cards (0/1/5 comments), comments window (light, dark, empty, loading), frame card, reaction bar, filtered, today panels |

## Public Contract / Navigation Entry Points

- `FamilyWallScreen(openPostId, onPostOpened, onSettingsClick, onEditMember, onOpenFamily, onOpenEvent, onOpenEvents, onOpenFrame, onOpenMemories, onSetUpServer, topBarActions)`;
  `onOpenMemories` (T-096): the "Memories" button on the frame card, routed by `:app` to `MemoriesScreen`;
  `topBarActions`: icons from `:app` before Settings (the school journal's, ADR 0017), unknown here;
  `onOpenFamily` is the "+" circle at the end of the avatar row (opens Family settings);
  `openPostId` (T-146): `:app` passes a tapped notification's post, the Wall opens its comments.
- `WallReactionNotifyScheduler.start()`: called once from `PicfortApplication.onCreate`.

## Dependencies & Boundaries

- Depends on `:core:model` (`FamilyMember`, `FamilyMemberProvider`, `FamilyEventsProvider`).
- Depends on `:core:ui` (`PicfortTheme`, `MemberAvatar`, `MemberCarousel`, `SettingsAction`, `ServerRequiredContent`).
- Depends on `:core:network` (`PicfortServerClient`, `PicfortServerException`).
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
```
