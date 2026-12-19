# ADR 0021 — Crash reports go to the family's own server, without messages

**Status:** accepted (2026-11-29)  
**Date:** 2026-11-29  
**Task:** [T-116](../tasks/T-116-crash-reports.md)

## Context

The app crashed during Clean up (fixed in 41971d8). The only way to see it was `adb logcat` on a
phone connected to the owner's computer, then rebuilding R8's `mapping.txt` from the release tag to
read the obfuscated trace. Crashes on other family members' phones are never seen. Picfort has no
cloud service in the path (ADR 0018: no Firebase), and the server dashboard (T-095) shows counts
only: no names, texts or photo descriptions.

## Decision

1. **The phone keeps the crash, the next start sends it.** A default uncaught-exception handler
   writes the report to a file (the dying process can't do network). On Android 11+ the next start
   also reads `ApplicationExitInfo` for ANRs and native crashes. Pending reports go to
   `POST /crashes` on the Picfort server, signed like every family feature. No library (ACRA was
   considered: more than this needs).
2. **No exception messages.** A report holds the exception classes and stack frames (class,
   method, file, line) of the whole cause chain, plus app version, version code, Android version,
   device model and time. Messages are dropped: they can carry file names, URLs or user data.
   ANR traces from `ApplicationExitInfo` are cut to the main thread's frames.
3. **Grouped and bounded on the server.** Reports are grouped by a signature (exception class +
   first frame in `com.github.ljarka.picfort`). The store keeps the last 500 reports and 90 days.
4. **Seen only behind the server key.** The dashboard page shows crash groups from
   `/dashboard/data` (guarded by `PICFORT_API_KEY`), never on the open page itself.
5. **Readable traces.** The release workflow attaches `mapping.txt` to every GitHub release;
   `scripts/retrace.sh <version> <file>` deobfuscates a trace with it. Since T-149 the server does
   this itself: it downloads the mapping of the report's release (checked against the frames'
   `r8-map-id`), keeps the newest few gzipped in `/data/crash_mappings`, and the dashboard shows and
   groups the readable trace. Signatures leave out the line number, so a bug stays one group across
   releases. `CRASH_MAPPINGS_URL=` turns the downloads off.

## Consequences

- Crashes from every family phone show up on the dashboard within one app start.
- A trace without its message is sometimes harder to read; the frames and cause chain usually
  suffice, and the owner can still use `adb logcat` for one case.
- Releases grow by one asset (`mapping.txt`, a few MB). The mapping reveals class names only, and
  the repository is public anyway.
- Rejected: Firebase Crashlytics (Google account, data leaves the family's server), Sentry
  self-hosted (a heavy extra service for one family), keeping messages (privacy).
