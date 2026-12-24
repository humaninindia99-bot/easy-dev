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
| Subagents | `@agent` mention routing in TUI | ✅ | `@agent` routes the prompt; `@` fuzzy-picks agents + files; `@path` attaches files |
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
| Diff | `/diff` slash + approval diff preview | ◐ | `/diff` in TUI + diff preview on edit approval cards; no standalone web diff viewer |
| Git | Snapshots, undo/redo (shadow index) | ✅ | `/undo` `/redo`, server endpoints; needs a git repo |
| Git | status/branches/commit/push | ◐ | Server endpoints only (`/git/*`, permission-gated); no CLI/TUI git commands except `diff`/`status` |
| Git | Worktrees, PR creation/review comments | ⬜ | GitHub Action covers `/easydev` mentions |
| Files | @file attach, `--file`, file tree/read/search API | ✅ | `/file/tree`, `/file/read`, `/find/grep\|glob`; paths confined to root |
| Files | `/add-dir` extra directories | ⬜ | external_directory permission is the workaround |
| Share | Share/unshare read-only link | ◐ | Served by your own server (`/share/<id>`); no hosted public share service |
| Export | Export json/markdown, import json | ✅ | CLI + TUI `/export` + server; todos included |
| Sessions | Create/list/rename/fork/delete, continue/resume by id | ✅ | CLI `session …`, server CRUD, `--continue/--session` |
| Sessions | TUI session picker (`/resume`) | ✅ | `/sessions`/`/resume` picker restores messages + tool blocks; `easydev resume [id]` |
| Sessions | Compaction (manual + auto at threshold) | ✅ | `/compact`; summary into a fresh session |
| Sessions | Abort a running prompt | ✅ | Esc (TUI) and server `/abort` cancel provider fetch, running tools and open permission cards |
| Commands | OpenCode slash set (help/init/models/…/exit) | ✅ | See commands.md "implemented" |
| Commands | /review, /security-review, /commit | ✅ | Built-in prompt commands, user-overridable |
| Commands | /diff /doctor /status /cost /tools /skills /mcp /permissions /config | ✅ | Wired into the TUI with the same helpers as the CLI |
| Commands | /clear /memory /hooks /vim /statusline /mention /feedback | ◐ | `/clear` and `@` mention picker done; /memory /hooks /vim /statusline /feedback planned |
| Commands | Custom commands ($ARGUMENTS, $1, !shell, @file) | ✅ | `.easydev/command/*.md` + config |
| Config | JSONC, precedence, {env:}/{file:}, schema | ✅ | `easydev config` prints effective config, secrets redacted |
| Config | AGENTS.md/CLAUDE.md instructions, /init | ✅ | Project + global; no /memory editor |
| Hooks | Plugin hooks (event/tool/chat/permission/shell/config/auth) | ✅ | `.easydev/plugin/*.ts`, npm plugins, custom tools |
| Hooks | Claude-style hooks in settings JSON | ⬜ | Plugins are the mechanism |
| Providers | 75+ providers, models.dev refresh, cost tracking | ✅ | `easydev models [--free]`, `easydev cost`; canonical free provider `easydev` (`easydev auth login easydev`, `edz_` key), legacy `zen/` alias |
| Providers | OAuth/device-flow login | ◐ | API-key login for all; Copilot device flow guided-manual |
| Providers | Bedrock/Vertex/Azure native signing | ◐ | OpenAI-compatible endpoints / gateway only |
| Server | REST+SSE+OpenAPI, ACP, SDK, web UI, VS Code ext | ✅ | Web UI single-file, no diff viewer; ACP subset (initialize/session/new/session/prompt) |
| TUI | Streaming, themes, palette, editor, details/thinking | ◐ | Monochrome, `NO_COLOR`/`TERM=dumb`, 80-col layout, one status line (model/tokens/cost), collapsed tool output; no mouse/scrollback viewport, minimal highlighting |

## Biggest remaining gaps (priority order)

1. Tool calling verified live per `easydev-free-*` alias (sent in the
   standard OpenAI shape today; depends on the Zen route).
2. MCP resources/prompts + OAuth PKCE; hosted share links.
3. Sandbox/worktree isolation; Claude-style hooks config; /memory editor.
4. Server terminal isolation decision (owner): `TERMINAL_ENABLED=false`
   vs container/VM execution — see SECURITY.md.

## Cross-platform parity (spec section 12)

Legend: tested = verified in this pass (automated tests / live run);
not tested = exists or is being built elsewhere but was not verified
here; missing = not implemented. Web/Windows/Android columns are
owned by their own passes and were **not** re-tested in the CLI pass,
so they are honestly marked not tested rather than claimed.

| Feature | Web | Windows | Android | CLI |
|---|---|---|---|---|
| Chat and code | not tested | not tested | not tested | tested (bun test, mock + provider catalog) |
| File and image analysis | not tested | not tested | not tested | partial: `@file` attach tested; image input via API/SDK only, TUI paste missing |
| Image generation | not tested | not tested | not tested | missing (no CLI command) |
| Command execution with approval | not tested | not tested | not tested | tested (diff/command approval cards, Esc abort) |
| Bots and channels | not tested | not tested | not tested | missing (Team is server/web; CLI has agents/subagents instead) |
| Free model | not tested | not tested | not tested | tested offline (catalog, `auth login easydev`, keyless opt-in); live tool calling per alias not tested |
| Shared history | not tested | not tested | not tested | partial: local sessions + resume tested; CLI history is local SQLite, not the server account history |

History and bots come from the same account/server on web, Windows
and Android; the CLI keeps its own local session store today, which
is the known parity gap above.
