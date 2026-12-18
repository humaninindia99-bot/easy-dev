# EASY DEV — Phase-by-phase status (Phases 1–9)

This page records what each phase actually delivered and, just as
importantly, what it did **not**. It is updated alongside
[ROADMAP.md](ROADMAP.md); where the two disagree, this file's limitations
section wins.

General honesty rules that apply to every phase:

- The Android build is a **debug-signed APK** for personal installation.
  It is not a Play Store release and has no release keystore yet.
- The Windows `.exe`/`.msi` installers are **unsigned**. SmartScreen will
  warn on first run. No code-signing certificate exists in CI yet.
- The backend is **not bundled** into the Android or Windows apps. Both
  apps are shells over the web UI and need a reachable EASY DEV backend
  (Settings → Backend server URL).
- OAuth works only with **OAuth apps you register yourself** (your client
  ID, and client secret where the provider requires one). No client IDs are
  bundled, and no provider login is simulated.

## Phase 1 — Foundation

Implemented: React + TypeScript + Vite shell (sidebar, task board, agent
activity, terminal panel, Monaco editor tab), EN/FA with true RTL,
dark/light; FastAPI backend with SQLite persistence, health endpoint, and
WebSocket event stream; Docker Compose stack; GitHub Actions CI (backend
pytest, frontend build + artifact, Docker builds, secret scanning).

Limitations: no workspace-level user authentication/session model yet —
run the backend on a trusted network only. SQLite is the only supported
database today (PostgreSQL/Redis compose profiles are future scale-out,
not wired up).

## Phase 2 — AI provider infrastructure

Implemented: provider registry (OpenAI, Anthropic, Google Gemini,
OpenRouter, xAI, DeepSeek, Mistral, Meta Muse, Ollama, LM Studio, custom
OpenAI-compatible, plus GitHub/GitLab/Cloudflare services); multiple
accounts per provider with priority, enable/disable, rename, test,
disconnect; Fernet-encrypted credentials that are never returned by the
API or written to logs; model discovery via OpenAI-compatible
`GET {base_url}/models`; labelled mock provider for tests.

Limitations: providers without an OpenAI-compatible endpoint are registry
entries with honest notes, not working chat adapters. An API key, an OAuth
token, and a CLI subscription are not interchangeable and are never treated
as such (see [PROVIDERS.md](PROVIDERS.md)).

## Phase 3 — Agent engine

Implemented: 12 seeded default agents plus unlimited custom agents;
per-agent account/model/instructions/skills; agent-to-agent messages;
task create/assign/delegate with delegation depth cap (5) and step
budgets; persisted event log shared across agents.

Limitations: agents act through the orchestrator's chat/tool loop, not as
independent long-lived processes. Restart recovery restores persisted
state; an in-flight model call at crash time is not resumed mid-stream.

## Phase 4 — Intelligent routing & failover

Implemented: error classification (rate limit / auth / outage / unknown);
automatic failover to the next compatible enabled user-connected account
by priority, preserving task context and emitting audit events; failover
can be disabled in settings and that setting persists.

Limitations: routing is priority-based. Capability/cost/context-window
strategies and custom routing policies are not implemented yet. Remaining
subscription quota is only known where a provider officially exposes it;
otherwise EASY DEV reacts to errors instead of inventing quota numbers.

## Phase 5 — Skills ecosystem, MCP, hooks

Implemented:

- **Skills catalog**: six built-in skills (code-review, security-audit,
  tdd, debugging, documentation, research-first) ship as SKILL.md content
  embedded in the backend. `GET /api/skills/catalog`,
  `POST /api/skills/install` (by `catalog_id` or raw name/content),
  enable/disable, delete, and per-agent assignment.
- **MCP execution**: stdio MCP servers really spawn — but only when the
  server is both enabled **and** explicitly permission-granted. The
  backend performs JSON-RPC `initialize`, `tools/list`, and `tools/call`
  with a 15-second timeout, kills the process afterwards, and writes an
  audit event. Servers are never auto-enabled.
- **Hooks/rules**: `before_terminal` and `before_file_write` hooks with
  `log` or `block_pattern` actions. A block-pattern match rejects the
  operation with 403 and records an event.
- **ECC compatibility mapping** documented in
  [../integrations/ecc/README.md](../integrations/ecc/README.md) with
  attribution; concepts are adapted, files are not blindly copied.

