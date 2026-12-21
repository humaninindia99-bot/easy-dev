# Easy Dev Companion

Kotlin + Ktor server that gives Easy Dev accounts and a safe way to reach
your `easydev` server from the mobile app / browser **without exposing the
easydev port (4096) to the internet**:

- Register / login (bcrypt passwords), JWT access tokens (15 min) +
  rotating, revocable refresh tokens (30 days, stored hashed) with
  **reuse detection**: presenting an already-rotated refresh token revokes
  the whole session family (one login/device). Sessions are listable and
  revocable (`/me/sessions`, `/auth/logout-all`), and security events land
  in a per-user audit log (`/me/audit`).
- Save your easydev servers (`name`, `url`, `token`); tokens are encrypted
  at rest with AES-256-GCM and are **never returned** by the API.
- Proxy mode: `ANY /proxy/{serverId}/...` forwards to that easydev server
  with `Authorization: Bearer <stored token>`, streaming responses chunk by
  chunk with flush (SSE `/event`, `/terminal/exec` keep flowing), SSE
  heartbeat comments on idle streams, upstream cancellation when the client
  disconnects, and retry-with-backoff for idempotent GET/HEAD calls
  (connect failures and upstream 502/503/504). Connect/socket/request
  timeouts are enforced separately so dead upstreams fail fast while long
  model calls and streams are not cut off.
- Website (FA/EN, RTL, dark green) served by Ktor at `/`: landing,
  register/login (+ Google button when configured), dashboard for
  servers/tokens, Connect AI, Zen API keys, usage/quotas, web chat with
  file upload, admin page, privacy/docs, APK download (`/download/apk`).
  JSON API docs at `/api/docs`.
- **Easy Dev Zen gateway**: OpenAI-compatible `POST /v1/chat/completions`
  (SSE streaming, tool-calling passthrough), `GET /v1/models` (aliases with
  badges/capabilities) and `POST /v1/audio/transcriptions`, authenticated by
  JWT or a personal API key (`edz_…`, hashed at rest, shown once). Provider
  pool from env (Groq, Gemini, OpenRouter, Cloudflare, Mistral, Cerebras,
  GitHub Models, Ollama, plus Packet/Coarena DeepSeek as code/fast fallback
  when their keys are set): multi-key round-robin, health state, 429
  cooldown, fallback across providers/models. Aliases
  `easydev-free-fast/code/vision/reasoning` + `auto` map to real models and
  are only listed when a provider is configured. Per-user quotas
  (requests/minute, tokens/day), `ZEN_ENABLED` kill switch, usage records
  (`GET /me/usage`).
- **Connect AI**: per-user provider keys, AES-GCM encrypted, masked in the
  API, validated with a cheap `GET /models` test call
  (`connected`/`error` status). OpenRouter OAuth PKCE and Ollama detection
  included. A connected key is used by Zen before the free pool.
- **Google sign-in**: `POST /auth/google` verifies the ID token against
  Google JWKS (RS256, issuer, audience=`GOOGLE_CLIENT_ID`, expiry, verified
  email) and creates/links the account. Unset client id -> honest `501`.
  Plus `POST /auth/logout-everywhere` and `DELETE /me` (account deletion).
- **Media pipeline**: `POST /media/upload` (auth, size limit, magic-byte
  MIME sniffing, retention cleanup). Images go to the Zen vision model,
  audio to Groq Whisper, video gets ffmpeg frames + transcript, PDFs get
  text extraction (`pdftotext`, built-in fallback, OCR when
  tesseract+pdftoppm exist). Missing pieces are reported as warnings, never
  faked. Returns extracted-context JSON ready to paste into a chat.
- **Admin**: emails in `ADMIN_EMAILS` get provider health, usage, quotas
  and user ban/unban (`/admin/*`).
