# T-170 — Setup on an iPhone

**Status:** in-progress
**Component:** iOS (`:iosApp`)
**Depends on:** T-169
**Decisions:** [ADR 0026](../decisions/0026-join-invites.md), [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

Someone in the family signs in on an iPhone without help: they scan the QR code from an Android phone and type only
their own Immich email and password. The pilot's plain form is gone.

## Design

- **The same page as on Android** (T-058), with the same messages for mistakes. The Picfort server is required: without it
  the iPhone app has nothing to show, so there is no "Skip".
- **Two ways to the QR code**, as on Android: "Scan QR code to join the family" in the app, or the iPhone's Camera app, which
  opens the `picfort://join` link. A phone that is already set up says so and changes nothing.
- **The local network:** iOS asks at the first connection and that connection fails. The message says what to allow, and
  "Try again" uses the same code.
- **After signing out** both addresses are still filled in; the login and the key are gone.
- The invite's home address (for the backup) and the school server aren't used: the iPhone has neither feature.

**Not on the iPhone:** showing the QR code. It comes from Settings → Servers, which the iPhone doesn't have, and an iPhone
doesn't know the school server's address and key to pass on.

## Owner steps

About ten minutes on the iPhone, with the test account.

1. Delete the app and install it again. On Android: Settings → Servers → Show QR code. Scan it in the app, type the email
   and the password.
2. Watch what happens when iOS asks about the camera and about the local network. Is it clear what to do next?
3. Sign out, show a new QR code and scan it with the Camera app.
4. Sign out and type everything by hand, once with a wrong password and once with a wrong Picfort address.
5. VoiceOver: go through the page and the scanner's "Cancel".

## Done when

- [x] In `iosTest`: the calls and what they carry, mistakes, the QR code's server that doesn't answer, a Keychain that refuses.
- [ ] Simulator, test server only, new `maestro/ios/setup.yaml`; the other flows in `maestro/ios/` still pass.
- [ ] Dark mode, `accessibility-large` text, landscape.
- [ ] The owner's steps on a real iPhone, with their answers written here.
- [ ] GitHub's `iphone.yml` green.
- [x] `iosApp/AGENTS.md`, `STATUS.md` and the roadmap updated.
