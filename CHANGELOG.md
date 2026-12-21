# Changelog
## Unreleased
- Core: built-in `zen` provider + `easydev auth login zen` (email/password, register or
  pasted `edz_` key), live model list in `easydev models zen`, default model `zen/auto`
  once signed in. HTML-instead-of-JSON answers are reported clearly (login, health, chat).
- Fix: GitHub Copilot provider was mislabeled "Muse".
- Tests: test/zen.test.ts (fake companion over Bun.serve).
## 0.1.0
- Initial release: core engine, providers registry (75+), tools, permissions,
  sessions/SQLite, server REST+SSE+OpenAPI, TUI, CLI, MCP, skills, plugins,
  LSP/formatters, snapshots, share, web UI, VS Code extension, ACP, GitHub Action.
