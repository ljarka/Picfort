# shared:shopping — AGENTS.md

Shopping lists, receipts and spending as code for Android and iOS (T-162, [ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).
Used only by [`:feature:shopping`](../../feature/shopping/AGENTS.md), which has the Android parts, the screenshots and most
tests, and by the iPhone app, [`:iosApp`](../../iosApp/AGENTS.md).

## Scope & Files (package `…picfort.ui.shopping`)

| File | Purpose |
|---|---|
| `ShoppingApi.kt` | DTOs and `ShoppingBackend` over `PicfortServer`: `/lists`, `/receipts`, `/spending` |
| `ShoppingRepository.kt` | Polling, changes shown at once and sent in order, undo, `OfflineCopy`, receipts |
| `ShoppingModels.kt`, `SpendingModels.kt` | The screens' states, spending's pure helpers |
| `ShoppingViewModels.kt`, `SpendingViewModel.kt` | `open`: Android extends them for Hilt, the wishlist and reminders |
| `ShoppingListsContent.kt` | The lists as cards; `wishlist` is the place for Android's carousel |
| `ShoppingListDetailContent.kt` | One list with its receipts; `reminderBell` and `reminderRow` are the places for the reminder |
| `ReceiptSheet.kt`, `SpendingContent.kt` | A receipt's form and photo; the month's spending |
| `ReceiptReading.kt` | `ReceiptReader`: reading a photo on the phone, only on some Android phones |
| `ReceiptMoney.kt` | Totals typed and shown, always in minor units (`Long`) |
| `ShoppingFormats.kt` | Currency, dates and times: `java.text`/`java.time` on Android, Foundation on iOS |
| `reminders/ShoppingReminderTimes.kt`, `ShoppingReminderUi.kt` | Times to choose, labels, the text, which lists lose their reminder (pure); `ReminderSlots`: bell, row, sheet |
| `reminders/ShoppingReminderStore.kt` | This phone's reminders, one per list, as JSON; Android's format must stay |
| `reminders/PlannedListReminders.kt` | iPhone (T-173, ADR 0030): the text written ahead and again on each change of the list |
| `iosMain/…/reminders/IosListReminders.kt`, `ReminderListViewModel.kt` | iPhone: at most 16 planned notifications, "Snooze 1h" (works without the app open), the list's bell |
| `iosMain/…/ShoppingScreen.ios.kt` | iPhone (T-163): `ShoppingTab` (what is open, kept while another tab shows) and the screens' wiring |
| `iosMain/…/FileShoppingOfflineCopy.ios.kt` | iPhone: the active lists as `shopping_lists.json`, for one server and user, not in backups |
| `iosMain/…/ReceiptPhotos.ios.kt` | iPhone: receipts through the photo picker of `:core:ui` |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- A file here must not share its name with one in `:feature:shopping`: the package is the same, so both would
  compile to one class and the APK build fails.
- The repository is called from several threads on Android: its maps change only through `MutableStateFlow.update`.
- iOS shows a planned reminder without telling the app: one whose time has passed is dropped at the next change. A list
  the phone hasn't loaded keeps its text; only a successful refresh may say that a list is gone.
- Without a `ReceiptReader` nothing about reading shows; shop, date and total are typed.
- `addReceipt` takes what makes the JPEG (upright, at most 2400 px): each system has its own camera and picker.
- Depends only on `:core:model`, `:core:ui` and `:core:server`; Coil for receipt photos.

How lists, reminders and the wishlist behave is described in `:feature:shopping`.

## Verification

Tests of code that differs between the systems go to `commonTest`: they run on both.

```bash
./gradlew :shared:shopping:testDebugUnitTest :feature:shopping:testDebugUnitTest :feature:shopping:verifyPaparazziDebug
./gradlew :shared:shopping:iosSimulatorArm64Test   # needs a Mac with Xcode
```
