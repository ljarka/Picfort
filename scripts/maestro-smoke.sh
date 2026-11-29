#!/usr/bin/env bash
# Runs the Maestro device flows in maestro/ against the test account and the test server.
#
#   ./scripts/maestro-smoke.sh                     # all flows, first connected device
#   DEVICE=emulator-5556 ./scripts/maestro-smoke.sh
#   ./scripts/maestro-smoke.sh maestro/smoke.yaml  # one flow
#
# Needs: maestro (brew install mobile-dev-inc/tap/maestro), the debug app installed
# (./gradlew :app:installDebug), and the picfort_test server on :5051 (./scripts/test-server.sh).
# Credentials stay in ~/.config/picfort/test.env; Maestro reads MAESTRO_* from the environment,
# so nothing is passed on the command line.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${PICFORT_TEST_ENV:-$HOME/.config/picfort/test.env}"

[ -f "$ENV_FILE" ] || { echo "Missing $ENV_FILE (test account credentials)." >&2; exit 1; }
command -v maestro >/dev/null || { echo "maestro not found: brew install mobile-dev-inc/tap/maestro" >&2; exit 1; }

set -a; source "$ENV_FILE"; set +a

export MAESTRO_IMMICH_URL="$PICFORT_TEST_IMMICH_URL"
export MAESTRO_IMMICH_EMAIL="$PICFORT_TEST_IMMICH_EMAIL"
export MAESTRO_IMMICH_PASSWORD="$PICFORT_TEST_IMMICH_PASSWORD"
export MAESTRO_PICFORT_SERVER="http://$PICFORT_TEST_SERVER_ADDRESS"
# The same test server seen from this computer, for maestro/scripts/test-data.js.
export MAESTRO_PICFORT_SERVER_HOST="http://localhost:$PICFORT_TEST_SERVER_PORT"

# SKIP_SERVER_CHECK=1: for flows that need the server down (maestro/school-offline.yaml).
if [ -z "${SKIP_SERVER_CHECK:-}" ] && ! curl -s -m 3 -o /dev/null "http://localhost:$PICFORT_TEST_SERVER_PORT/"; then
  echo "Test server not reachable on :$PICFORT_TEST_SERVER_PORT. Start it: ./scripts/test-server.sh" >&2
  exit 1
fi

DEVICE_ARGS=()
[ -n "${DEVICE:-}" ] && DEVICE_ARGS=(--device "$DEVICE")

# School journal flows (tag school-journal) need the fake school-server on :5101, never the
# family's: python3 maestro/scripts/fake-school-server.py. Without it they are skipped.
EXTRA_ARGS=()
if ! curl -s -m 3 -o /dev/null "http://localhost:5101/_test/ping"; then
  if [ $# -eq 0 ]; then
    echo "Fake school-server not running on :5101: skipping the school-journal flows." >&2
    EXTRA_ARGS=(--exclude-tags school-journal)
  elif printf '%s\n' "$@" | grep -q 'school-journal'; then
    echo "Start the fake school-server first: python3 maestro/scripts/fake-school-server.py" >&2
    exit 1
  fi
fi

# Exact alarms are off after a clean install (Android 12+): reminders then come minutes late and
# events-reminders.yaml times out. Grant them on the device under test (survives clearState).
ADB_ARGS=()
[ -n "${DEVICE:-}" ] && ADB_ARGS=(-s "$DEVICE")
adb "${ADB_ARGS[@]+"${ADB_ARGS[@]}"}" shell appops set com.github.ljarka.picfort SCHEDULE_EXACT_ALARM allow 2>/dev/null || true

if [ $# -eq 0 ]; then set -- "$ROOT/maestro"; fi
exec maestro "${DEVICE_ARGS[@]+"${DEVICE_ARGS[@]}"}" test "${EXTRA_ARGS[@]+"${EXTRA_ARGS[@]}"}" "$@"
