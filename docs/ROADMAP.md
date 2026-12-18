# EASY DEV — Roadmap

## Direction (2026-12-18): coding agent first

EASY DEV is an OpenCode-class coding agent platform first — persistent
coding sessions in a real project, a model→tool→result execution loop,
permission profiles (build/plan), diffs and approvals — with the
multi-account, multi-agent engineering team as the differentiating layer on
top. See [OPENCODE_ARCHITECTURE_ANALYSIS.md](OPENCODE_ARCHITECTURE_ANALYSIS.md)
for the verified OpenCode research and the honest gap table (notably: LSP,
plugin runtime, project config file, and context compaction are still gaps).

Priority order: coding runtime → provider/account engine → file & terminal
tools → persistent sessions → routing/failover → multi-agent orchestration →
git/integrations → MCP/skills → Android/Windows → UI refinement.

Phases 1–9 were implemented in one combined build; a phase is only marked
done when its features actually function and tests pass — UI alone does
not count. Implemented-vs-limitation detail per phase: [PHASES.md](PHASES.md).

Status legend: ✅ done · 🟡 in progress · ⬜ not started

## Phase 1 — Foundation 🟡

- [x] Architecture decision + API contract (`docs/CONTRACT.md`)
- [x] Repository structure, README, license, security/contributing docs
- [x] GitHub Actions CI (backend tests, frontend build + artifact, Docker
  builds, secret scanning) and tag/manual build workflow
- [x] Docker Compose stack (backend + web; PostgreSQL/Redis `scale` profile)
- [x] Application shell (sidebar/center/activity/terminal, EN/FA RTL,
  dark/light, design system)
- [x] Backend skeleton (FastAPI, SQLite, health, WebSocket events)
- [ ] Authentication/session model for the workspace itself

_Note: the GitHub repository is created/selected by the account owner, then
this codebase is pushed and Actions builds it._

## Phase 2 — AI Provider Infrastructure 🟡

- [x] Provider registry (OpenAI, Anthropic, Google Gemini, OpenRouter, xAI,
  DeepSeek, Mistral, Meta Muse, Ollama, LM Studio, custom OpenAI-compatible)
- [x] Account manager: multiple accounts per provider, priority,
  enable/disable, rename, test, disconnect
- [x] Encrypted credential storage (Fernet), secrets never returned/logged
- [x] Model discovery + connection testing (OpenAI-compatible `/models`,
  mock provider for tests)
- [x] Service integrations: **GitHub, GitLab, Cloudflare** token connection
  with real API verification (see INTEGRATIONS.md)
- [x] OAuth adapters where officially supported (requires registered apps;
  see PROVIDERS.md) — not faked before then

## Phase 3 — Agent Engine 🟡

- [x] 12 default agents seeded; unlimited custom agents
- [x] Agent messaging (review requests, findings, handover, escalation)
- [x] Task management: create/assign/delegate, dependencies, budgets,
  delegation depth cap
- [x] Shared project context + persisted event log + restart recovery

## Phase 4 — Intelligent Routing & Failover 🟡

- [x] Error classification (rate limit / quota / auth / outage / unknown)
- [x] Automatic failover to next compatible user-connected account with
  context transfer; user notification; can be disabled
- [ ] Model router: per-agent/per-task selection, fallback chains,
  priority/capability/cost strategies, context compatibility checks

## Phase 5 — Skills Ecosystem 🟡

- [x] ECC compatibility mapping documented with attribution (see
  `integrations/ecc/README.md`; no vendored ECC code)
- [x] Skills manager: built-in catalog install, SKILL.md import,
  enable/disable/delete, per-agent assignment (no remote marketplace yet)
- [x] Hooks + project rules lifecycle
- [x] MCP: stdio execution (`tools/list`/`tools/call`) with explicit
  permission, timeout, audit — OS-level sandboxing still open

## Phase 6 — Development Environment 🟡

- [x] Monaco editor tab wired to workspace files (diff/diagnostics open)
- [x] File explorer basics: tree/read/write with traversal guard
- [x] Git integration: status/log/diff/commit-with-approval
  (branches/merge/push UI open)
- [x] Integrated terminal panel with approval policy + audit
  (persistent PTY sessions/tabs open)
- [x] Live agent collaboration view

## Phase 7 — Remote Infrastructure 🟡

- [x] SSH server profiles + paramiko command execution under policy
  (reconnect/session persistence open)
- [ ] Remote file browsing + interactive terminal (command execution via
  paramiko is implemented; see PHASES.md)
- [x] Agent execution gateway: allowed paths, command policies,
  approvals, audit (OS sandboxing open)

## Phase 8 — Advanced Features 🟡

- [x] Memory layers (user/project/agent/task/team) with isolation + retrieval
- [x] Usage analytics (only where providers officially expose usage)
- [x] Workflow automation (plan → architecture → implementation → testing →
  review → security → delivery), command palette, shortcuts

## Phase 9 — Quality & Release 🟡

- [ ] Full test matrix: unit, integration, provider, orchestration,
  failover, skills, MCP, SSH permissions, terminal, security, frontend, e2e
- [ ] Security review, performance pass, dependency scanning
- [x] Phase documentation + OAuth/integration guides (screenshots open)
- [x] App builds in Actions: debug Android APK + unsigned Windows
  `.exe`/`.msi` on every push to `main`, attached to `v*` releases
- [ ] Signed release process (Play Store keystore, Windows code signing,
  image publishing) — not set up yet

## Acceptance criteria (definition of "functionally complete")

EASY DEV is not complete until all of these are demonstrably true:

- Multiple AI accounts connect; several accounts from one provider work
  independently; agents use different providers.
- Agents communicate, delegate, and collaborate on shared projects.
- Rate-limit detection, alternative-account selection, and context-preserving
  handover work; disabling failover is respected.
- Skills install and assign; MCP servers configure with explicit permissions.
- Real project files edit in the workspace; approved terminal commands run;
  unauthorised operations are rejected.
- Remote servers connect; authorised agents operate remotely within policy.
- Task execution survives restarts; changes are visible and auditable.
- The interface is complete and professional (EN + FA RTL); automated tests
  pass; documentation is complete.

## Milestone reporting

Each milestone reports: implemented features, changed files, test results,
known limitations, and remaining work. Incomplete functionality is never
published as production-ready.
