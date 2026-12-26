# ADR 0029 — Installing Picfort on an iPhone: from the owner's Mac for now

**Status:** accepted (by the owner, 2026-12-26)  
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

## Decision

1. **For now: a free Apple ID and Xcode on the owner's Mac**, as in the pilot. No membership, no TestFlight.
2. **So the iPhone app is for the owner's own trials**, not yet for the family's daily use: seven days after an install it
   stops opening until it is installed again.
3. **When the family is to use it every day**, this decision comes back. TestFlight with internal testers was the proposal:
   no cable, updates over the internet, and GitHub can build and upload it next to the APK.

## Consequences

- No cost, and Apple gets nothing new from us.
- Every install needs the Mac and the iPhone. `iosApp/AGENTS.md` says how.
- Nothing may depend on the paid membership: no push through Apple ([ADR 0030](0030-iphone-notifications.md) needs none).
- No signing keys in GitHub; `iphone.yml` keeps building without a signature.

## Not chosen

- **TestFlight, now:** $99 a year for an app nobody but the owner has tried yet.
- **Ad hoc:** lasts longer than TestFlight, but every new iPhone means its id and a new signature.
- **Unlisted App Store app:** the reviewer needs a working Immich and Picfort server, and the app isn't finished.
- **Own website in the EU:** the conditions are made for companies.
