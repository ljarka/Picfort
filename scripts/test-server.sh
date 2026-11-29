#!/usr/bin/env bash
# Builds the Picfort server from picfort-server/ and (re)creates the TEST server container that the
# Maestro flows use. Never touches the family's server (picfort_server on :5050).
#
#   ./scripts/test-server.sh           # rebuild image from the current source, recreate container
#   ./scripts/test-server.sh --status  # image age vs. last server commit, Immich key check
#
# Reads ~/.config/picfort/test.env (outside the repo):
#   PICFORT_TEST_IMMICH_API_KEY   Immich key for the server (asset.read/view/download, album.read)
#   PICFORT_TEST_SERVER_PORT      host port (5051)
# Optional overrides there or in the environment:
#   PICFORT_TEST_SERVER_IMMICH_URL  Immich as seen from the container (default host.docker.internal:2283)
#   PICFORT_TEST_DATA               data directory mounted at /data (default ~/picfort-test-data)
# The key goes to docker through the environment, never on the command line.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${PICFORT_TEST_ENV:-$HOME/.config/picfort/test.env}"
CONTAINER=picfort_test
IMAGE=picfort-server:test

[ -f "$ENV_FILE" ] || { echo "Missing $ENV_FILE (test account and server settings)." >&2; exit 1; }
command -v docker >/dev/null || { echo "docker not found." >&2; exit 1; }
set -a; source "$ENV_FILE"; set +a

PORT="${PICFORT_TEST_SERVER_PORT:?PICFORT_TEST_SERVER_PORT missing in $ENV_FILE}"
[ "$PORT" != 5050 ] || { echo "Port 5050 is the family's server. Use another port for tests." >&2; exit 1; }
IMMICH_URL_IN_CONTAINER="${PICFORT_TEST_SERVER_IMMICH_URL:-http://host.docker.internal:2283}"
DATA_DIR="${PICFORT_TEST_DATA:-$HOME/picfort-test-data}"
: "${PICFORT_TEST_IMMICH_API_KEY:?PICFORT_TEST_IMMICH_API_KEY missing in $ENV_FILE}"

# Same Immich, seen from this computer, to check the key before starting.
IMMICH_URL_ON_HOST="${IMMICH_URL_IN_CONTAINER/host.docker.internal/localhost}"
check_key() {
  local code
  code=$(curl -s -m 10 -o /dev/null -w '%{http_code}' \
    -H "x-api-key: $PICFORT_TEST_IMMICH_API_KEY" "$IMMICH_URL_ON_HOST/api/albums" || true)
  case "$code" in
    200) echo "Immich key: OK ($IMMICH_URL_ON_HOST)" ;;
    401) echo "Immich key: rejected (401). Create a new one and put it in $ENV_FILE." >&2; return 1 ;;
    403) echo "Immich key: lacks album.read (403)." >&2; return 1 ;;
    *) echo "Immich key: no answer from $IMMICH_URL_ON_HOST (HTTP $code)." >&2; return 1 ;;
  esac
}

if [ "${1:-}" = "--status" ]; then
  created=$(docker image inspect "$IMAGE" --format '{{.Created}}' 2>/dev/null || echo "none")
  echo "Image $IMAGE built: $created"
  echo "Last server commit: $(git -C "$ROOT" log -1 --format='%h %cI %s' -- picfort-server)"
  docker ps -a --filter "name=^${CONTAINER}$" --format 'Container: {{.Names}} {{.Status}} {{.Ports}}'
  check_key || true
  exit 0
fi

check_key

echo "Building $IMAGE from picfort-server/ …"
docker build -q -t "$IMAGE" "$ROOT/picfort-server" >/dev/null

mkdir -p "$DATA_DIR"
docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
IMMICH_URL="$IMMICH_URL_IN_CONTAINER" IMMICH_API_KEY="$PICFORT_TEST_IMMICH_API_KEY" \
  docker run -d --name "$CONTAINER" -p "$PORT:5000" \
    -e IMMICH_URL -e IMMICH_API_KEY \
    -v "$DATA_DIR:/data" "$IMAGE" >/dev/null

for _ in $(seq 1 30); do
  if curl -s -m 2 -o /dev/null "http://localhost:$PORT/"; then
    if docker logs "$CONTAINER" 2>&1 | grep -q "rejects IMMICH_API_KEY"; then
      echo "Server started, but it says Immich rejects the key:" >&2
      docker logs "$CONTAINER" 2>&1 | grep "rejects IMMICH_API_KEY" >&2
      exit 1
    fi
    echo "Test server up on :$PORT (from the emulator: 10.0.2.2:$PORT), data in $DATA_DIR."
    exit 0
  fi
  sleep 1
done
echo "Test server did not answer on :$PORT. Logs: docker logs $CONTAINER" >&2
exit 1
