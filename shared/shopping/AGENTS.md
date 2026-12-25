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
| `ShoppingListDetailContent.kt` | One list with its receipts; `reminderBell` and `reminderRow` are the places for Android's reminder |
| `ReceiptSheet.kt`, `SpendingContent.kt` | A receipt's form and photo; the month's spending |
| `ReceiptReading.kt` | `ReceiptReader`: reading a photo on the phone, only on some Android phones |
| `ReceiptMoney.kt` | Totals typed and shown, always in minor units (`Long`) |
| `ShoppingFormats.kt` | Currency, dates and times: `java.text`/`java.time` on Android, Foundation on iOS |
| `iosMain/…/ShoppingScreen.ios.kt` | iPhone (T-163): `ShoppingTab` (what is open, kept while another tab shows) and the screens' wiring |
| `iosMain/…/FileShoppingOfflineCopy.ios.kt` | iPhone: the active lists as `shopping_lists.json`, for one server and user, not in backups |
| `iosMain/…/ReceiptPhotos.ios.kt` | iPhone: iOS's camera and photo picker, and the upright JPEG |

## Rules for this module

- Common code has no `java.*`, `android.*`, Hilt or OkHttp. Dates are `kotlinx-datetime`, `Locale` is Compose's.
- A file here must not share its name with one in `:feature:shopping`: the package is the same, so both would
  compile to one class and the APK build fails.
- The repository is called from several threads on Android: its maps change only through `MutableStateFlow.update`.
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
