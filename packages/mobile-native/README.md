# Easy Dev — native Android app

Kotlin + Jetpack Compose (Material 3), single module, minSdk 26 / targetSdk 34.
Dark theme with green accent, FA/EN with RTL flip.

## Build

No local Android SDK is required to edit; CI (`.github/workflows/android-native.yml`)
generates the Gradle wrapper jar, runs `testDebugUnitTest`, builds
`assembleDebug` and uploads artifact **`easy-dev-native-debug-apk`**.

Locally (with JDK 17 + Android SDK 34 + Gradle 8.7):

```sh
cd packages/mobile-native
gradle wrapper --gradle-version 8.7   # first time only, creates gradle-wrapper.jar
./gradlew testDebugUnitTest assembleDebug
```

Pinned, mutually compatible versions: AGP 8.5.2, Kotlin 2.0.20 (+ Compose
compiler plugin), Compose BOM 2024.09.00, OkHttp 4.12.0, DataStore 1.1.1,
Biometric 1.1.0, WorkManager 2.9.1, ZXing embedded 4.3.0.

## Connect (out of the box)

Nothing to install: the first screen is register / log in to the companion
server, pre-filled with `http://116.203.60.242:18099` (editable under the
companion-server toggle). After login the app fetches `GET /servers`,
auto-selects the first (auto-seeded Easy Dev server), and chats through
`{companion}/proxy/{serverId}` with the JWT (`Authorization: Bearer …`),
refreshing the token before expiry. Provider API keys can be entered in
Settings (sent to the server config endpoint when available, otherwise
stored on-device with a note).

Direct-server mode (your own `easydev serve`) remains available from the
login screen and Settings.

Run the server reachable from the phone for direct mode:

```sh
easydev serve --hostname 0.0.0.0 --port 4096
```

Enter `http://<host>:4096` (+ password if set). The app sends
`Accept: application/json`, validates the response, and shows
“This address is not an Easy Dev API (got HTML). Check the URL and port.”
when the address serves a web page instead of the API. Health check tries
`GET /health {ok,version}` first, then falls back to `GET /global/health
{healthy,version}`.

Multiple server profiles are stored in DataStore. QR import accepts JSON
(`{"url":…,"token":…,"name":…}`), `easydev://connect?url=…&token=…`, or a
plain URL.

## Features

- Chat with SSE streaming (`/event`: `message.token`, `tool.called/result`,
  `todo.updated`, `permission.request`), markdown rendering with copyable
  code blocks, collapsible tool cards, todo panel, abort/retry, agent/model
  pickers, `@file` mention picker, image attach, FA/EN voice input.
- Sessions: list/search/create/rename (local alias + `PATCH` attempt)/
  delete/fork/share/export (md/json)/revert (undo/redo)/compact, cost.
- Permission dialogs + notifications (SSE + `/permission` polling).
- Files tree/search/viewer (`/file`, `/find/file`; content endpoint tried
  gracefully), terminal `!cmd` (`/terminal` with agent fallback), git panel
  (`/git/*`, graceful error when absent, session diff always available).
- Biometric lock, background WorkManager monitor (permission + finished
  notifications), settings (theme/font/language/notifications/clear cache),
  loading/error/empty states, haptics.

Cleartext HTTP is allowed (`network_security_config.xml`) because Easy Dev
servers are typically self-hosted on a LAN/VPS; prefer HTTPS remotely.
