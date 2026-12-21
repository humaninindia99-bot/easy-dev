# Easy Dev for Android

Capacitor app (`com.easydev.app`) that connects to a running Easy Dev server.
The agent itself runs on your computer/VPS; the phone is a client.

## Use

1. On the machine with your code:
   ```bash
   easydev serve --hostname 0.0.0.0 --port 4096
   ```
   Set `EASYDEV_SERVER_PASSWORD` (or `server.password` in config) if the
   server is reachable beyond your LAN.
2. Install the APK (GitHub Actions artifact `easy-dev-debug-apk`).
3. Open the app, enter the server address (e.g. `http://192.168.1.10:4096`)
   and password if set. Address/password are stored only on the phone.

Features: session list/create/delete, streaming chat (SSE), agent + model
picker, permission approval prompts (allow once / always / reject, or
auto-approve in settings), modified-files diff view, Persian/English UI.

## Build

CI: `.github/workflows/android.yml` builds `easy-dev-debug-apk` on push
(mobile/server/core paths) and manual dispatch.

Locally (JDK 17 + Android SDK 34):
```bash
bun install
cd packages/mobile
bun run build
bunx cap sync android
cd android && ./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

The UI is a single file: `src/index.html` (copied to `www/` by the build).
Debug APK is unsigned-for-release (debug key); fine for direct install.