- Hardening: bounded HikariCP connection pool over SQLite/WAL, per-IP **and**
  per-user sliding-window rate limiting (auth 20/min/IP, general 600/min/IP,
  1200/min/user), request timeouts, body-size caps, structured errors
  (`{error, code, message, requestId}` + `X-Request-Id` header, `error`
  kept for older clients), deep `/health` (db + upstream easydev probe,
  version, uptime; `/health/ready` for readiness), `/metrics` (JSON or
  Prometheus; localhost or `METRICS_TOKEN`), CORS, security headers
  (CSP, nosniff, frame deny, …), input validation, graceful shutdown that
  drains in-flight requests on SIGTERM.

## Run

```bash
./run.sh                      # builds with Gradle, then runs on :8080
# or
docker compose up -d --build  # data in the companion-data volume
BASE_URL=http://127.0.0.1:8080 ./smoke-test.sh
```

Requires JDK 17+ for `./run.sh` (Gradle wrapper downloads Gradle 8.2.1).

## Environment

| Var | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `JWT_SECRET` | auto-generated | HMAC secret for access tokens |
| `ENCRYPTION_KEY` | auto-generated | AES-GCM key for server tokens (base64 32 bytes, or any passphrase) |
| `DB_URL` | `jdbc:sqlite:data/companion.db` | SQLite location (`jdbc:sqlite:/path` or plain path) |
| `APK_URL` | GitHub releases page | target of `/download/apk` |
| `TRUST_PROXY` | unset | `true` behind Caddy/nginx so rate limiting uses `X-Forwarded-For` |
| `DEFAULT_EASYDEV_URL` / `DEFAULT_EASYDEV_TOKEN` | unset | hosted easydev server seeded for new users; also the upstream probed by deep `/health` |
| `METRICS_TOKEN` | unset | token for `/metrics` (`X-Metrics-Token` header). **Set this in production**, especially behind a proxy where loopback checks don't apply |
| `DB_POOL_SIZE` | `8` | HikariCP pool size |
| `REQUEST_TIMEOUT_MS` | `30000` | overall timeout for non-proxy API requests |
| `AUTH_RATE_LIMIT_PER_MINUTE` | `20` | auth endpoints, per IP |
| `GENERAL_RATE_LIMIT_PER_MINUTE` | `600` | all endpoints, per IP |
| `USER_RATE_LIMIT_PER_MINUTE` | `1200` | authenticated traffic, per user |
| `REFRESH_REUSE_LEEWAY_MS` | `0` | grace window after rotation before old-token reuse counts as theft (0 = strict) |
| `SSE_HEARTBEAT_MS` | `15000` | SSE heartbeat interval on idle proxied streams |
| `UPSTREAM_RETRY_ATTEMPTS` | `3` | attempts for idempotent GET/HEAD proxy + health calls |
| `ZEN_ENABLED` | `true` | kill switch for the Zen gateway (`false` -> `/v1/*` 503) |
| `ZEN_QUOTA_REQUESTS_PER_MINUTE` | `20` | per-user Zen quota |
| `ZEN_QUOTA_TOKENS_PER_DAY` | `200000` | per-user Zen quota (UTC day) |
| `GROQ_API_KEYS` / `GEMINI_API_KEYS` / `OPENROUTER_API_KEYS` / `MISTRAL_API_KEYS` / `CEREBRAS_API_KEYS` | unset | comma-separated provider keys for the Zen pool (singular `*_API_KEY` also works) |
| `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID` | unset | Cloudflare Workers AI pool entry |
| `GITHUB_MODELS_TOKEN` | unset | GitHub Models pool entry |
| `OLLAMA_BASE_URL` | unset | e.g. `http://127.0.0.1:11434` (local Ollama pool entry) |
| `PACKET_API_KEY` / `COARENA_API_KEY` | unset | DeepSeek code/fast fallback entries; override endpoint/model with `PACKET_BASE_URL`, `PACKET_MODEL_CODE`, … |
| `<PROVIDER>_BASE_URL`, `<PROVIDER>_MODEL_FAST/CODE/VISION/REASONING` | unset | per-provider endpoint/model overrides |
| `GOOGLE_CLIENT_ID` | unset | enables Google sign-in + website button |
| `ADMIN_EMAILS` | unset | comma-separated admin emails |
| `PUBLIC_BASE_URL` | unset | public origin for OAuth callbacks |
| `TEST_MODE` | unset | `true` shows the test-mode banner on the website |
| `MEDIA_MAX_BYTES` / `MEDIA_RETENTION_HOURS` / `MEDIA_DIR` | 25MB / 72 / `<db dir>/media` | media upload limits + cleanup |

