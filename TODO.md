# TODO — honest unfinished list
- Slash commands: the former cli-only set (`/diff`, `/doctor`, `/status`,
  `/cost`, `/tools`, `/skills`, `/mcp`, `/permissions`, `/config`,
  `/commands`) plus `/resume` and `/clear` are wired into the TUI;
  planned slash: /memory, /hooks, /add-dir, /vim, /statusline,
  /feedback. See docs/FEATURE-MATRIX.md.
- `@agent` mentions route to that agent and `@` fuzzy-picks files and
  agents; `/sessions` and `/resume` open a resume picker. Tool output
  is collapsed by default (`/details` or Ctrl+O expands); file edits
  ask with a diff preview first (build and plan; `--auto` opts out).
- Server `POST /session/:id/abort` cancels the engine AbortSignal
  (provider fetch, running tools, open permission cards); Esc in the
  TUI does the same locally. ACP `session/cancel` works over HTTP.
- Tool calling through every `easydev-free-*` alias is sent in the
  standard OpenAI shape but not verified live per alias (depends on
  the Zen route); test before relying on it.
- MCP: tools only (no resources/prompts); no skill install/marketplace or
  per-skill permissions; no OS sandbox/worktree isolation; no Claude-style
  hooks-in-settings (plugins are the mechanism).
- TUI is a real ANSI UI but not OpenTUI/Ink-grade: no mouse click handling,
  no scrollback viewport, syntax highlighting is minimal (code fences only),
  image paste/drag not wired (image URLs work via API/SDK), keybinds config
  parsed but only Tab/Ctrl+P/Ctrl+C/Ctrl+O bound. Monochrome by design;
  `NO_COLOR`/`TERM=dumb` remove diff colors too; layout holds at 80 cols.
- OAuth/device-flow login: API-key login works for all providers
  (`easydev auth login easydev` for the free `edz_` key); Copilot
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
- Windows: CLI/server run under Bun or Node; the bash tool and `!shell`
  use `cmd /c` on Windows, TUI raw keys follow Windows Terminal
  conventions, `NO_COLOR` is honoured. Not tested on a real Windows
  machine in this pass.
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
- FreeLLMAPI sidecar is catalogued but double-gated
  (`FREELLMAPI_ENABLED=true` + `FREELLMAPI_API_KEY`, localhost only,
  excluded from Connect AI): personal experimentation only, never for
  public users without owner approval + upstream terms check.
- Server terminal defaults to enabled (web/Android `/run` depends on
  it) with a startup warning; it is not a container jail. Owner
  decision pending: `TERMINAL_ENABLED=false` or isolated execution —
  see docs/SECURITY.md. The kill switch also covers Team bot
  run/terminal approvals, the Team computer terminal and CLI engines.
- Google sign-in needs a real `GOOGLE_CLIENT_ID` (web OAuth client) and the
  companion origin added to its authorized JavaScript origins; without it
  the endpoint honestly returns 501 and the website button is disabled.
- Media pipeline needs `ffmpeg` (video), `pdftotext` (best PDF text) and
  `tesseract`+`pdftoppm` (OCR) on the companion host; vision/transcription
  need a configured provider key. Missing pieces surface as warnings.
- Zen usage token counts fall back to a chars/4 estimate when an upstream
  does not report usage (some streaming providers).
