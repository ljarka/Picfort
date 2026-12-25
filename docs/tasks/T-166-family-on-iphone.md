# T-166 — Family on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`, `iosMain` in `:shared:family`, `:shared:school`, `:shared:events`)
**Depends on:** T-163, T-165
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

Members and their settings on the iPhone. A child added there shows in School on Android.

## Design

- **The same screen as on Android:** names, photos from Immich's people, birthdays, hiding, "Goes to school", adding and
  deleting people without an Immich account.
- **Three ways in**, as on Android: the gear (until the iPhone has Settings, its account window has a "Family settings"
  button), School's "+", and "Edit in Family settings" on a birthday, which opens that member. The messages that sent
  people to Android go away.
- **It covers the tabs**, and going back returns to what was open. Swiping from the edge goes back.
- **One family for the whole app:** `IosFamily` works over the shared `FamilyRepository`, so a change shows in every tab
  at once. Immich's people still come from the sync stream, and the last family is still kept on disk.
- **Faces:** `ImmichPeople` asks Immich with the token and never with the Picfort key. A picked face is sent as a
  256-pixel square, as on Android.

**Not on the iPhone:** a photo from the phone's own library. Android has none either.

## Owner steps

About five minutes on the iPhone, with the test account.

1. Add a child with a face and a birthday, switch on "Goes to school"; look for the child in School on Android.
2. Rename someone, choose another face, look at Events and School.
3. Airplane mode: try to save a change, see the message, and that nothing typed is lost.
4. VoiceOver: listen to the list and one member.

## Done when

- [ ] Simulator, test server only, new `maestro/ios/family.yaml`; `maestro/ios/school.yaml` and `events.yaml` still pass.
- [ ] A child added on the simulator shows in School on the Android emulator within a minute.
- [ ] Dark mode, `accessibility-large` text, Polish and American settings.
- [ ] The owner's steps on a real iPhone, with their answers written here.
- [ ] GitHub's `iphone.yml` green; `iosApp/AGENTS.md`, `STATUS.md` and the roadmap updated.
