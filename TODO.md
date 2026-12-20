# TODO — honest unfinished list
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
