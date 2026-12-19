# T-149 — Readable crash traces on the dashboard

**Status:** done (59e0ba1)  
**Component:** server (`picfort-server/crash_retrace.py`, `crash_mappings.py`, `crashes.py`,
`dashboard_page.html`)  
**Origin:** A crash from a family phone (v0.9.77, the code scanner NPE fixed in `f64f9e6`) showed on
the dashboard as `mn8.<init>(r8-map-id-578d…:49)`. Copying the trace lost the exception and the
build, so finding the right `mapping.txt` meant checking the map id of every release. The same bug
from two releases also landed in two groups: R8 names classes differently in every build.
Decisions: [ADR 0021](../decisions/0021-crash-reports-to-own-server.md) §5.

## Decisions (owner, 2026-12-19)

- The **server** deobfuscates (not `scripts/retrace.sh` by hand): the dashboard shows the readable
  trace and groups by it.

## Design

- `crash_retrace.py`: pure R8 mapping reader (format 2.x), streaming, keeps only the classes the
  reports name (+ every class's source file). Inline stacks, line ranges, `rewriteFrame` (NPE on the
  top frame), `synthesized` frames, residual line-0 copies, `outline` / `outlineCallsite`.
  Checked against Android SDK `retrace` on 4 500 random frames of the v0.9.77 mapping: names and
  lines agree; ~6% differ only in edge cases (an extra `<clinit>` caller in ML Kit, frames on
  synthetic outline positions that never occur in real traces).
- `crash_mappings.py`: `MappingCache` downloads
  `…/releases/download/<tag>/picfort-<tag>-mapping.txt` (tag = report's `app_version`, `v*` only),
  checks `pg_map_id` against the frames' `r8-map-id-…`, keeps it gzipped (~7 MB instead of ~110 MB)
  in `CRASH_MAPPINGS_PATH` (`/data/crash_mappings`), newest 5. No release (404), another build or
  `CRASH_MAPPINGS_URL=` (off) → `no_mapping` for good; network errors → retried after 30 min.
  `CrashRetracer` thread: woken by `POST /crashes`, otherwise every 10 min.
- `crashes.db` v2: `retraced` (readable copy) and `retrace_status` (`pending`, `ok`, `plain` for
  debug builds, `no_mapping`). Old reports (status NULL) are retraced after the migration.
- Signatures drop the line number, so one bug is one group across releases.
- Dashboard: chip *decoded* / *still obfuscated*, trace with exception, `at` lines and
  `App <version> on <device>, <time>`, and a Copy button.

## Done when

- [x] `python -m unittest discover -s tests -t tests` green (new: `test_crash_retrace.py`,
  `test_crash_mappings.py`).
- [x] Real check: the v0.9.77 report decodes to `SetupScreenKt.SetupScreen$lambda$16$0(SetupScreen.kt:75)`
  with the mapping downloaded from GitHub (10 s first time, 0.2 s cached).
