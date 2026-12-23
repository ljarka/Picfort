# T-161 — Events on an iPhone, with tabs and faces

**Status:** ready
**Component:** iOS (`:iosApp`, `iosMain` in `:shared:events`), `:core:ui`
**Depends on:** T-160
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

The iPhone app has two tabs, Events and School, and shows the family with their names, colors and photos. An event added
on the iPhone shows on Android.

## Design

- **Tab bar:** Android's floating bar. Its drawing moves from `AppShell` to `:core:ui` and takes a list of tabs; Android
  passes its five, the iPhone Events and School, in Android's order. Each tab keeps its place when you switch, and the
  app opens on the last one used. This also fixes School's add button, which leaves room for a bar that wasn't there.
- **Events:** list with Upcoming and Past, the member filter, detail, form, delete. The form asks before dropping
  changes, also when swiped back. The address opens Apple Maps.
- **Members:** `IosFamily`, a `FamilyMemberProvider` in `:iosApp`, reading only:
  - people from Immich `GET /api/users`, custom names, photos, birthdays and manual members from Picfort `GET /family`;
  - the merge rules of `mergeFamilyUsers` (name, hidden, fallback colors, sorting) move to common code in `:core:model`
    or `:core:ui`, so a member has the same name and color on both systems. Its tests move along;
  - "my face" from Immich people (`GET /family/people`) as on Android;
  - without a connection: the last answer, saved on disk for this server and user.
- **Photos of members:** Coil with its Ktor network module. The Immich token goes only to the Immich and the Picfort
  address, the Picfort key only to Picfort, never to another host or after a redirect to one. Test this first.
- **School** gets the same provider, so its children have faces too.
- **Sign out** also deletes the saved family and Coil's cache.

**Not on the iPhone yet**, and simply not shown: reminders (they belong to the notifications ADR), birthday photos and
albums (photos stay on Android), gift ideas (they come with Shopping). An album linked on Android survives an edit on the
iPhone.

**No offline copy of events:** Android has none either. Without a server the tab says so and offers to try again.

## Owner steps

About ten minutes on the iPhone, on the home network, with the test account. The Mac installs the app and fills in the form.

1. Add an event with a date, a time and a person; look for it on Android or the emulator. Edit it, then delete it.
2. In School add a lesson with the keyboard and the time picker (left from T-158).
3. Airplane mode: open the app, look at both tabs.
4. VoiceOver: listen to one event, one lesson and the tab bar.

## Done when

- [ ] Simulator, test server only, new `maestro/ios/events.yaml`: add, edit, repeat, filter by member, delete, switch
  tabs, restart. `maestro/ios/school.yaml` and `school-offline.yaml` still pass.
- [ ] An event goes both ways between the simulator and the Android emulator within a minute; an album linked on Android is
  still there after an edit on the iPhone.
- [ ] Names, colors and hidden members are the same as on Android for the test family.
- [ ] Token and key: tests for the hosts they go to; none in logs or in Coil's cache folder.
- [ ] Dark mode, `accessibility-large` text, Polish and American settings, 12-hour clock.
- [ ] Android's tab bar looks the same: `:app`'s screenshots pass without re-recording.
- [ ] The owner's steps on a real iPhone, with their answers written here; T-158's open points closed.
- [ ] GitHub's `iphone.yml` green; `iosApp/AGENTS.md`, `STATUS.md` and the roadmap updated.
