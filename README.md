# Easy Dev

Terminal-first, open-source (MIT), provider-agnostic AI coding agent.
Rich TUI, headless `run` mode, and an HTTP server — one engine, many clients.
Privacy-first: no telemetry by default; your code only goes to the LLM
provider you configured.

```
$ easydev
Easy Dev — terminal AI coding agent. /help for commands, Tab switches agent.
[build] anthropic/claude-sonnet-4-5 · $0.0000 · 0 tok
› fix the failing test in @src/auth.ts
◆ ⚙ read src/auth.ts
  ⚙ bash bun test
  Fixed: token expiry compared seconds against milliseconds.
```

## Install
```bash
curl -fsSL https://easydev.dev/install | bash   # or:
npm install -g easydev                          # or:
brew install easydev                            # template in packaging/
```
From source: `bun install && bun packages/core/src/cli.ts --help`

## Quick start
```bash
easydev auth login anthropic     # or export ANTHROPIC_API_KEY=...
easydev                          # TUI in current project
easydev run "add tests for src/util.ts" --model anthropic/claude-sonnet-4-5
easydev serve --port 4096        # REST + SSE API (OpenAPI at /doc)
easydev web                      # server + web UI
```
75+ providers (OpenAI, Anthropic, Gemini, OpenRouter, Groq, Ollama, …):
`easydev models`. Config: `easydev.json` in project, `~/.config/easydev/`
globally — see docs/config.md. Project rules in `AGENTS.md` (`/init`).

## Features
build/plan agents + general/explore subagents + custom agents; 17 tools
(bash/read/write/edit/patch/glob/grep/web/todo/task/lsp/skill/question);
allow/ask/deny permissions with patterns; MCP (stdio + remote); skills
(.easydev/.claude/.agents dirs); plugins + custom tools; LSP diagnostics +
auto-formatters; sessions with fork/rename/undo-redo snapshots/compaction/
share/export/import and persisted todos; custom + built-in prompt commands
(/review, /security-review, /commit); `doctor`/`status`/`diff`/`cost`/
`commands`/`config`/`permissions` CLI diagnostics;
VS Code extension; GitHub Action (`/easydev` mentions); ACP for editors;
Android app (`packages/mobile`, Capacitor) connecting to `easydev serve`
— APK artifact `easy-dev-debug-apk` from the Android workflow.

Docs in `docs/` — slash-command catalog in `docs/commands.md`, feature
matrix vs OpenCode/Claude Code/Codex in `docs/FEATURE-MATRIX.md`.
Honest unfinished list in `TODO.md`.
