# Easy Dev Desktop (Windows)

Electron shell over the hosted web app (https://easy-dev.aivern.online).
The window opens the **one unified chat** (`#/chat`): assistant, coding
agent and team bots/channels (`@bot`, `#channel`) all live in the same
conversation — there is no separate team page. Black-and-white design
(light `#FCFCFB`/`#16181D`, dark `#101217`/`#E9EAEE`, following the
Windows theme), minimum window width **420px**, no emoji icons.

What the shell adds over a browser:

- **Local engines in the chat** — mention Claude Code, Codex, Grok,
  OpenCode, Easy Dev or a user-picked custom binary with `@`
  (`window.easyDevDesktop` bridge in `src/preload.js`, allowlist +
  no-shell spawn in `src/engines.js`). IPC is restricted to the main
  window (`fromMainWindow`), and **every run first shows a native
  Run/Cancel approval dialog** in the main process — the web UI cannot
  pre-approve its own request. Pick the binary/workspace under the
  **Engines** menu.
- **Real terminal** — Terminal menu / `Ctrl+\`` opens the `easydev` CLI
  in **Windows Terminal** (`wt.exe`, a true ConPTY host; falls back to a
  PowerShell window when wt.exe is absent). The old in-app terminal
  window (spawn without a PTY, interactive TUI broken) is removed.
- **Global shortcut** — `Ctrl+Shift+E` brings the window forward from
  anywhere (best effort: another app may already own the chord).
- **Drag-and-drop** — dropping files attaches them in the composer and
  never navigates the window to `file://`; real paths are also exposed
  to the page as an `easydev:files-dropped` CustomEvent.
- **Windows notifications** — `easyDevDesktop.notify(title, body)` from
  the chat, plus an automatic notification when a local engine run
  finishes while the window is unfocused. Clicking focuses the app.
- Offline page (`src/offline.html`) in the same black-and-white tokens,
  retrying the exact chat URL that failed.
- `easydev://` deep links (including legacy `easydev://team`) open the
  chat.

## Build

```sh
npm install
npm run check   # node --check + unit tests (no Electron needed)
npm run dist    # Windows: NSIS installer -> dist/Easy-Dev-Setup-<version>.exe
```

CI: `.github/workflows/desktop-windows.yml` on windows-latest.

**Signing:** there is currently **no code-signing certificate**, so
Windows SmartScreen will warn ("Windows protected your PC" → More info →
Run anyway) on first install of each release. Signing needs a purchased
OV/EV certificate (or Azure Trusted Signing) wired into electron-builder
(`win.certificateFile` / CSC secrets in CI); until then the warning is
expected, not a build failure.

Note: the CI workflow currently copies `packaging/icon.ico|png` over
`build/icon.*` when present, which would replace the black-and-white
icon in this folder — remove that step (or update `packaging/`) for the
monochrome icon to ship.
