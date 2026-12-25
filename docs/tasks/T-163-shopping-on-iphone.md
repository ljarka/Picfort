# T-163 — Shopping on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`, `iosMain` in `:shared:shopping`)
**Depends on:** T-161, T-162
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The iPhone app has a third tab, Shopping, first in the bar as on Android. The lists open in a shop without a connection.

## Design

- **Lists:** cards, archived lists, new list; one list with everything Android has except the reminder.
- **Offline copy:** the active lists in a JSON file for this server and user, left out of backups, deleted on sign-out.
  Read only without a connection, with the time of the copy, as on Android.
- **Receipts:** a photo from the camera or the photo library, then shop, date and total typed by hand. The server takes no
  receipt without a photo. iOS shows its own picker, so only the camera asks for permission. The photo is made upright
  and at most 2400 px long before it is sent, like on Android.
- **Spending:** the same screen as on Android.
- **Navigation:** `ShoppingTab` keeps what is open while another tab shows; the tab bar shows only over the lists; swiping
  from the edge goes back.

**Not on the iPhone yet**, and simply not shown: reminders (they belong to the notifications ADR), reading a receipt on
the phone (ML Kit is Android only), gift ideas ([T-164](T-164-gift-ideas-on-iphone.md)).

## Owner steps

About ten minutes on the iPhone, with the test account.

1. Add a list and three items, check one; look for them on Android. Change one on Android and watch it arrive.
2. Add a receipt with the camera and one from the library, type shop and total, look at Spending.
3. Airplane mode: close the app, open it, open the list.
4. VoiceOver: listen to one list and one receipt.

## Done when

- [ ] Simulator, test server only, new `maestro/ios/shopping.yaml`: new list, add, check, undo a delete, archive, a receipt
  from the library, spending, restart; `maestro/ios/shopping-offline.yaml` with the server stopped.
- [ ] A change goes both ways between the simulator and the Android emulator within ten seconds on an open list.
- [ ] Tests: the offline copy is ignored for another server or user and gone after signing out; a sideways photo is sent upright.
- [ ] Dark mode, `accessibility-large` text, Polish and American settings.
- [ ] The owner's steps on a real iPhone, with their answers written here.
- [ ] GitHub's `iphone.yml` green; `iosApp/AGENTS.md`, `STATUS.md` and the roadmap updated.

## As built

- `pageViewModel`, `WhileVisible` and `SwipeBack` moved from Events to `:core:ui` (`iosMain`): both tabs use them.
- Where there is no camera (the simulator), "Take photo" opens the photo library.
- With the camera refused in Settings, the app says where to allow it instead of opening a black camera.
- Not run yet: the two Maestro flows, both phones side by side, dark mode and large text. They need the Mac.
