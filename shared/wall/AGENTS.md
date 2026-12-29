# shared:wall — AGENTS.md

The Family Wall as code for Android and iOS (T-167, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).
Used only by [`:feature:wall`](../../feature/wall/AGENTS.md), which has the Android parts, the screenshots and the
Maestro flows, and by the iPhone app, [`:iosApp`](../../iosApp/AGENTS.md).

## Scope & Files (package `…picfort.ui.wall`)

| File | Purpose |
|---|---|
| `WallApi.kt` | DTOs and calls over `PicfortServer`: `/wall`, `/wall/{id}` (delete, pin), `/reactions`, `/comments`, `/place` (DELETE), `/wall/first-reactions`, `/wall/new-comments`; `WALL_REACTIONS` |
| `WallRepository.kt` | Fetching and polling; `WallPhotos` reads a chosen photo's address when the post is sent |
| `FamilyWallViewModel.kt` | `open`, Android extends it for Hilt: the stream, new post, pin, reactions and comments (instant, then the server's answer; an open post reloads comments when the count changes) |
| `FamilyWallContent.kt` | The screen: one `LazyColumn` with the today panel, `FramePhotoCard` (`/frame/photo`, T-091) and post cards (T-146) |
| `WallPostCard.kt`, `WallPostWindow.kt` | A post with its menu, pills and latest comment; the full-screen comments |
| `WallOverlays.kt` | `FramePhotoViewer`, `PhotoViewer` (T-110) |
| `ComposeSheet.kt`, `PostPlace.kt` | The form; `ComposePhoto` = the system's way to a photo; the post's place and what its chip says |
| `WallLinkCard.kt`, `WallLinks.kt` | Link previews (T-147) and pure helpers: `firstUrl` (same rule as the server's `wall_links.first_url`), `linkDomain`, `isGif` |
| `WallComments.kt`, `WallReactions.kt` | Pure helpers for optimistic changes; `ReactionBar`, `ReactionSummary` (T-084) |
| `WallNews.kt` | First reactions and comments on my posts as notifications: the questions, their cursors (`WallNewsCursor`), the texts; `WallNews` runs them on iOS (T-174, ADR 0018) |
| `TodayPanel.kt` | Timed events first, then ongoing trips, then one-day events (birthdays before others) |
| `WallSystem.kt` | What each system does itself: "2 hours ago", the panel's date, dialogs, whether a GIF moves |
| `iosMain/…/WallScreen.ios.kt` | iPhone (T-168): `WallTab` (kept while another tab shows) and the screen's wiring |
| `iosMain/…/IosWallNews.kt` | iPhone: the cursors in `NSUserDefaults` until sign-out, one notification per post. The Wall on the screen moves the cursors without a notification |
| `iosMain/…/WallPhotos.ios.kt` | iPhone: a chosen photo as a file in the temporary folder until sign-out or the next start; the picker of `:core:ui` |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- A file here must not share its name with one in `:feature:wall`: the package is the same, so both would
  compile to one class and the APK build fails.
- **Never log coordinates** (ADR 0027).
- A chosen photo is an address (`String`); its bytes are read only when the post is sent.
- `onAddPlace`, `onOpenPlace` and the frame viewer's actions are null where a system doesn't have them: no button then.
- Depends only on `:core:model`, `:core:ui` and `:core:server`; Coil for photos.

How the Wall behaves with the rest of the app is described in `:feature:wall`.

## Verification

Tests of code that differs between the systems go to `iosTest`; the others to `commonTest`, which runs on both.

```bash
./gradlew :shared:wall:testDebugUnitTest :feature:wall:testDebugUnitTest :feature:wall:verifyPaparazziDebug
./gradlew :shared:wall:iosSimulatorArm64Test   # needs a Mac with Xcode
```