Limitations: no remote skills marketplace, update channel, or skill
signing yet. MCP servers run as local subprocesses with the backend's OS
privileges — there is no container/seccomp sandbox yet, so treat every
MCP server as untrusted code and only permission-grant servers you have
reviewed. HTTP/SSE MCP transports are not supported yet (stdio only).

## Phase 6 — Development environment

Implemented: Monaco editor tab wired to the workspace file API
(path-traversal guarded), file tree/read/write, task board, agent
conversation view, live event/activity panel, terminal panel with
dangerous-command approval policy, and Git integration
(`GET /api/git/status|log|diff`, `POST /api/git/commit` with explicit
approval required; repository root is guarded to the workspace).

Limitations: the terminal is a synchronous subprocess with a timeout, not
a persistent interactive PTY with multiple tabs. Git support is
status/log/diff/commit only — no branch management, staging UI, merge, or
push/pull from the UI yet. No LSP-grade IntelliSense/diagnostics.

## Phase 7 — Remote infrastructure (SSH)

Implemented: SSH server profiles (host/port/username/allowed paths,
encrypted credentials never returned) plus real remote command execution
via paramiko (`POST /api/ssh-servers/{id}/exec`). Execution goes through
the same gateway rules as the local terminal: dangerous commands require
explicit approval, `cd` targets are checked against the server's allowed
paths, and every execution is audit-logged. SSH credentials are never
exposed to the model.

Limitations: no remote file browser, interactive SSH terminal, port
forwarding, or session persistence/reconnection yet. Host-key verification
policy and jump-host support need hardening before production use; only
connect servers you own and have authorised agents to touch.

## Phase 8 — Memory, analytics, workflows

Implemented:

- **Memory**: user/project/agent/task/team scopes, create/search/delete,
  with project isolation — searching with a `project_id` returns only that
  project's memories plus user-scope memories.
- **Analytics**: `GET /api/analytics` aggregates the local event log
  (tasks by status, events by type, accounts by provider, agents,
  messages, failovers) with summary cards in the UI.
- **Workflows**: reusable named step lists; a built-in
  PLAN→ARCHITECTURE→IMPLEMENTATION→TESTING→REVIEW→SECURITY→DELIVERY
  workflow is seeded and mapped to the default agents. Running a workflow
  creates chained tasks in order and executes each via the orchestrator.
- **Task lifecycle**: pause/resume/cancel/retry and `depends_on`
  dependencies (running a task whose dependency is incomplete returns
  409).

Limitations: memory search is keyword-based, not embedding/semantic
retrieval, and there is no automatic context compression yet. Analytics
covers only what EASY DEV itself records; provider-side usage/billing is
shown only where a provider officially exposes it. Workflow steps run
sequentially; dependency-aware parallel execution with file-conflict
detection is not implemented yet.

## Phase 9 — Quality, OAuth, and app builds

Implemented:

- **OAuth (generic, real)**: authorization-code flow with PKCE for
  GitHub, GitLab, and Google. `GET /api/oauth/{provider}/start` builds the
  provider authorize URL; `POST /api/oauth/{provider}/exchange` exchanges
  the code at the provider's token endpoint and stores the resulting
  account with encrypted credentials. Errors are surfaced, never faked.
  Setup instructions: [INTEGRATIONS.md](INTEGRATIONS.md).
- **Android APK**: Capacitor shell; GitHub Actions builds a debug APK on
  every push to `main` (and attaches it to `v*` releases).
- **Windows app**: Tauri 2 shell; GitHub Actions builds NSIS `.exe` and
  `.msi` installers on every push to `main` (attached to `v*` releases).
- **Tests/CI**: backend pytest suite (accounts, failover, delegation,
  skills, MCP permission, hooks, SSH policy with mocks, memory isolation,
  workflows, git guard, OAuth URL/PKCE), frontend typecheck + build,
  Docker builds, secret scanning.

Limitations: OAuth needs OAuth apps **you** register with each provider —
there are no bundled client IDs, and Google/GitHub may require a client
secret and exact redirect-URI registration. The APK is debug-signed (not
Play Store), Windows installers are unsigned (SmartScreen warning), and
neither app bundles the backend. Full e2e tests, a formal security
review, performance pass, and signed release pipeline remain open; see
the unchecked items in [ROADMAP.md](ROADMAP.md).
