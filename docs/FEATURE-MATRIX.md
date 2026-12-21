# Feature matrix — Easy Dev vs OpenCode / Claude Code / Codex

Audited 2026-12-21 against `packages/core`, `packages/server`, the TUI slash
list, `TODO.md` and `docs/`. Legend: ✅ implemented · ◐ partial (note says
what is missing) · ⬜ planned/missing. Peer columns are the convention the
feature comes from, not a full peer audit. Slash-command detail:
[commands.md](commands.md) (generated from `packages/core/src/catalog.ts`).

| Area | Feature | Status | Notes / gap |
|---|---|---|---|
| Agents | Primary agents build/plan, Tab switch | ✅ | OpenCode-style; plan asks before edit/bash |
| Agents | Custom agents (`.easydev/agent/*.md`, config) | ✅ | Frontmatter: description, mode, model, temperature, `tools: bash=false`, `permission: edit=ask`, `disable: true`; `easydev agent create\|list` |
| Subagents | general/explore + custom, child sessions | ✅ | Via `task` tool; explore is read-only (deny-by-default) |
| Subagents | `@agent` mention routing in TUI | ⬜ | `@path` attaches files; `@agent` is not routed yet (TODO) |
| Tools | bash/read/write/edit/multiedit/patch/glob/grep/list | ✅ | 17 built-ins total; `easydev tools`; gitignore-aware, output truncation |
| Tools | webfetch/websearch | ✅ | websearch = DuckDuckGo HTML, no key; no hosted search |
| Tools | question (multiple choice) | ✅ | Headless returns the question text |
| Tools | lsp (diagnostics/definition/references/hover/symbols) | ◐ | Servers user-installed, no auto-download |
| Tools | Image input | ◐ | API/SDK image URLs; TUI paste/drag not wired |
| MCP | Local stdio + remote HTTP servers, `<server>_<tool>` | ✅ | `mcp add\|list\|enable\|disable\|remove` |
| MCP | MCP resources/prompts, server instructions | ⬜ | Tools only |
| MCP | Remote OAuth | ◐ | Manual token entry (`mcp auth`); no browser PKCE flow |
| Skills | SKILL.md discovery + on-demand `skill` tool | ✅ | `.easydev/skill`, `.claude/skills`, `.agents/skills`, `.opencode/skill`, `~/.claude/skills`; `.easydev` wins name clashes; `easydev skills list` |
| Skills | Skill install/marketplace, per-skill permissions | ⬜ | Files only |
| Permissions | allow/ask/deny + patterns, per-agent, external_directory | ✅ | Most-specific pattern wins; once/always/reject prompt; `easydev permissions` shows effective rules |
| Permissions | OS sandbox (Codex-style), approval presets | ⬜ | Permission gate only; no sandbox/worktree isolation |
| Todos | todowrite/todoread, persisted per session | ✅ | SQLite; survives restart, copied on fork, in export/import; shown by `session show` |
| Todos | `/todos` slash / server todo endpoint | ⬜ | TUI shows live `todo.updated` events only |
| Diff | Working-tree diff incl. untracked | ✅ | `easydev diff`, server `/session/:id/diff` + `/git/diff` |
| Diff | `/diff` slash + TUI/web diff viewer | ⬜ | CLI/server only today |
| Git | Snapshots, undo/redo (shadow index) | ✅ | `/undo` `/redo`, server endpoints; needs a git repo |
| Git | status/branches/commit/push | ◐ | Server endpoints only (`/git/*`, permission-gated); no CLI/TUI git commands except `diff`/`status` |
| Git | Worktrees, PR creation/review comments | ⬜ | GitHub Action covers `/easydev` mentions |
| Files | @file attach, `--file`, file tree/read/search API | ✅ | `/file/tree`, `/file/read`, `/find/grep\|glob`; paths confined to root |
| Files | `/add-dir` extra directories | ⬜ | external_directory permission is the workaround |
| Share | Share/unshare read-only link | ◐ | Served by your own server (`/share/<id>`); no hosted public share service |
| Export | Export json/markdown, import json | ✅ | CLI + TUI `/export` + server; todos included |
| Sessions | Create/list/rename/fork/delete, continue/resume by id | ✅ | CLI `session …`, server CRUD, `--continue/--session` |
| Sessions | TUI session picker (`/resume`) | ⬜ | `/sessions` lists only |
| Sessions | Compaction (manual + auto at threshold) | ✅ | `/compact`; summary into a fresh session |
| Sessions | Abort a running prompt | ◐ | Server `/abort` broadcasts an event; engine `AbortSignal` exists but is not wired to it |
| Commands | OpenCode slash set (help/init/models/…/exit) | ✅ | See commands.md "implemented" |
| Commands | /review, /security-review, /commit | ✅ | Built-in prompt commands, user-overridable |
| Commands | /diff /doctor /status /cost /tools /skills /mcp /permissions /config | ◐ | CLI equivalents exist; slash forms not wired into TUI yet |
| Commands | /clear /memory /hooks /vim /statusline /mention /feedback | ⬜ | Planned; `/new` covers /clear |
| Commands | Custom commands ($ARGUMENTS, $1, !shell, @file) | ✅ | `.easydev/command/*.md` + config |
| Config | JSONC, precedence, {env:}/{file:}, schema | ✅ | `easydev config` prints effective config, secrets redacted |
| Config | AGENTS.md/CLAUDE.md instructions, /init | ✅ | Project + global; no /memory editor |
| Hooks | Plugin hooks (event/tool/chat/permission/shell/config/auth) | ✅ | `.easydev/plugin/*.ts`, npm plugins, custom tools |
| Hooks | Claude-style hooks in settings JSON | ⬜ | Plugins are the mechanism |
| Providers | 75+ providers, models.dev refresh, cost tracking | ✅ | `easydev models`, `easydev cost` |
| Providers | OAuth/device-flow login | ◐ | API-key login for all; Copilot device flow guided-manual |
| Providers | Bedrock/Vertex/Azure native signing | ◐ | OpenAI-compatible endpoints / gateway only |
| Server | REST+SSE+OpenAPI, ACP, SDK, web UI, VS Code ext | ✅ | Web UI single-file, no diff viewer; ACP subset (initialize/session/new/session/prompt) |
| TUI | Streaming, themes, palette, editor, details/thinking | ◐ | ANSI UI; no mouse/scrollback viewport, minimal highlighting, few keybinds bound |

## Biggest remaining gaps (priority order)

1. Wire the cli-only slash commands into the TUI (`/diff`, `/doctor`,
   `/status`, `/cost`, `/mcp`, `/permissions`, `/config`, `/tools`,
   `/skills`) — core catalog + CLI already exist.
2. `@agent` mention routing + fuzzy mention picker; TUI session picker.
3. Abort wiring (server `/abort` → engine `AbortSignal` → provider/tool).
4. MCP resources/prompts + OAuth PKCE; hosted share links.
5. Sandbox/worktree isolation; Claude-style hooks config; /memory editor.