Missing `JWT_SECRET` / `ENCRYPTION_KEY` are generated on first run and
persisted to `secrets.properties` next to the database (owner-only).
**Back up the database and `secrets.properties` together** — without the
encryption key, saved server tokens cannot be decrypted; changing
`JWT_SECRET` logs everyone out.

## API

```
GET  /health                     deep health { ok, status, version, uptimeSeconds, db, upstream }
                                 (?deep=1 -> 503 when degraded; /health/ready = readiness probe)
GET  /metrics                    counters/latency/db-pool (localhost or X-Metrics-Token; ?format=prometheus)
POST /auth/register              { email, password, name? } -> { user, accessToken, refreshToken, expiresIn }
POST /auth/login                 { email, password } -> tokens
POST /auth/refresh               { refreshToken } -> rotated tokens (reuse of an old token revokes the session)
POST /auth/logout                { refreshToken } -> { ok }
POST /auth/logout-all            revoke all my sessions (Bearer)
GET  /me                         Bearer access token
GET  /me/audit                   my audit log ?limit&offset (Bearer)
GET  /me/sessions                my active sessions (Bearer)
DELETE /me/sessions/{id}         revoke one session (Bearer)
GET  /servers                    list mine (token never included, hasToken flag only)
POST /servers                    { name, url, token? }
GET  /servers/{id}
PUT  /servers/{id}               { name, url, token }  token: null=keep, ""=clear, value=replace
DELETE /servers/{id}
ANY  /proxy/{serverId}/...       forward to that easydev server with its stored token
GET  /config/public              { googleClientId, zenEnabled, testMode, zenAliases, quotas }
POST /auth/google                { idToken } -> tokens (501 if GOOGLE_CLIENT_ID unset)
POST /auth/logout-everywhere     revoke all sessions (Bearer)
DELETE /me                       delete account + data (Bearer)
GET  /v1/models                  Zen aliases + real models, badges/capabilities (JWT or edz_ key)
POST /v1/chat/completions        OpenAI-compatible chat (stream SSE, tools, fallback, quotas)
POST /v1/audio/transcriptions    multipart transcription (Groq Whisper / Mistral)
POST|GET|DELETE /me/api-keys     personal Zen API keys (shown once)
GET  /me/usage                   usage today + quotas + recent records
GET  /me/providers/catalog       Connect AI catalog
GET|POST|PUT|DELETE /me/providers  own provider keys (encrypted, masked, validated)
POST /me/providers/{id}/test     re-validate a connected provider
POST /me/providers/ollama/detect probe local Ollama -> { found, baseUrl, models }
POST /me/providers/openrouter/oauth/start  -> { authUrl } (PKCE; callback stores the key)
POST /media/upload               multipart/raw file -> extracted context JSON
GET  /admin/overview             provider health, usage, quotas (admin)
GET  /admin/users                user list (admin)
POST /admin/users/{id}/ban       { banned } (admin)
```

Zen example:

```bash
curl $COMPANION/v1/chat/completions \
  -H "Authorization: Bearer edz_…" -H "content-type: application/json" \
  -d '{"model":"easydev-free-code","stream":true,
       "messages":[{"role":"user","content":"write a haiku about Kotlin"}]}'
```

Errors are structured: `{ "error": "...", "code": "rate_limited",
"message": "...", "requestId": "..." }` with a matching `X-Request-Id`
response header (send your own `X-Request-Id` to correlate). `code` is the
stable machine-readable identifier; `error` keeps the human message for
older clients.

