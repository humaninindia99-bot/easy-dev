#!/usr/bin/env bash
# Easy Dev demo check: health, providers, local warm-up, one chat per alias.
# Usage: BASE=http://127.0.0.1:18099 bash scripts/demo-check.sh
# Registers a throwaway user (or set EMAIL/PASSWORD / TOKEN to reuse one).
set -u
BASE="${BASE:-http://127.0.0.1:18099}"
OLLAMA="${OLLAMA_BASE_URL:-http://127.0.0.1:11434}"
PASS=0; FAIL=0
row() { # name ok detail
  if [ "$2" = 1 ]; then printf '\033[32m✔ PASS\033[0m %-28s %s\n' "$1" "$3"; PASS=$((PASS+1));
  else printf '\033[31m✘ FAIL\033[0m %-28s %s\n' "$1" "$3"; FAIL=$((FAIL+1)); fi
}
jget() { python3 -c "import sys,json;d=json.load(sys.stdin);print(d.get('$1',''))" 2>/dev/null; }

HEALTH="$(curl -s -m 10 "$BASE/health")"
echo "$HEALTH" | grep -q '"ok":true' && row "health" 1 "$HEALTH" || row "health" 0 "$HEALTH"

PUB="$(curl -s -m 15 "$BASE/config/public")"
echo "providers/aliases: $PUB"
echo "$PUB" | grep -q 'easydev-local' && row "local alias advertised" 1 "" || row "local alias advertised" 0 "no easydev-local in /config/public"

# Local warm-up (direct Ollama, loopback only) so first chat is not a cold load.
WARM="$(curl -s -m 180 "$OLLAMA/api/chat" -H 'Content-Type: application/json' \
  -d '{"model":"qwen2.5:3b","stream":false,"messages":[{"role":"user","content":"hi"}],"options":{"num_predict":1}}' | jget model)"
[ -n "$WARM" ] && row "ollama warm-up" 1 "$WARM" || row "ollama warm-up" 0 "no response from $OLLAMA"

TOKEN="${TOKEN:-}"
if [ -z "$TOKEN" ]; then
  EMAIL="${EMAIL:-demo-check-$(date +%s)@example.com}"; PASSWORD="${PASSWORD:-demo-check-pass-123}"
  TOKEN="$(curl -s -m 15 -X POST "$BASE/auth/register" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" | jget accessToken)"
  [ -z "$TOKEN" ] && TOKEN="$(curl -s -m 15 -X POST "$BASE/auth/login" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" | jget accessToken)"
fi
[ -n "$TOKEN" ] && row "auth" 1 "token acquired" || { row "auth" 0 "register/login failed"; exit 1; }

MODELS="$(curl -s -m 15 "$BASE/v1/models" -H "Authorization: Bearer $TOKEN")"
for m in easydev-local easydev-local-code auto; do
  echo "$MODELS" | grep -q "\"$m\"" && row "models: $m" 1 "" || row "models: $m" 0 "missing"
done

chat() { # alias
  local alias="$1" out hdr body model hops reply
  out="$(curl -s -m 300 -D - -X POST "$BASE/v1/chat/completions" \
    -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
    -d "{\"model\":\"$alias\",\"max_tokens\":32,\"messages\":[{\"role\":\"user\",\"content\":\"Say hello in one short sentence.\"}]}")"
  hdr="$(printf '%s' "$out" | tr -d '\r' | grep -i '^x-easydev-' | tr '\n' ' ')"
  body="$(printf '%s' "$out" | sed -n '/^{/,$p')"
  reply="$(printf '%s' "$body" | python3 -c "import sys,json;print(json.load(sys.stdin)['choices'][0]['message']['content'][:90])" 2>/dev/null)"
  if [ -n "$reply" ]; then row "chat: $alias" 1 "$hdr| $reply"; else row "chat: $alias" 0 "$(printf '%s' "$body" | head -c 200)"; fi
}
for alias in easydev-local easydev-local-code auto easydev-free-fast; do chat "$alias"; done
# Vision alias only if advertised (text prompt; image path is app-side).
echo "$MODELS" | grep -q 'easydev-local-vision' && chat easydev-local-vision

echo "----"
echo "PASS=$PASS FAIL=$FAIL"
[ "$FAIL" = 0 ]
