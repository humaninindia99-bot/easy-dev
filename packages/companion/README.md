# Easy Dev Companion

Kotlin + Ktor server that gives Easy Dev accounts and a safe way to reach
your `easydev` server from the mobile app / browser **without exposing the
easydev port (4096) to the internet**:

- Register / login (bcrypt passwords), JWT access tokens (15 min) +
  rotating, revocable refresh tokens (30 days, stored hashed).
- Save your easydev servers (`name`, `url`, `token`); tokens are encrypted
  at rest with AES-256-GCM and are **never returned** by the API.
- Proxy mode: `ANY /proxy/{serverId}/...` forwards to that easydev server
  with `Authorization: Bearer <stored token>`, streaming responses (SSE
  `/event`, `/terminal/exec` keep flowing).
- Website (FA/EN, RTL, dark green) served by Ktor at `/`: landing,
  register/login, dashboard for servers/tokens, APK download (`/download/apk`),
  API docs. JSON API docs at `/api/docs`.
- Rate limiting (auth 20/min/IP, general 600/min/IP), CORS, security headers
  (CSP, nosniff, frame deny, …), input validation, SQLite storage.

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

Missing `JWT_SECRET` / `ENCRYPTION_KEY` are generated on first run and
persisted to `secrets.properties` next to the database (owner-only).
**Back up the database and `secrets.properties` together** — without the
encryption key, saved server tokens cannot be decrypted; changing
`JWT_SECRET` logs everyone out.

## API

```
GET  /health                     { ok, version }
POST /auth/register              { email, password, name? } -> { user, accessToken, refreshToken, expiresIn }
POST /auth/login                 { email, password } -> tokens
POST /auth/refresh               { refreshToken } -> rotated tokens (old one revoked)
POST /auth/logout                { refreshToken } -> { ok }
GET  /me                         Bearer access token
GET  /servers                    list mine (token never included, hasToken flag only)
POST /servers                    { name, url, token? }
GET  /servers/{id}
PUT  /servers/{id}               { name, url, token }  token: null=keep, ""=clear, value=replace
DELETE /servers/{id}
ANY  /proxy/{serverId}/...       forward to that easydev server with its stored token
```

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
