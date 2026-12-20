#!/usr/bin/env bash
# Build (if needed) and run the companion server.
# Env: PORT (8080), JWT_SECRET, ENCRYPTION_KEY, DB_URL, APK_URL, TRUST_PROXY
set -euo pipefail
cd "$(dirname "$0")"
BIN="build/install/easydev-companion/bin/easydev-companion"
if [ ! -x "$BIN" ] || [ "${REBUILD:-0}" = "1" ]; then
  ./gradlew installDist --no-daemon -x test
fi
export PORT="${PORT:-8080}"
export DB_URL="${DB_URL:-jdbc:sqlite:data/companion.db}"
echo "companion on http://0.0.0.0:$PORT  (health: /health, website: /)"
exec "$BIN"
