# Android release signing

`applicationId` stays `com.easydev.app`. From versionCode 4 / 1.0.4 the
release APK must be signed with **one fixed key** so users can update in
place. Debug APKs from CI are signed with a fresh debug key on every
runner, so installing a new debug build over an old one fails with a
signature mismatch.

> **One-time migration:** anyone who currently has a CI debug APK
> installed must uninstall it once, then install the signed release APK.
> After that, updates install normally as long as the same key signs
> every release and `versionCode` keeps increasing. Losing the keystore
> means users can never update again — back it up somewhere safe,
> outside the repo.

## 1. Create the keystore (once, on your own machine)

```sh
keytool -genkeypair -v \
  -keystore easydev-release.jks \
  -alias easydev \
  -keyalg RSA -keysize 2048 -validity 10000
```

Keep `easydev-release.jks` and both passwords out of git
(`.gitignore` already covers `*.jks` / `*.keystore`).

## 2. GitHub Secrets (repo → Settings → Secrets and variables → Actions)

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 easydev-release.jks` output |
| `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| `ANDROID_KEY_ALIAS` | `easydev` (the alias from step 1) |
| `ANDROID_KEY_PASSWORD` | key password |

No secret value ever goes in the repo, in `gradle.properties`, or in
chat. `app/build.gradle.kts` reads the keystore path/passwords only
from the `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` /
`RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` environment variables (or
same-named Gradle properties for a local signed build); without all
four, `assembleRelease` produces an **unsigned** APK rather than
silently using a debug key.

## 3. CI workflow

`.github/workflows/android-release.yml` in this folder is the release
workflow: it fails fast when the secrets are missing, decodes the
keystore to a runner-local temp file, runs
`./gradlew testDebugUnitTest assembleRelease`, verifies the APK
signature with `apksigner`, and uploads `easy-dev-release-apk`.

**It only runs from the repo root.** Copy it to
`.github/workflows/android-release.yml` at the repository root (next to
the existing `android-native.yml` debug workflow) — GitHub does not
pick up workflows nested inside `packages/`.

## 4. Local signed build

```sh
cd packages/mobile-native
export RELEASE_STORE_FILE=/path/to/easydev-release.jks
export RELEASE_STORE_PASSWORD=...
export RELEASE_KEY_ALIAS=easydev
export RELEASE_KEY_PASSWORD=...
./gradlew testDebugUnitTest assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

## 5. After the first signed release

- Print the release certificate SHA-1
  (`apksigner verify --print-certs app-release.apk`) and register it in
  Google Cloud Console for the Android OAuth client
  (`com.easydev.app`), or Google sign-in breaks on the release build.
- Point the server's `/download/apk` at the signed APK (companion
  server config — outside this package).
- Every later release: bump `versionCode` (and `versionName`) in
  `app/build.gradle.kts`, sign with the same key.
