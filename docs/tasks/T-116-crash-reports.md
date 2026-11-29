# T-116 — Crash reports on the server dashboard

**Status:** draft (becomes `ready` when the owner accepts [ADR 0021](../decisions/0021-crash-reports-to-own-server.md))  
**Component:** Android (`:app`, `:core:network`), Picfort server (`picfort-server/`), CI (`release.yml`)  
**Origin:** Owner request 2026-11-29, after the Clean up crash could only be read with `adb logcat`
and a rebuilt R8 mapping.

## Summary

Crashes and ANRs from every family phone reach the family's own Picfort server and show up on the
dashboard, grouped, without exception messages. Releases carry `mapping.txt` so traces can be read.

## Items

### 1. App: catch and keep (`:app`)
- `CrashRecorder` installed first in `Application.onCreate()`: wraps the previous default
  `UncaughtExceptionHandler`, writes one JSON file per crash to `filesDir/crashes/` (max 20 files,
  oldest dropped), then calls the previous handler so the system still shows/kills as usual.
- Report: `{"time", "app_version", "version_code", "android", "device", "kind": "crash", "thread",
  "frames": [...], "causes": [{"exception", "frames"}]}`. Exception **class names only, no
  messages** (ADR 0021). Frames as `class.method(File.kt:line)`, at most 60 per exception.
- Android 11+: on start, `ActivityManager.getHistoricalProcessExitReasons(packageName, 0, 5)`;
  `REASON_ANR` and `REASON_CRASH_NATIVE` newer than the last seen timestamp (SharedPreferences)
  become reports with `kind` `anr`/`native`. For ANR keep only the `"main"` thread's frames from
  `traceInputStream`; for native keep the signal line and `#NN pc` frames.

### 2. App: send (`:app` or `:core:network`)
- On start and in the existing periodic WorkManager cadence: pending files go to `POST /crashes`
  (`{"reports": [...]}`, ≤ 20 per call) with `PicfortServerClient`; a file is deleted after 2xx.
  No server configured, or 404 (older server): keep the files, try next time.
- Never blocks start-up; any failure is swallowed (logging only).

### 3. Server: store (`picfort-server/crashes.py`, `CrashStore(SqliteStore)`)
- Table `crash_reports` (id, received_at, user_id, kind, signature, app_version, version_code,
  android, device, report JSON). `signature` = exception class + first frame starting with
  `com.github.ljarka.picfort` (else the first frame), computed on the server.
- `POST /crashes`: family-feature auth (Immich token), validates shape and sizes (report ≤ 64 KB,
  ≤ 20 per call), rejects strings that look like messages (no free text field is accepted).
- Retention on insert: drop rows older than 90 days, keep the newest 500.
- Schema version 1 with `MIGRATIONS = {}`; added to `test_every_store_has_migrations_...`.

### 4. Dashboard
- `/dashboard/data` gains `"crashes": [{"signature", "kind", "count", "last_seen", "app_versions",
  "devices", "latest_frames"}]`, newest first, top 20 groups. The open `/dashboard` page renders
  a "Crashes" card from that JSON; it holds no data itself (same rule as today).

### 5. Readable traces
- `release.yml`: attach `app/build/outputs/mapping/release/mapping.txt` to the GitHub release as
  `picfort-<tag>-mapping.txt`.
- `scripts/retrace.sh <tag> <trace-file>`: downloads that asset with `gh release download` (cached
  in `build/mappings/`) and runs R8's retrace (from the Android SDK's `cmdline-tools` or the R8 jar
  Gradle already caches); falls back to a small Python line-number lookup if no retrace is found.

## Acceptance criteria

- [ ] Unit tests: `CrashRecorder` writes a report without messages and chains to the previous
      handler; the report builder keeps cause chains and caps frames; ANR trace parsing keeps
      only the main thread.
- [ ] Server tests: `POST /crashes` auth, validation, signature grouping, retention (90 days /
      500), `/dashboard/data` crash groups, the open page shows no crash data without the key.
- [ ] A forced crash on the **test** emulator (debug-only "Crash now" in developer settings, or
      `adb shell am crash`) appears on the test server's dashboard after the next start.
- [ ] A release has `picfort-<tag>-mapping.txt`; `scripts/retrace.sh` turns an obfuscated trace
      from that release into class/method/line names.
- [ ] `AGENTS.md` of `:app` and `picfort-server/API.md` updated; all checks in the Definition of
      Done green.
