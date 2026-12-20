# Easy Dev Mobile — Architecture

## Bug fixed first: HTML instead of JSON
Cause: client pointed at a web page (wrong port/path) and parsed HTML as JSON.
Fix everywhere (web, Capacitor mobile, native Android, companion):
- Send `Accept: application/json` on every API call.
- Validate `Content-Type` contains `application/json` (or `text/event-stream` for SSE) before parsing.
- HTML/non-JSON → clear error: "This address is not an Easy Dev API (got HTML). Check the URL and port."
- `GET /health` → `{ "ok": true, "version": "..." }` on easydev server and companion; clients test it before login/connect.
- Run server: `easydev serve --hostname 0.0.0.0 --port 4096`. Open firewall (`ufw allow 4096/tcp`), port-forward on router for WAN, prefer VPN/Tailscale or companion proxy over exposing the port. Set a server password for non-localhost binds.

## Repo tree (additions)
```
packages/mobile-native/   Kotlin + Jetpack Compose Material 3 app (minSdk 26)
  app/src/main/java/com/easydev/mobile/
    MainActivity.kt  ui/ (screens)  data/ (profiles, prefs)  network/ (API, SSE)
packages/companion/       Kotlin + Ktor auth/token server + website
  src/main/kotlin/com/easydev/companion/  Dockerfile  docker-compose.yml
  run.sh  Caddyfile  smoke-test.sh
packages/mobile/          existing Capacitor app (kept)
.github/workflows/android-native.yml   debug APK artifact easy-dev-native-debug-apk
.github/workflows/companion.yml        companion build + tests
```

## Native app
Single Gradle module with clean packages (ui/data/network/domain) — multi-module split is TODO.
FA/EN RTL switch, dark theme + green accent. Connect profiles + /health test + QR import +
biometric lock; chat over SSE with markdown/code-copy/tool cards/diff/todo/abort/retry;
sessions CRUD/fork/revert/share/export/cost; agents/models; permission dialogs +
notifications; files tree/viewer/search/@mention/image attach; terminal `!cmd`; git panel;
voice input; WorkManager background monitor; settings.

## Companion server
Ktor + SQLite. Email/password (bcrypt), JWT access+refresh, revoke; CRUD /servers with
AES-GCM encrypted easydev tokens; rate limit, CORS, security headers; proxy mode forwards
to the user's easydev server so its port need not be exposed. Website (RTL FA/EN):
landing, register, login, dashboard, APK download, API docs. Env: PORT, JWT_SECRET,
DB_URL, ENCRYPTION_KEY (auto-generated + persisted on first run if missing).

## Delivery
APK built by GitHub Actions (no local Android SDK). Push via Termux script
`easy-dev-mobile-termux.sh` (user's own token, hidden input).