Clients must send `Accept: application/json` and check the response
`Content-Type` before parsing; HTML back means the address is a web page,
not an API ("This address is not an Easy Dev API (got HTML). Check the URL
and port."). Test connectivity with `GET /health` before login/connect.

## Connecting an easydev server

On the machine that runs Easy Dev:

```bash
EASYDEV_SERVER_PASSWORD=secret easydev serve --hostname 0.0.0.0 --port 4096
```

Then save it in the dashboard: URL `http://<that-machine>:4096`, token =
the server password. In the mobile app use the proxy address shown in the
dashboard (`https://your-companion/proxy/<id>`) with your companion access
token, or connect directly — see `docs/mobile-connect.md` in the repo root.

The companion must be able to reach the easydev server. If easydev runs on
your home PC and the companion on a VPS, the companion cannot dial into
your LAN: run the companion on the same machine/LAN, or join both to a
Tailscale/WireGuard network and use the VPN address as the server URL.

## Firewall guide

Only the companion port needs to be reachable; keep easydev's 4096 closed
to the internet (the proxy reaches it locally / over VPN).

```bash
# Companion on a VPS, direct (prefer Caddy HTTPS in front, see Caddyfile):
sudo ufw allow 8080/tcp
# With Caddy (recommended): expose 80/443 only, companion stays on localhost
sudo ufw allow 80/tcp && sudo ufw allow 443/tcp
sudo ufw deny 4096/tcp        # easydev: never public
```

- Cloud VPS: mirror the same rules in the provider security group.
- Home router: forward only the companion/Caddy port to the host; do **not**
  forward 4096. CGNAT connections cannot receive port forwards at all —
  use Tailscale or host the companion on a VPS that can reach your machine
  over VPN.
- Put HTTPS in front for anything beyond localhost (tokens travel in
  headers): use the included `Caddyfile`, set `TRUST_PROXY=true`, and bind
  the companion to localhost via your compose/port mapping
  (`127.0.0.1:8080:8080`).

## Development

```bash
./gradlew test          # unit + API tests (auth, AES-GCM, JWT, proxy)
./gradlew installDist   # build/install/easydev-companion/bin/easydev-companion
```

CI: `.github/workflows/companion.yml` builds, tests, smoke-tests the built
server, and uploads the distribution as the `easydev-companion` artifact.

## Google sign-in setup (website + Android)

Google sign-in only proves who the user is (email). It does **not** give access to
their ChatGPT/Claude/Gemini accounts; connect those in *Connect AI* with an API key
(for Gemini a free key from aistudio.google.com works) or OpenRouter OAuth.

1. Google Cloud Console > APIs & Services > **OAuth consent screen**: External. While the
   app is in *Testing*, only listed test users can sign in (add your Gmail).
2. Credentials > Create OAuth client ID > **Web application**. Add your https address under
   *Authorized JavaScript origins* (the website button needs https + a domain; a bare
   `http://IP:port` is rejected by Google; `cloudflared tunnel --url http://localhost:8080`
   gives a free https address). Copy the **Client ID**.
3. Credentials > Create OAuth client ID > **Android**: package `com.easydev.app`, SHA-1
   `3F:FC:7A:50:C3:AF:15:91:24:B4:8A:E6:F2:22:F8:D8:E4:52:8B:05` (the fixed debug key committed in `packages/mobile-native/app/debug.keystore`;
   every CI run prints it in the run summary). Same Google Cloud project as step 2.
4. Server: put `GOOGLE_CLIENT_ID=<web client id>` in `.env` (see `.env.example`) and run
   `docker compose up -d --force-recreate`. Check with `scripts/doctor.sh http://HOST:8080`.
5. APK: GitHub repo > Settings > Secrets and variables > Actions > **Variables** > add
   `GOOGLE_WEB_CLIENT_ID` = the same **Web** client id, then re-run the Android workflow.
   (The app uses the Web id as `serverClientId`; the Android client in step 3 only has to
   exist in the same project.)
