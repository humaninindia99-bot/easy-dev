# Easy Dev — native Android app

Kotlin + Jetpack Compose (Material 3), single module, minSdk 26 / targetSdk 34.
FA/EN with RTL flip. Design: black and white only (light `#FCFCFB` /
`#16181D`, dark `#101217` / `#E9EAEE`, 6dp corners, red only for
errors), bundled Vazirmatn + JetBrains Mono
(`res/font`, OFL in `assets/licenses/`), and a
mono **route strip** under every assistant answer (model that answered,
free/local/your-key badge, latency/TTFT/tokens, fallback hops from
`X-EasyDev-Model`/`X-EasyDev-Hops` headers when the gateway sends them).
Tokens live in `ui/Color.kt` (+ `ui/Type.kt`, `ui/Theme.kt`); domain glyphs
are drawn in `ui/Glyphs.kt` next to material-icons-core (no emoji icons).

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

Release signing (fixed key, GitHub Secrets, one-time uninstall for
debug-APK users): see [SIGNING.md](SIGNING.md). The signed-release
workflow template lives in `.github/workflows/android-release.yml` in
this folder and must be copied to the repo root to run.

Pinned, mutually compatible versions: AGP 8.5.2, Kotlin 2.0.20 (+ Compose
compiler plugin), Compose BOM 2024.09.00, OkHttp 4.12.0, DataStore 1.1.1,
Biometric 1.1.0, WorkManager 2.9.1, ZXing embedded 4.3.0.

## Connect (out of the box)

Nothing to install: the first screen is register / log in to the companion
server, pre-filled with `https://easy-dev.aivern.online` (editable under the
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

## One unified chat (no modes)

After login there is exactly one chat surface. The assistant (Zen
gateway), coding-agent sessions and team bots/channels are
conversations in it, picked from the drawer (sessions / bots /
channels) — there is no Assistant/Coding mode switch and nothing to
configure. Inside the composer: `/run <command>` shows an approval card
then runs and prints output in the chat, `/image <prompt>` (or a clear
"draw an image of ..." request) generates inline, `@bot-name message`
and `#channel-name message` route to team, files attach from the `+`
button (gallery / camera / file), and sessions, files, terminal, git,
tools, Connect AI and settings open as panels over the chat. The Tomb
of Cyrus scene shows only in the empty chat. Drafts survive rotation
and process death; the keyboard never covers the composer
(`imePadding`); back closes the drawer/panel first. Text and files can
be shared into the app (prefilled/attached, never auto-sent). Direct
mode (`easydev serve`) works from the same chat. Phone features kept:
offline Whisper/Piper assets, voice input + TTS read-aloud, QR scan in
settings, biometric lock, completion notifications, offline-cached
conversations.

- **Assistant conversation** — Zen gateway chat. After login/register
  (email or *Continue with Google*) free models work with zero setup:
  streaming `POST /v1/chat/completions`, grouped model picker
  (**Connected / Free / Local**, capability badges as text),
  multimodal attach (photo/video/audio/PDF/doc/zip + in-app voice
  recording, uploaded to `POST /media/upload`; extracted
  text/transcript becomes chat context and images are sent as
  `image_url` parts), and optional Android TTS read-aloud (FA/EN).
- **Coding conversation** — the Easy Dev agent (sessions, files,
  terminal, git, permissions) in the same chat shell.

Onboarding: login/register → **Connect AI** (skippable) → chat.
Connect AI shows provider cards (Connected / Not connected / Error):
paste-an-API-key with backend validation (`POST /me/providers`), OpenRouter
OAuth in the browser (`/me/providers/openrouter/oauth/start`, returns via
`easydev://oauth/openrouter`), local Ollama address + reachability note,
usage (`GET /me/usage`) and Zen API keys (`/me/api-keys`). The screen notes
that consumer subscriptions (ChatGPT Plus / Claude Pro / Gemini Advanced)
are separate from API access and cannot be connected.

### Google sign-in setup (TODO for release)

Credential Manager needs a **Web** OAuth client ID. Create it in Google
Cloud Console (OAuth consent screen + Web client + Android client with
package `com.easydev.app` and the signing SHA-1), then set it in
`gradle.properties` (`GOOGLE_WEB_CLIENT_ID=...apps.googleusercontent.com`),
via `-PGOOGLE_WEB_CLIENT_ID=...`, or the `GOOGLE_WEB_CLIENT_ID` env var.
It lands in `BuildConfig.GOOGLE_WEB_CLIENT_ID`; the ID token is exchanged at
`POST /auth/google {idToken}`. Empty = the Google button explains it is not
configured yet and email login keeps working.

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

## Mega upgrade (1.1.0)

- **RTL wordmark fix**: `ui/Wordmark.kt` renders `easydev_` as one annotated
  string under a forced LTR layout/text direction (auth, connect, biometric
  lock, settings). The old three-`Text` Row mirrored in Persian RTL and read
  `_deveasy`. Latin readouts (URLs, model ids, handles) use LTR isolates.
- **Slash commands**: typing `/` in either composer opens a palette
  (`/help /model /agent /terminal /git /files /share /export /fork /undo
  /mcp /skills /todos /tools /media /new`); sending the exact command runs
  it too. Logic in `domain/SlashCommands.kt` (unit-tested).
- **Agents & tools** (tools panel over the chat): agents (`GET /agent`, tap to use),
  custom commands (`GET /command`), tools/MCP/skills (probed `/tool`,
  `/mcp`, `/skill` with a `GET /config` fallback for declared MCP servers
  and tool toggles).
- **Media in chat**: generate image
  (`POST /media/generate-image`), analyze file (`POST /media/upload`),
  transcribe voice (`POST /v1/audio/transcriptions`); results can be copied,
  sent to the assistant, or attached to the next message.
- **Connect AI** is sectioned: quick connect (OpenRouter OAuth live;
  Google/GitHub buttons open the official API-key/token pages), API-key
  providers, local Ollama, usage + Zen keys — with the explicit note that
  ChatGPT Plus / Claude Pro subscriptions cannot connect directly.
- **Settings** is sectioned (AI, server, account, appearance, privacy,
  offline assets, about) and ends with developer/sponsor Telegram links
  (Sponser @TirexNet; developers @HRMPMADEUA, @Amirali_Kiaee,
  @ARAD_ALUCARD).

### Bundled offline assets (APK > 100 MB, legitimately)

Real models ship inside the APK, stored uncompressed
(`androidResources.noCompress = bin/ggml/onnx`), with a size + SHA-256
manifest (`assets/models/manifest.json`, mirrored in
`domain/OfflineAssets.kt`) and licenses in `assets/licenses/`:

| Asset | Bytes | License |
| --- | ---: | --- |
| Whisper `ggml-tiny.bin` (multilingual STT) | 77,691,713 | MIT |
| Piper `fa_IR-amir-medium.onnx` (Persian TTS) | 63,221,984 | CC0 dataset |
| Piper config `fa_IR-amir-medium.onnx.json` | 6,067 | CC0 dataset |
| JetBrains Mono ×4 (`res/font`) | 1,102,428 | SIL OFL 1.1 |
| **Manifest total** | **142,022,192** | |

Settings → Offline assets (and Media studio) extracts the models to
`filesDir/models`, verifies SHA-256, and reads back real facts (ggml
hparams, Piper sample rate). Honest scope: no native whisper.cpp/Piper
runtime is linked yet, so server transcription/TTS stay primary; the
verified model files are in place for the runtime.
