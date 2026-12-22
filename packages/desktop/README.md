# Easy Dev Desktop (Windows)

Electron app like the Android app: loads the companion web app
(https://easy-dev.aivern.online — assistant + coding agent, Google login,
media, skills/MCP, purchase), with a built-in terminal window
(Ctrl+`) that runs PowerShell and the local `easydev` CLI (Ctrl+Shift+C).

Build installer (Windows): `npm install && npm run dist`
→ `dist/Easy-Dev-Setup-1.0.0.exe` (NSIS, desktop + start-menu shortcuts,
sample-11 logo icon, `easydev://` deep-link protocol).
CI: `.github/workflows/desktop-windows.yml` on windows-latest;
tag `v*` also attaches the installer to the GitHub release.
