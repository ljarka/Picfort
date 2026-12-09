# T-146 — Family Wall: new post card with comments

**Status:** done (01946e4)  
**Component:** server (`picfort-server/wall.py`, `app.py`) + app (`:feature:wall`)  
**Origin:** The owner finds the current wall cards of little use, and they go unused: you can
only react with an emoji. The family wants to talk under a post. Visual reference:
[SocialPostCard (Ruixen UI)](https://21st.dev/@ruixen.ui/components/social-post-card), used for
its layout only: the card keeps `PicfortTheme` tokens. Follow-up: T-147 (links, memes, reels).

## Decisions (owner, 2026-12-09)

- Comments are **flat**: one list under a post, no replies.
- The post's author gets a **notification** for a comment, the same way as for reactions (ADR 0018).
- After a look at the first version (2026-12-09): **no Share**, a **lighter card** (no divider lines
  between content, buttons and comments), and comments in a **separate full-screen window**, not
  a bottom sheet.

## Design

### Server

- New table `comments (id INTEGER PK, post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE,
  author_id TEXT, author TEXT, text TEXT NOT NULL, created TEXT)`, created with
  `CREATE TABLE IF NOT EXISTS` at start-up, next to `reactions`. Deleting a post deletes its
  comments (and the deletion runs explicitly, in case `PRAGMA foreign_keys` is off).
- Text is trimmed and must be 1–1000 characters, otherwise 400.
- New endpoints, all with the caller taken from the Immich token, like reactions:
  - `GET /wall/<id>/comments` returns all comments, oldest first.
  - `POST /wall/<id>/comments {"text"}` returns 201 with the comment.
  - `DELETE /wall/<id>/comments/<cid>` returns 204. Only the comment's author or the post's
    author may delete; anyone else gets 403.
  - `GET /wall/new-comments?since=<ISO>` returns comments by others on the caller's posts made
    after `since`: `post_id`, post `text`/`has_photo`, `by`, `text`, `at`. It feeds the
    notification.
- `GET /wall` adds `comment_count` and `comments_preview` (the last 2 comments) to each post,
  so the feed needs no extra calls.
- Update `API.md` and the route docstring in `app.py`.

### App (`:feature:wall`)

- **Post card** (`FamilyWallScreen.kt`; move the card into its own file `WallPostCard.kt`):
  - Header: `MemberAvatar`, name, relative time ("2 godz. temu"), pin icon if pinned, and a ⋮
    menu with Pin and Delete for own posts. Those actions move there from where they are now.
  - Content: text, then the photo, as now.
  - Footer: two quiet pills, left-aligned, with no separators: React (or the reaction
    summary, opening the six emojis) and 💬 with the comment count.
  - Below the footer: the last 2 comments (avatar, name in bold, text in up to 2 lines), then
    "Zobacz wszystkie komentarze (N)" when N > 2.
- **Post detail** (`WallPostWindow.kt`, a full-screen window with a top bar and Back): the full
  post, all comments, and an input field with a Send button pinned above the keyboard.
  Long-press on your own comment, or on any comment under your own post, offers Delete.
  Tapping 💬 or "Zobacz wszystkie" opens it.
- `WallApi`/`WallRepository`/`FamilyWallViewModel`: `comments(postId)`, `addComment`,
  `deleteComment`. A new comment shows at once (optimistic), then the server's answer replaces
  it. On error it is removed and a snackbar says so.
- **Notifications:** `WallReactionNotifyWorker` also reads `/wall/new-comments`, using the same
  cursor per Immich user. Text: "Mama skomentowała: „…”" (first 80 characters). Several
  comments at once make one summary notification. Tapping opens the post detail.
- Texts in English, inline, like the rest of `:feature:wall` (it has no `strings.xml`); no
  `Locale.getDefault()` in composables.
- The single feed replaces the text carousel and the photo grid: every post is one card.

## Acceptance criteria

- [x] Server: pytest for create, list, preview in `/wall`, delete permissions (403), cascade
  on post delete, `new-comments` cursor, and text validation.
- [x] App: unit tests for the optimistic comment helpers (add, replace, roll back), delete
  permissions, parsing, and the notification text (`WallCommentsTest`). Paparazzi: card without comments, with 1 comment, with 5 comments, dark
  mode, and the detail sheet.
- [x] Maestro `maestro/wall-comments.yaml` (test server only): add a comment, see it on the
  card, delete it.
- [x] `./scripts/check-modular-boundaries.sh`, `ktlintCheck`, `testDebugUnitTest`,
  `verifyPaparazziDebug`, `lintDebug` green. `feature/wall/AGENTS.md` updated.
