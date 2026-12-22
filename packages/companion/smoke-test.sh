#!/usr/bin/env bash
# Smoke test against a running companion: /health, register, login, /me, save server.
# Usage: BASE_URL=http://127.0.0.1:8080 ./smoke-test.sh
set -euo pipefail
BASE="${BASE_URL:-http://127.0.0.1:8080}"
EMAIL="smoke-$(date +%s)-$RANDOM@example.com"
PASS="smoke-password-123"
json_field() { grep -o "\"$1\"[[:space:]]*:[[:space:]]*\"[^\"]*\"" | head -1 | sed 's/.*:[[:space:]]*"//;s/"$//'; }

echo "== GET /health"
HEALTH=$(curl -fsS -H 'Accept: application/json' "$BASE/health"); echo "$HEALTH"
echo "$HEALTH" | grep -q '"ok":true' || { echo "FAIL: health not ok"; exit 1; }
echo "$HEALTH" | grep -q '"status":"ok"' || { echo "FAIL: health status not ok"; exit 1; }
echo "$HEALTH" | grep -q '"db":{"ok":true' || { echo "FAIL: health db not ok"; exit 1; }

echo "== structured 404"
NOTFOUND=$(curl -sS -H 'Accept: application/json' "$BASE/definitely-not-a-route"); echo "$NOTFOUND"
echo "$NOTFOUND" | grep -q '"code":"not_found"' || { echo "FAIL: structured error missing"; exit 1; }
echo "$NOTFOUND" | grep -q '"requestId"' || { echo "FAIL: requestId missing"; exit 1; }

echo "== POST /auth/register ($EMAIL)"
REG=$(curl -fsS -X POST "$BASE/auth/register" -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASS\",\"name\":\"Smoke\"}"); echo "$REG" | cut -c1-200; echo
ACCESS=$(echo "$REG" | json_field accessToken); [ -n "$ACCESS" ] || { echo "FAIL: no accessToken"; exit 1; }

echo "== POST /auth/login"
LOGIN=$(curl -fsS -X POST "$BASE/auth/login" -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASS\"}")
ACCESS=$(echo "$LOGIN" | json_field accessToken); [ -n "$ACCESS" ] || { echo "FAIL: login"; exit 1; }

echo "== GET /me"
curl -fsS "$BASE/me" -H "Authorization: Bearer $ACCESS" -H 'Accept: application/json'; echo

echo "== POST /servers (save easydev server with token)"
SRV=$(curl -fsS -X POST "$BASE/servers" -H "Authorization: Bearer $ACCESS" \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d '{"name":"smoke-server","url":"http://127.0.0.1:4096","token":"smoke-token"}'); echo "$SRV"
echo "$SRV" | grep -q 'smoke-token' && { echo "FAIL: token leaked in response"; exit 1; }
echo "$SRV" | grep -q '"hasToken":true' || { echo "FAIL: hasToken"; exit 1; }

echo "== GET /servers"
curl -fsS "$BASE/servers" -H "Authorization: Bearer $ACCESS" -H 'Accept: application/json'; echo
echo "== Zen: /config/public, api key, /v1/models, usage, media"
curl -fsS "$BASE/config/public" -H 'Accept: application/json'; echo
KEYRESP=$(curl -fsS -X POST "$BASE/me/api-keys" -H "Authorization: Bearer $ACCESS" \
  -H 'Content-Type: application/json' -d '{"name":"smoke"}'); echo "$KEYRESP" | cut -c1-160; echo
APIKEY=$(echo "$KEYRESP" | json_field key); [ -n "$APIKEY" ] || { echo "FAIL: no zen api key"; exit 1; }
MODELS=$(curl -fsS "$BASE/v1/models" -H "Authorization: Bearer $APIKEY"); echo "$MODELS" | cut -c1-300; echo
echo "$MODELS" | grep -q '"object":"list"' || { echo "FAIL: /v1/models"; exit 1; }
curl -fsS "$BASE/me/usage" -H "Authorization: Bearer $ACCESS"; echo
printf 'smoke media text' > /tmp/smoke-media.txt
MEDIA=$(curl -fsS -X POST "$BASE/media/upload" -H "Authorization: Bearer $ACCESS" -F "file=@/tmp/smoke-media.txt")
echo "$MEDIA" | cut -c1-300; echo
echo "$MEDIA" | grep -q '"kind":"text"' || { echo "FAIL: media upload"; exit 1; }

echo "== Features / connect catalog / settings / chat sessions"
FEATURES=$(curl -fsS "$BASE/features" -H 'Accept: application/json'); echo "$FEATURES" | cut -c1-300; echo
echo "$FEATURES" | grep -q '"mcpServers"' || { echo "FAIL: /features"; exit 1; }
echo "$FEATURES" | grep -q 'ChatGPT Plus' || { echo "FAIL: subscription note"; exit 1; }
curl -fsS "$BASE/connect/catalog" -H 'Accept: application/json' | cut -c1-200; echo
curl -fsS "$BASE/me/settings" -H "Authorization: Bearer $ACCESS" | cut -c1-200; echo
SESS=$(curl -fsS -X POST "$BASE/chat/sessions" -H "Authorization: Bearer $ACCESS" \
  -H 'Content-Type: application/json' \
  -d '{"title":"smoke","messages":[{"role":"user","content":"hi"},{"role":"assistant","content":"hello"}]}')
echo "$SESS" | cut -c1-200; echo
echo "$SESS" | grep -q '"messageCount":2' || { echo "FAIL: chat session"; exit 1; }
curl -fsS "$BASE/me/providers/status" -H "Authorization: Bearer $ACCESS"; echo
echo "SMOKE OK"
