# Task queue

This directory stores one implementation brief per task (`T-xxx-*.md`).

## Source of truth

- **Current order, status and priorities:** [`../STATUS.md`](../STATUS.md)
- **Architecture decisions behind tasks:** [`../decisions/`](../decisions/)

## Conventions

- File naming: `T-<number>-<slug>.md`; get the number from `./scripts/next-task-id.sh` (the
  pre-commit hook rejects a number already in use)
- Status values: `draft`, `ready`, `in-progress`, `done`, `closed` (dropped without being built; the task says why)
- `ready` means an agent can implement the task without additional product decisions.

When a task is completed, update its status in `docs/STATUS.md` and keep the task file as the implementation record.
