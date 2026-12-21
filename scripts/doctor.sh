#!/usr/bin/env bash
# Easy Dev companion doctor: tells you exactly why Google sign-in or free models don't work.
#   scripts/doctor.sh http://HOST:PORT [--email you@x.com --password '...' | --key edz_...]
# Needs curl + jq. With --email/--password (or --key) it also counts the free models.
set -uo pipefail
URL="${1:-}"; [ -n "$URL" ] || { sed -n '2,4p' "$0"; exit 2; }; shift || true
EMAIL=""; PASS=""; KEY=""
while [ $# -gt 0 ]; do case "$1" in
  --email) EMAIL="${2:?}"; shift 2 ;; --password) PASS="${2:?}"; shift 2 ;; --key) KEY="${2:?}"; shift 2 ;;
  *) echo "Unknown option $1" >&2; exit 2 ;; esac; done
URL="${URL%/}"; URL="${URL%/v1}"; case "$URL" in http*) ;; *) URL="http://$URL" ;; esac
command -v jq >/dev/null || { echo "jq is required (Termux: pkg install jq)"; exit 1; }
ok(){ echo "  [OK]   $*"; }; bad(){ echo "  [FAIL] $*"; FAILS=$((FAILS+1)); }; warn(){ echo "  [WARN] $*"; }
FAILS=0
get(){ curl -sS -m 10 -H 'Accept: application/json' "$@"; }

echo "== 1. Server answers JSON"
h="$(get -w '\n%{content_type}' "$URL/health" 2>&1)" || { bad "cannot reach $URL ($h)"; exit 1; }
ctype="${h##*$'\n'}"; body="${h%$'\n'*}"
case "$ctype" in *json*) ;; *) bad "got '$ctype' instead of JSON: this is not the Easy Dev API (wrong address/port?)"; exit 1 ;; esac
[ "$(jq -r '.ok // .healthy // false' <<<"$body")" = "true" ] && ok "/health ok, version $(jq -r '.version // "?"' <<<"$body")" || bad "/health says not ok: $body"

echo "== 2. Google sign-in"
pub="$(get "$URL/config/public" 2>/dev/null)" || pub="{}"
gid="$(jq -r '.googleClientId // empty' <<<"$pub" 2>/dev/null)"
if [ -z "$gid" ]; then
  bad "GOOGLE_CLIENT_ID is not set on the server -> the Google button stays disabled."
  echo "         Fix: put GOOGLE_CLIENT_ID=<web client id> in the .env next to docker-compose.yml, then: docker compose up -d --force-recreate"
else
  ok "server has GOOGLE_CLIENT_ID=${gid:0:12}..."
  case "$gid" in *.apps.googleusercontent.com) ;; *) warn "client id does not end in .apps.googleusercontent.com (did you paste the secret or the Android client id?)" ;; esac
fi
case "$URL" in
  https://*) ok "HTTPS: the website Google button can work (add $URL to Authorized JavaScript origins)" ;;
  http://localhost*|http://127.*) ok "localhost: the website Google button works" ;;
  *) warn "plain HTTP on an IP/host: Google's web button will NOT work here (needs https + a domain). The Android app is not affected."
     echo "         Quick fix: cloudflared tunnel --url $URL   (gives a free https address)" ;;
esac

echo "== 3. Free models (Zen)"
[ "$(jq -r '.zenEnabled // true' <<<"$pub")" = "true" ] && ok "Zen enabled" || bad "ZEN_ENABLED=false on the server"
if [ -z "$KEY" ] && [ -n "$EMAIL" ]; then
  tok="$(get -X POST -H 'Content-Type: application/json' -d "$(jq -nc --arg e "$EMAIL" --arg p "$PASS" '{email:$e,password:$p}')" "$URL/auth/login" | jq -r '.accessToken // empty')"
  [ -n "$tok" ] || bad "login failed (wrong email/password, or account was made with Google only)"
  [ -n "$tok" ] && KEY="$tok"
fi
if [ -z "$KEY" ]; then warn "no --key/--email given: skipping the model check"
else
  m="$(get -H "Authorization: Bearer $KEY" "$URL/v1/models" 2>/dev/null)"
  n="$(jq -r '[.data[]?.id] | length' <<<"$m" 2>/dev/null || echo 0)"
  if [ "${n:-0}" -ge 1 ]; then ok "$n models: $(jq -r '[.data[].id] | join(", ")' <<<"$m" | cut -c1-120)"
  else bad "no models returned: $(jq -r '.message // .error // "?"' <<<"$m" 2>/dev/null)"
       echo "         Fix: add at least one free key to .env (GROQ_API_KEYS, GEMINI_API_KEYS, OPENROUTER_API_KEYS ...) and recreate the container."; fi
  r="$(get -m 40 -H "Authorization: Bearer $KEY" -H 'Content-Type: application/json' -d '{"model":"auto","messages":[{"role":"user","content":"say ok"}],"max_tokens":8}' "$URL/v1/chat/completions" 2>/dev/null)"
  if jq -e '.choices[0].message.content' <<<"$r" >/dev/null 2>&1; then ok "chat works: $(jq -r '.choices[0].message.content' <<<"$r" | head -c 60)"
  else bad "chat failed: $(jq -r '.message // .error // "?"' <<<"$r" 2>/dev/null | head -c 160)"; fi
fi
echo; [ "$FAILS" -eq 0 ] && echo "All good." || echo "$FAILS problem(s) above."
exit $((FAILS>0))
