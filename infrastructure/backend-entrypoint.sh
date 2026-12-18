#!/bin/sh
# Start the EASY DEV backend, auto-detecting the FastAPI entrypoint layout.
# Preferred layout: backend/app/main.py exposing `app`.
# Also supported: backend/main.py exposing `app`.
# Override explicitly with EASYDEV_APP_MODULE=some.module:app if needed.
set -eu

HOST="${EASYDEV_HOST:-0.0.0.0}"
PORT="${EASYDEV_PORT:-8000}"

if [ -z "${EASYDEV_SECRET_KEY:-}" ]; then
  echo "WARNING: EASYDEV_SECRET_KEY is not set. Stored credentials will use" >&2
  echo "the development fallback key. Set a real key before any real use." >&2
fi

mkdir -p "$(dirname "${DATABASE_PATH:-/data/easydev.db}")"

if [ -n "${EASYDEV_APP_MODULE:-}" ]; then
  exec uvicorn "$EASYDEV_APP_MODULE" --app-dir backend --host "$HOST" --port "$PORT"
elif [ -f backend/app/main.py ]; then
  exec uvicorn app.main:app --app-dir backend --host "$HOST" --port "$PORT"
elif [ -f backend/main.py ]; then
  exec uvicorn main:app --app-dir backend --host "$HOST" --port "$PORT"
else
  echo "ERROR: no backend entrypoint found." >&2
  echo "Expected backend/app/main.py or backend/main.py exposing a FastAPI 'app'," >&2
  echo "or set EASYDEV_APP_MODULE=module:app." >&2
  exit 1
fi
