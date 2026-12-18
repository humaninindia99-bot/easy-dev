# OpenCode Architecture Analysis — and what EASY DEV adapts

Researched 2026-12-18 from the official repository
[anomalyco/opencode](https://github.com/anomalyco/opencode) (default branch
`dev`, inspected via the GitHub connector: `README.md`, `LICENSE`,
`package.json`, `packages/` tree, code search) and the official docs at
[opencode.ai/docs](https://opencode.ai/docs/). Facts below are verified from
those sources; where a detail comes from the docs rather than source, it says
so. Nothing is copied verbatim beyond short factual references.

## 1. Verified facts about OpenCode

### Identity, license, stack
- "The open source AI coding agent" (`README.md`); terminal UI first, plus a
  desktop app (beta) and web interface (`opencode pair`).
- **MIT License**, Copyright (c) 2025 opencode (`LICENSE`). Reuse with
  attribution is permitted; EASY DEV nevertheless implements independently
  and adapts concepts, not code.
- Monorepo, **Bun** package manager (`packageManager: bun@1.4.4`), TypeScript
  core, with growing **Rust** components: `packages/` contains `cli`, `tui`,
  `core`, `server`, `client`, `protocol`, `sdk`, `plugin`, `desktop`,
  `ai`, `ai-rs`, `cli-rs`, `effect-drizzle-sqlite`, `ui`, and more
  (verified directory listing). GitHub classifies the repo language as Rust;
  the root `package.json` is version 2.6.4 at inspection time.
- Installs as a native binary per platform (macOS/Linux/Windows, x64/ARM64);
  npm package selects the platform binary via postinstall (docs intro page).

### Client/server architecture
- OpenCode is explicitly **client/server**: a headless HTTP server
  (`opencode serve`, OpenAPI-described) runs the agent; TUI, desktop, web,
  and IDE clients connect to it. Interface and agent can run in separate
  processes/machines. This is the single most important architectural idea
  for EASY DEV: the coding runtime must be a server-side engine with thin
  clients (web/Android/Windows), not logic inside one UI.

### Providers and models
- Provider-agnostic: built-in support for many LLM providers, connected in
  the TUI with `/connect` (docs). The model/provider catalog is driven by
  **models.dev** (anomalyco/models.dev): `CONTRIBUTING.md` states new
  providers should be added to models.dev first; `packages/ai/script/catalog.ts`
  generates bundled per-provider model catalogs from the models.dev catalog
  and syncs copies into the Rust crates.
- Models are addressed as `provider/model-id`; per-provider options, custom
  OpenAI-compatible endpoints, and local models (Ollama/LM Studio) are
  configured in `opencode.json` (docs: Providers / Config).
- Credentials live outside project config (auth store), so `opencode.json`
  is safe to commit (docs: Config).

### Agents
- Two built-in **primary agents** (README): **build** (default, full access)
  and **plan** (read-only analysis; denies edits by default, asks before
  bash). Switched with Tab in the TUI.
- Built-in **subagents** invoked by primary agents or via `@mention`:
  **general** (multistep work), **explore** (fast read-only codebase search),
  **scout** (external docs/dependency research) (docs: Agents).
- Custom agents defined in config or as Markdown files in
  `~/.config/opencode/agents/` or `.opencode/agents/`, with model, prompt,
  temperature, step limits, permissions, mode (primary/subagent/all).

### Tools
- Built-in tools (docs: Tools): `bash`, `read`, `write`, `edit`,
  `apply_patch`, `grep`, `glob`, `list`, `webfetch`, `websearch`,
  `todowrite`/`todoread`, `skill`, `question`, and experimental `lsp`.
  Search uses ripgrep semantics and respects `.gitignore`.
- Custom tools and **plugins** (`.opencode/plugins/` or npm) extend the tool
  set and hook lifecycle events (docs: Plugins / Custom Tools).

### Permissions
- Per-tool permission states **allow / ask / deny**, with glob-pattern
  matching against tool input (bash commands, file paths, URLs); last
  matching rule wins. Keys include `read`, `edit`, `bash`, `glob`, `grep`,
  `task` (which subagents may be spawned), `webfetch`, `external_directory`,
  `skill`, `lsp` (docs: Permissions).
- Interactive prompts offer once / always (session-scoped) / reject.
  `read` defaults to allow except `.env` files. Plan agent is essentially a
  permission profile, not a separate engine — a design worth copying
  conceptually.

### Sessions, messages, storage
- Persistent **sessions** per project: messages, tool calls/results, model
  per message, diffs/snapshots of file changes, share links (optional),
  session resume/fork/compact (context summarization) (docs: TUI / CLI /
  Share). Storage is local-first (SQLite via Drizzle in current packages:
  `packages/effect-drizzle-sqlite`, `packages/data`).
- Project context: `AGENTS.md` (created by `/init`) is injected into the
  model context; `instructions` config adds more files (docs: Rules).

### MCP, LSP, skills
- **MCP**: local (command) and remote (URL + headers + OAuth) servers under
  the `mcp` config key; their tools join the same permission system; docs
  warn about context cost (docs: MCP servers).
- **LSP**: built-in configurations for 30+ language servers; diagnostics are
  fed back to the agent after edits; an experimental `lsp` tool exposes
  go-to-definition/references/hover/symbols (docs: LSP).
- **Skills**: `SKILL.md` packages discovered from config directories, loaded
  on demand via the `skill` tool — the agent sees available skills and pulls
  content into context when relevant, gated by the `skill` permission
  (docs: Skills).

### Configuration
- `opencode.json`/`opencode.jsonc` with JSON schema
  (`https://opencode.ai/config.json`), merged from remote org defaults,
  global config, `OPENCODE_CONFIG`, project config (walk up to git root),
  and `.opencode/` directories. Keys: `model`, `small_model`, `provider`,
  `agent`, `command`, `permission`, `tools`, `mcp`, `lsp`, `formatter`,
  `instructions`, `plugin`, `share`, `watcher` (docs: Config).
- Custom slash **commands** as Markdown files; themes/keybindings in
  `tui.json`.

### Streaming and surfaces
- Streaming responses in TUI/desktop/web; server-sent events from the HTTP
  server drive clients. Surfaces: TUI (primary), desktop app (beta,
  `packages/desktop`, Rust), web UI via pairing, IDE extensions.

## 2. What EASY DEV adapts vs implements independently

**Adapted conceptually (ideas, not code):**
1. Client/server split: FastAPI backend is the coding runtime; web, Android
   (Capacitor), and Windows (Tauri) are clients of the same session API.
2. Build/Plan as permission profiles over one engine (`permission_mode`
   ask/auto + `plan_only`), not separate agents.
3. Tool loop as the center: context → model → tool call → execution →
   result → continuation, with every step persisted.
4. Permission model allow/ask/deny per tool category with pattern rules and
   approval records.
5. Sessions as durable, resumable units storing messages, tool calls,
   results, model/account, modified files, and diffs.
6. `AGENTS.md`-style project instructions injected into context; skills
   loaded into the system prompt only when assigned, labelled untrusted.
7. MCP tools behind the same permission gate as built-in tools.
8. Provider catalog separated from credentials; config safe to commit.

**Implemented independently (EASY DEV's own architecture):**
- Python/FastAPI + SQLite backend instead of Bun/TypeScript + Rust.
- **Multi-account provider engine** (below) — OpenCode connects providers;
  EASY DEV manages multiple independent accounts per provider as first-class
  routable resources.
- A named multi-agent engineering team (13 seeded roles) with persistent
  inter-agent messaging, delegation, and workflows — beyond OpenCode's
  general/explore/scout subagents.
- GitHub/GitLab/Cloudflare as first-class integrations with operations APIs.
- Persian RTL + English UI; Android APK as a primary deliverable.

**Not adopted:** TUI, models.dev catalog sync (EASY DEV does live model
discovery per account instead), plugin npm ecosystem, session sharing links,
snapshot-based undo (EASY DEV uses file-change propose/apply/revert).

## 3. The multi-account differentiator (design)

OpenCode's unit of selection is `provider/model`. EASY DEV's is
**provider + account + model**:

- Each account: independent encrypted credentials, auth type (API key /
  OAuth PKCE / local endpoint), health, priority, cost/capability/context/
  latency metrics, enabled flag, last success, discovered models.
- Router strategies: priority, cheapest, capability, fastest, context,
  balanced; manual per-agent/per-session account+model override always wins.
- Failover: classify (rate limit, quota, auth, outage, timeout, server
  error, model unavailable, context exceeded) → pick next compatible
  enabled account → preserve session messages/tool results/modified files →
  resume → notify + record `ModelFallbackStarted/Completed`. Never invent
  quota data; never bypass provider restrictions; user can disable.
- Auth honesty: API key ≠ OAuth ≠ CLI subscription entitlement. EASY DEV
  only uses officially supported flows; it does not scrape login pages or
  collect third-party passwords.

## 4. Gap table — EASY DEV vs OpenCode (honest, 2026-12-18)

| Capability | OpenCode | EASY DEV | Status |
|---|---|---|---|
| Coding tool loop (model→tool→result→continue) | Core engine | Implemented in orchestrator (`backend/app/orchestrator.py`), expanded tool set in progress | 🟡 Partial |
| Persistent coding sessions (resume/search/archive) | Yes | Task-based today; dedicated `coding_sessions` landing in current build | 🟡 Partial |
| Streaming (SSE) session events | Yes | WebSocket event stream; SSE message stream landing | 🟡 Partial |
| Build/Plan permission profiles | Yes | `permission_mode` ask/auto + plan-only landing | 🟡 Partial |
| Tools: read/write/edit/patch/grep/glob/bash | Yes | read/write/list/run/search today; edit/delete/git/test/diagnostics landing | 🟡 Partial |
| LSP diagnostics + navigation | 30+ servers | Not implemented; `diagnostics` tool is compile/typecheck only | 🔴 Gap |
| Providers breadth | 75+ via models.dev | 11 providers + custom OpenAI-compatible, live discovery | 🟡 Partial |
| Multiple accounts per provider + failover | No (single credential per provider) | **Yes — differentiator**, tested | 🟢 Ahead |
| Multi-agent team + delegation + messaging | Subagents (general/explore/scout) | 13-role team, persistent messaging, delegation, workflows | 🟢 Ahead |
| MCP local+remote | Yes | Stdio execution with permission gate; remote/OAuth MCP not yet | 🟡 Partial |
| Skills loaded into agent context | On-demand `skill` tool | Catalog + assignment; prompt injection landing | 🟡 Partial |
| Plugins / custom commands | npm + `.opencode/` | Hooks/presets only; no plugin runtime | 🔴 Gap |
| Config file (project/global merged) | `opencode.json` | DB settings + env; no project config file yet | 🔴 Gap |
| AGENTS.md project instructions | Yes | Landing with session context collection | 🟡 Partial |
| Git integration | Via bash + snapshots | Status/diff/log/commit API + approvals; no snapshot undo | 🟡 Partial |
| GitHub/GitLab/Cloudflare ops | Via MCP/plugins | First-class operations APIs | 🟢 Ahead |
| TUI | Primary surface | None (web/Android/Windows) | 🔴 Different bet |
| Desktop app | Beta | Tauri Windows build in CI (unsigned) | 🟡 Partial |
| Android app | Separate mobile efforts | Capacitor APK+AAB in CI (debug/unsigned) | 🟢 Ahead |
| Context compaction | Yes | Memory layers + summaries; no auto-compaction | 🔴 Gap |
| Tests | Extensive upstream | 39 backend tests; no frontend/E2E yet | 🟡 Partial |

Legend: 🟢 implemented/tested or ahead · 🟡 partial/in-progress · 🔴 gap.

## 5. Sources
- https://github.com/anomalyco/opencode — `README.md`, `LICENSE`,
  `package.json`, `packages/` listing, `CONTRIBUTING.md`,
  `packages/ai/script/catalog.ts` (inspected 2026-12-18, branch `dev`).
- https://opencode.ai/docs/ — Intro, Agents, Tools, Permissions, Config,
  Providers, MCP servers, LSP, Skills, Rules, Plugins.
- EASY DEV state: `docs/IMPLEMENTATION_AUDIT.md`, `backend/app/`.
