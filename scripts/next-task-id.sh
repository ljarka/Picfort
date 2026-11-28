#!/usr/bin/env bash
# Prints the next free task ID (T-xxx) and fails if any ID is used by two task files (T-115).
# Usage: ./scripts/next-task-id.sh            -> T-116
#        ./scripts/next-task-id.sh --check    -> only the duplicate check (exit 1 on duplicates)
set -euo pipefail

cd "$(dirname "$0")/.."
TASKS_DIR="docs/tasks"

ids=$(find "$TASKS_DIR" -maxdepth 1 -name 'T-[0-9]*-*.md' -exec basename {} \; | sed -E 's/^T-([0-9]+)-.*/\1/' | sort -n)

dupes=$(printf '%s\n' "$ids" | uniq -d)
if [ -n "$dupes" ]; then
  echo "Task IDs used by more than one file in $TASKS_DIR:" >&2
  for d in $dupes; do
    find "$TASKS_DIR" -maxdepth 1 -name "T-$(printf '%03d' "$((10#$d))")-*.md" -exec echo "  {}" \; >&2
  done
  exit 1
fi

[ "${1:-}" = "--check" ] && exit 0

last=$(printf '%s\n' "$ids" | tail -n 1)
printf 'T-%03d\n' "$((10#${last:-0} + 1))"
