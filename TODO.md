# TODO — honest unfinished list
- Slash commands that exist as CLI only (`/diff`, `/doctor`, `/status`,
  `/cost`, `/tools`, `/skills`, `/mcp`, `/permissions`, `/config`,
  `/commands` — catalog in `packages/core/src/catalog.ts`) are not wired
  into the TUI yet; planned slash: /clear, /memory, /hooks, /add-dir,
  /vim, /statusline, /mention, /feedback. See docs/FEATURE-MATRIX.md.
- `@agent` mentions are not routed to subagents in the TUI (only `@path`
  file attach works); no fuzzy mention picker; `/sessions` lists but has
  no resume picker.
- Server `POST /session/:id/abort` only broadcasts an event — it is not
  wired to the engine AbortSignal / provider / running tool yet.
- MCP: tools only (no resources/prompts); no skill install/marketplace or
  per-skill permissions; no OS sandbox/worktree isolation; no Claude-style
  hooks-in-settings (plugins are the mechanism).
- TUI is a real ANSI UI but not OpenTUI/Ink-grade: no mouse click handling,
  no scrollback viewport, syntax highlighting is minimal (code fences only),
  image paste/drag not wired (image URLs work via API/SDK), keybinds config
  parsed but only Tab/Ctrl+P/Ctrl+C bound.
- OAuth/device-flow login: API-key login works for all providers; Copilot
  device flow is guided-manual, remote-MCP OAuth token entry is manual
  (no browser PKCE dance yet).
- Bedrock/Vertex/Azure use their OpenAI-compatible endpoints; native
  SigV4/ADC signing not implemented — use a gateway or API key.
- Share links are served by your own server (`/share/<id>`); no hosted
  public share service.
- LSP: diagnostics/definition/references/hover/symbols implemented;
  servers must be installed by the user; no auto-download.
- Web UI is a functional single file, not a full app (no diff viewer).
- Android app is a Capacitor client of `easydev serve` (debug APK in CI);
  no on-device agent, no signed Play Store release yet.
- VS Code extension is minimal (terminal + selection); JetBrains/Zed via ACP.
- Windows: CLI/server run under Bun; TUI raw keys and `bash` tool assume a
  POSIX shell (Git Bash/WSL recommended).
- npm/Homebrew publishing + signed binaries need maintainer accounts;
  workflows and templates are ready.
- Vercel AI SDK not used: direct provider adapters (OpenAI-compatible,
  Anthropic, Gemini) keep the dependency surface to zod only.
- Companion Zen gateway: Packet/Coarena base URLs are defaults
  (`api.packet.ai` / `api.coarena.com`) — set `PACKET_BASE_URL` /
  `COARENA_BASE_URL` (+ `*_MODEL_*`) if the real endpoints differ; they only
  join the pool when their API key env var is set. Free-tier model ids in the
  catalog drift over time; override per provider with
  `<PROVIDER>_MODEL_FAST/CODE/VISION/REASONING`.
- Google sign-in needs a real `GOOGLE_CLIENT_ID` (web OAuth client) and the
  companion origin added to its authorized JavaScript origins; without it
  the endpoint honestly returns 501 and the website button is disabled.
- Media pipeline needs `ffmpeg` (video), `pdftotext` (best PDF text) and
  `tesseract`+`pdftoppm` (OCR) on the companion host; vision/transcription
  need a configured provider key. Missing pieces surface as warnings.
- Zen usage token counts fall back to a chars/4 estimate when an upstream
  does not report usage (some streaming providers).
