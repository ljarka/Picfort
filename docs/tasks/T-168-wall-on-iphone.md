# T-168 — The Wall on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`, `iosMain` in `:shared:wall`, `:shared:events`, `:shared:shopping`, `:core:ui`)
**Depends on:** T-166, T-167
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The iPhone app has a fourth tab, the Wall, first in the bar as on Android. A post with a photo goes both ways.

## Design

- **The same screen as on Android:** the feed, today panel, the frame's photo, writing, pinning and deleting posts,
  reactions, comments, link previews, filtering by person.
- **Photos** come from the camera or the photo library through iOS's own picker, which receipts already use; it moves to
  `:core:ui`. A photo is sent as a JPEG of at most 1920 px, as on Android. A GIF is sent as it is, up to 10 MB.
- **A chosen photo** waits as a file in the app's temporary folder; signing out and the next start delete it.
- **Moving GIFs:** Coil moves them only on Android, so `GifDecoder` in `:iosApp` reads the frames with Skia, which
  Compose already brings. It moves only while it is on the screen, and stands still with "Reduce Motion" on.
- **Events and Family:** an event in the today panel opens in Events, and going back returns to the Wall. "+" and "Edit" on
  a face open Family.
- **The app opens on the last tab**, the first time on the Wall, as on Android.

**Not on the iPhone**, and simply not shown: adding a place to a post and the family map (a post still shows its place),
Memories and the frame's settings, GIFs from the keyboard, notifications (they belong to their own ADR).

## Owner steps

About ten minutes on the iPhone, with the test account.

1. Post a photo from the camera and one from the library; look at both on Android. Post one from Android and look here.
2. Post a GIF from the library: it moves on both phones. Switch on Settings → Accessibility → Motion → "Reduce Motion":
   it stands still.
3. React and comment on both phones; scroll a long Wall quickly.
4. Airplane mode: try to post, see the message, and that the text and the photo are not lost.
5. VoiceOver: listen to a post, react, write a comment.

## Done when

- [x] In `iosTest`: a GIF's frames, moving and "Reduce Motion"; a photo as a JPEG and a GIF as it is; dates in English and Polish.
- [ ] Simulator, test server only, new `maestro/ios/wall.yaml`; the other flows in `maestro/ios/` still pass.
- [ ] A post with a photo from the simulator shows on the Android emulator, and one from the emulator shows here.
- [ ] Dark mode, `accessibility-large` text, Polish and American settings.
- [ ] The owner's steps on a real iPhone, with their answers written here.
- [ ] GitHub's `iphone.yml` green.
- [x] `iosApp/AGENTS.md`, `STATUS.md` and the roadmap updated.
