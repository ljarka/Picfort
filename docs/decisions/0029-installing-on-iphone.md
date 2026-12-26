# ADR 0029 — Installing Picfort on the family's iPhones: TestFlight

**Status:** proposed (waits for the owner)  
**Date:** 2026-12-26  
**Task:** [T-171](../tasks/T-171-iphone-installing-and-notifications-decisions.md)

## Context

On Android the family installs a signed APK from GitHub releases. An iPhone has no such way: every app is signed
through Apple. So far the app got onto one iPhone from Xcode, with a cable and a free Apple ID.

What is needed: a few iPhones in one family, updates without a cable or a Mac at hand, and the app must not stop opening
by surprise. Other families who host Picfort themselves are welcome but come second.

## Options

| Way | Cost | Who can install | How long it works | Work for the owner |
|---|---|---|---|---|
| **Free Apple ID, Xcode** | none | up to 3 registered devices | [7 days](https://developer.apple.com/support/compare-memberships) | a cable and a Mac, every week, for each iPhone |
| **TestFlight, internal testers** | [Apple Developer Program, $99 a year](https://expo.dev/blog/apple-developer-program-explained-free-vs-paid) | [up to 100 people](https://developer.apple.com/help/app-store-connect/test-a-beta-version/overview-of-testflight/) added to our App Store Connect account | 90 days for each build | invite each person once; a new build at least every 90 days |
| **TestFlight, external testers** | the same | up to 10,000, also other families | 90 days for each build | the same, and Apple reviews the first build |
| **Ad hoc file** | the same | [100 iPhones a year](https://developer.apple.com/help/account/devices/devices-overview), each registered by its id | [about a year](https://developer.apple.com/forums/thread/823069) | collect each iPhone's id, sign again for a new one, host the file |
| **App Store, unlisted** | the same | anyone with the link | no end | [App Review of a finished app](https://developer.apple.com/support/unlisted-app-distribution); betas are refused |
| **Own website or another store (EU)** | the same | anyone in the EU | no end | Apple's notarization; an own website also needs [proof of financial standing, or the like](https://developer.apple.com/support/apps-in-the-eu/) |

## Decision (proposed)

1. **The Apple Developer Program and TestFlight, with the family as internal testers.** Each person installs Apple's
   TestFlight app, accepts one invitation, and gets updates over the internet.
2. **GitHub builds and uploads it**, in the release workflow, next to the APK, on the same version tag. No Mac at home is
   needed. The signing keys are GitHub secrets, like the Android keystore.
3. **A build at least every 90 days.** When there was no release for so long, the upload is started by hand.
4. **Other families:** nothing for now. External testers or an unlisted App Store app can be added later on the same
   membership, without changing the app's identity.

## Consequences

- $99 a year (Apple shows the local price when joining). When it isn't renewed, new builds stop.
- Apple gets the app itself and the testers' names and email addresses. **No family data**: that stays between the phone
  and the family's own servers.
- Internal testers are users of our App Store Connect account. Each gets the smallest role that works.
- TestFlight is meant for testing: Apple can change its rules, and the 90 days need watching.
- The app signed by the new team is a different one for iOS than the one from the free Apple ID. Expect to delete the old
  one and sign in again.
- With a paid membership push through Apple becomes possible, but nothing here depends on it
  ([ADR 0030](0030-iphone-notifications.md)).

## Rejected

- **Staying with the free Apple ID:** good for the owner's own trials, not for a family: seven days and a cable.
- **Ad hoc:** lasts longer than TestFlight, but every new iPhone means its id and a new signature.
- **Unlisted App Store app, now:** the reviewer needs a working Immich and Picfort server, and the app isn't finished.
- **Own website in the EU:** the conditions are made for companies.

## Back out

Don't renew the membership. The code doesn't change: signing lives in the workflow and in `Local.xcconfig`.
