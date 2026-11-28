# T-115 — No reused task numbers; no Android CI for docs-only pushes

**Status:** done (`173475d`)  
**Component:** `scripts/`, `.github/workflows/ci.yml`, `picfort-finish-task` skill  
**Origin:** review of the 2026-11-28 work

## Problem

- Two tasks got a number that was already taken on the same day: T-088 (the open dedup bug,
  now T-112) and T-098 (Memories-sensitive, renumbered to T-102 in `1fff0e9`). `T-088 done
  (b6a883d)` in history pointed at a different brief than the file with that number.
- Four README commits in 7 minutes each started the full ~10 min Android CI run (one cancelled).

## Changes

- `scripts/next-task-id.sh` prints the next free `T-xxx`; `--check` fails when two files in
  `docs/tasks/` share a number. The pre-commit hook runs `--check` when a commit adds or
  renames a task file (CI can't, since docs-only commits now skip it).
- `ci.yml` `paths-ignore` (push and pull request): `docs/**`, `specs/**`, root `*.md`,
  `picfort-server/API.md`. Module `AGENTS.md` changes still run CI, because
  `check-modular-boundaries.sh` enforces their length.
- `picfort-finish-task` skill and `docs/tasks/README.md` say where the number comes from.

## Verification

```bash
./scripts/next-task-id.sh          # next free ID
./scripts/next-task-id.sh --check  # exit 0, no duplicates
```
