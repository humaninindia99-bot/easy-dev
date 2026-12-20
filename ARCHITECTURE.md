# Easy Dev — Architecture

Terminal-first, open-source (MIT), provider-agnostic AI coding agent.
Privacy-first: no telemetry by default, no code/context leaves the machine
except to the LLM provider the user configured.

## Repo tree
```
packages/
  core/     agent engine: config, providers, auth, permissions, tools,
            sessions (SQLite), agent loop, MCP, skills, plugins, LSP,
            snapshots, custom commands, CLI (bin: easydev / ed)
  server/   HTTP REST + SSE API (Bun.serve), OpenAPI spec, web UI host
  tui/      ANSI terminal UI (raw-mode, streaming, slash commands, themes)
  sdk/      typed JS/TS client for the server API
  plugin/   plugin API types + definePlugin/defineTool helpers
  web/      single-file web UI served by `easydev web`
  vscode/   VS Code extension (terminal split + selection context)
docs/       user documentation
.github/    CI (test/lint/typecheck) + release (bun compile binaries)
```

## Client/server
`easydev` starts a local server (127.0.0.1, optional password) and the TUI
connects as a client. The same server is driven by web UI, SDK, IDE
extension (`easydev attach <url>`), or ACP mode. Events (tokens, tool calls,
diffs, todos, permission requests, session status) stream over SSE.

## Core flow
prompt → session (SQLite) → context (AGENTS.md/CLAUDE.md, instructions,
repo map) → provider adapter (OpenAI-compatible / Anthropic / Gemini /
mock) → tool calls → permission gate (allow/ask/deny + patterns) → tools
(bash/read/write/edit/patch/glob/grep/list/webfetch/websearch/todo/task/
lsp/skill/question + MCP + plugin tools) → results back to model → loop
until done. Every message/tool call persisted; git snapshots enable
undo/redo/revert; auto-compaction summarizes near context limit.

## Providers
models.dev-style registry (75+ providers) cached at
`~/.cache/easydev/models.json`, refreshable. Credentials in
`~/.local/share/easydev/auth.json` (0600) or env vars. Model selection per
agent/session/global + small model for titles/summaries. Usage + cost per
session from registry pricing.

## Config precedence
remote defaults < global (~/.config/easydev/easydev.json) < EASYDEV_CONFIG
< project (easydev.json / .easydev/) < inline env override.
JSONC supported; `{env:VAR}` and `{file:path}` substitution; JSON Schema
shipped for editor autocomplete.
