# T-159 — iPhone code on `main`, checked by CI

**Status:** in-progress
**Component:** CI (`.github/workflows/ci.yml`), git
**Depends on:** T-158
**Decisions:** [ADR 0028](../decisions/0028-iphone-shared-kotlin.md)

## Goal

`kmp-pilot` is on `main`, and a change that breaks the iPhone app goes red.

## Design

- **New job `iphone` in `ci.yml`**, next to `android`, on GitHub's Mac with Xcode 27: `runs-on: xcode-27`
  ([available since October 2026](https://github.blog/changelog/2026-10-16-xcode-27-runner-image-generally-available/)).
  Not `xcode-27-xlarge`: that is a paid, larger machine.
  1. Checkout, JDK 21, Gradle with the same download retry as in `android`; cache `~/.konan` (Kotlin's iOS compiler).
  2. `./gradlew iosSimulatorArm64Test`: compiles and tests every module shared with iOS, new ones too.
  3. The app for the simulator, unsigned: `xcodebuild -project iosApp/Picfort.xcodeproj -scheme Picfort
     -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build`.
- **Not in CI:** Maestro (it needs the test server) and a signed app. `release.yml` stays as it is: Android only.
- **Linux:** the jobs that build Android have never seen `:iosApp`. Kotlin can make an iPhone app only on a Mac, so
  there Gradle has to skip those tasks, not fail.
- **Size guard:** the branch changes 153 files in 15 modules (limits: 60 and 6), most of them moved. On a pull request
  the guard stops the `android` job before its tests. It needs `ALLOW_LARGE_AGENT_DIFF=1` for this one pull
  request, and the owner's yes first; the exception must not stay in `ci.yml`.

## Steps

1. Add the job on `kmp-pilot`, push the branch and open a draft pull request: both systems are checked before
   anything reaches `main`.
2. Break the iOS code on purpose in one commit, see the job go red, and drop that commit.
3. Merge after the owner's yes.

## Owner steps

- Say yes to pushing `kmp-pilot` and to the size guard's exception, then to the merge.

## Done when

- [ ] The `iphone` job is green on the pull request, and was red for the broken commit.
- [ ] The `android` job is green on Linux with `:iosApp` in the project.
- [ ] `kmp-pilot` is on `main`, without the exception for the size guard.
- [ ] `specs/tech-stack.md` (quality gates) and `iosApp/AGENTS.md` ("CI doesn't build it") say what CI checks now.
