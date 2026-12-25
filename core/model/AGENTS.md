# :core:model

Domain models shared across all features and core modules. Compiles for Android and iOS ([ADR 0028](../../docs/decisions/0028-iphone-shared-kotlin.md)).

## Source folders
- `commonMain` (both systems), only what School, Events and Shopping need: `FamilyMember`, `ImmichUser` and `FamilyProfile` (what it is merged from), `BirthDate`, `FamilyMemberProvider`,
  `SchoolMembership`, `AssistantProviders`, `ShoppingList`, `Receipt`, `Polling`, `FamilyEvent`,
  `FamilyEventsProvider`, `EventAlbum` (with `EventAlbumsProvider`). Dates are `kotlinx-datetime` (`api`). No `java.*` or `android.*` here.
- `androidMain`: everything else, plus `BirthDate.formatDisplay` (month names from `java.time`). Move a file to
  `commonMain` when a shared feature needs it.
- `androidHostTest`: unit tests.

## Scope
- Shared data models: `FamilyMember`, `BirthDate`, `ShoppingList`, `ShoppingItem`, `FamilyEvent`, `EventsSegment`.
- Cross-feature contracts: `FamilyMemberProvider`, `FamilyEventsProvider`, `FrameSender`, `ImmichUsersSync`, `SchoolMembership` (Family's "Goes to school" ↔ School, T-068),
  `DayPhotosProvider` (`DayPhoto`: photos taken on given days, from `:feature:timeline`, T-055),
  `SchoolAssistantProvider`, `ShoppingAssistantProvider`, `WallAssistantProvider` (`AssistantProviders.kt`, T-074),
  `JoinableServer` + `JoinServerConfig` (a feature's own server in the family invite and Settings → Servers; features bind `@IntoSet`, T-148),
  `NotificationChecker` + `NotificationPollTrigger` (shared 15-min background job; features bind `@IntoSet`; `runsLast` = slow work after the notifications),
  `CurrentLocation` (where the phone is now, from `:feature:map`) and `MapNotes` (Wall posts with a place, from `:feature:wall`, T-154),
  `MapPhotos` (my best photos with a location, from `:feature:timeline`, T-153),
  `LocationSharing` (send my position while the app is open, delete it on sign-out; from `:feature:map`, T-151).
- Shared coroutine helper: `pollEvery` for periodic refresh loops (fixed delay or start-to-start cadence).
- Zero UI presentation logic, zero network dependencies, zero database dependencies.
- Models MUST remain immutable (`val` properties, data classes).

## Verification
```bash
./gradlew :core:model:testDebugUnitTest
./gradlew :core:model:compileKotlinIosSimulatorArm64   # needs a Mac
```
