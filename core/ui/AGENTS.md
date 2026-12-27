# :core:ui

Design tokens, Theme, MemberAvatar, and reusable Compose components. Compiles for Android and iOS ([ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).

## Source folders
- `commonMain`: all the code, no `java.*` or `android.*`. The one difference between the systems is
  `wallpaperColorScheme` (Material You on Android 12+, none on iOS): `Theme.android.kt`, `Theme.ios.kt`.
- `androidMain/res`: drawables, for Android modules only (`R`). `androidHostTest`: unit tests; `commonTest`: those that run on both.
- Versions: Compose Multiplatform in common code; on Android the Compose BOM decides, as in every module.

## Scope
- Theme definitions: `PicfortTheme`, navy/sky/coral palette taken from the app icon (cream light, navy-night dark; all `surfaceContainer*` roles set), light & dark tokens (`com.github.ljarka.picfort.core.ui.theme`).
- Tab accents: `BrandAccent` (aperture blades: Coral, Amber, Mint, Sky, Periwinkle), `AccentTheme(accent)` recolors primary/selection roles (no-op with wallpaper colors); `BrandAccent.forKey(id)` gives items a stable blade (shopping list cards).
- Reusable UI elements: `MemberAvatar`, `initials()`, `avatarColor(name, fallbackIndex)` (Immich color names tuned to the aperture; members with no picked color — null or Immich default "primary" — get 5 distinct blades in id order, see `mergeFamilyUsers`) (`com.github.ljarka.picfort.core.ui.avatar`).
- `MemberCarousel` (avatar row, one selected, long-press "Edit", `dimmedIds` faded, optional last "+" circle via `onOpenFamily`, no caption, "Family settings" for TalkBack, T-068): Wall and Photos (T-052). Search (T-057): `selectedIds` (several), `onEditMember = null` (no menu), `state` (scrolls to a person picked under "All people", T-060).
- `mergeFamilyUsers` (`core.ui.family`, T-161): Immich users and the Picfort profiles → `FamilyUserUi` (name, photo, color, hidden), one rule for both systems; `visibleMembers`, `immichMembers`, `hiddenIds`.
- Floating tab bar: `FloatingTabBar(tabs, selected, onSelect)`, drawn by `:app` (five tabs) and `:iosApp` (four), and its size (height, margins, `Clearance`); tab roots lift their FAB with `Modifier.aboveFloatingTabBar()` (`com.github.ljarka.picfort.core.ui.component`).
- Photo-tinted background: `PhotoBackdrop(url)` (64 px decode for Android < 12, blurred photo + theme veil inside `Crossfade`, T-106/T-107/T-108), used by the Wall (frame photo) and the timeline (month's first Best photo) under `Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground)`.
- Justified photo rows: `justify(ratios, width, targetHeight, spacing)` (`core.ui.layout`), pure; used by the
  timeline and by birthday photos in Events.
- App logo: `R.drawable.icon` (flat house + aperture, same as the launcher icon); shown only on the init/login screen.
- `R.drawable.ic_photo_frame`: photo frame on a stand, the "Show on frame" action (T-118).
- `R.drawable.ic_location`: map pin for the location line under Videos feed cards (T-124).
- `NotificationPermission` (iOS only, `core.ui.notifications`): asks once, says after a no, opens the iPhone's Settings.
- `is24HourClock()` (iOS only): the iPhone's 12/24-hour setting.
- `pageViewModel`, `WhileVisible`, `SwipeBack` (iOS only, `core.ui.page`): what Android's navigation does for one open page.
- `rememberPhotoPicker` (iOS only, `core.ui.photo`): iOS's camera and photo picker; a photo as an upright JPEG, or a GIF as it is. Used for receipts and the Wall.
- `PicfortIcons` (`Cake`, `Repeat`, `Event`, `School`, `PhotoCamera`, `BarChart`, `ShoppingCart`, `Image`, `Location`, `PushPin`, `PhotoFrame`, `Favorite`, `ChatBubble`, `Forum`, `QrCodeScanner`): `ImageVector`s for shared code, which can't read Android's drawables (T-160).
- UI guidelines: Never hardcode hex color literals in feature screens; consume from `MaterialTheme.colorScheme`.

## Verification
```bash
./gradlew :core:ui:testDebugUnitTest
./gradlew :core:ui:compileKotlinIosSimulatorArm64   # needs a Mac
```
