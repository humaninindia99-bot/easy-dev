# EASY DEV — Master Implementation Plan

Companion to [IMPLEMENTATION_AUDIT.md](IMPLEMENTATION_AUDIT.md). The audit is
the honest baseline; this plan is the order of work from there. No phase is
"done" because a screen renders — a feature counts when it has a data model,
backend service, API, authz, frontend wiring, error handling, tests and docs.

## Current state (2026-12-18)

Working vertical core: multi-account providers with encrypted credentials,
12 agents, messaging/delegation, priority failover, skills catalog, MCP stdio
execution, hooks, memory, workflows, git panel, SSH exec policy, compact
EN/FA UI, Capacitor Android debug APK, Tauri Windows installers, all built by
GitHub Actions. Backend is FastAPI + **SQLite**, synchronous execution, no
user auth at base commit. CONTRACT3 slices (auth, workspaces/projects,
approvals, file-change proposals, agent tool loop, routing strategies, usage/
audit, integration operations, terminal sessions, SFTP browse) land in
parallel with this plan.

## Phase A — Vertical completion (in progress, CONTRACT3)

1. Auth: register/login/me/logout, PBKDF2 hashing, hashed opaque sessions,
   `EASYDEV_REQUIRE_AUTH` gate for mutating endpoints.
2. Workspaces/Projects CRUD + guarded git clone.
3. Approvals inbox; dangerous terminal/git/file-apply create approvals.
4. File-change proposals with diff, apply/reject/revert, persisted history.
5. **Agent tool loop** for OpenAI-compatible providers (`read_file`,
   `write_file`, `list_files`, `run_command`, `search_code`), step budget,
   per-tool events; native Anthropic Messages + Gemini `generateContent`
   adapters; scripted mock-tools for tests.
6. Routing strategies (priority/cheapest/capability/fastest/context/balanced),
   expanded failover classification (quota, model_unavailable,
   context_exceeded, timeout, server_error).
7. Usage records, audit logs, rate-limit middleware, SSRF guard.
8. Restart recovery: `running` tasks → `paused` + `TaskRecovered` event.
9. Integration operations: GitHub repos/branches/PRs/issues/commits/Actions,
   GitLab projects/MRs/pipelines, Cloudflare accounts/zones/DNS/Workers/Pages.
10. Terminal sessions (poll-buffer), SSH SFTP browse.
11. Frontend: auth screens, projects, approvals, integrations explorer,
    onboarding wizard, routing selector, usage/audit views.

Exit criteria: backend tests cover each slice; CI (backend/frontend/android/
windows/security) green; audit updated with new classifications.

## Phase B — PostgreSQL, Redis, workers

The SQLite + in-request execution model is the ceiling. Migration path:

1. **Repository layer first.** All SQL already funnels through
   `backend/app/db.py` helpers; introduce repository functions per entity
   (accounts, agents, tasks, events, …) so callers stop writing raw SQL.
2. **SQLAlchemy 2 + Alembic.** Define models mirroring current tables plus
   Phase A tables (users, sessions, workspaces, projects, approvals,
   file_changes, usage_records, audit_logs, schema_migrations). Generate the
   initial Alembic migration from the SQLite schema; keep SQLite as the
   dev/test dialect (`DATABASE_URL=sqlite:///...`).
3. **PostgreSQL primary.** `DATABASE_URL=postgresql+psycopg://...` in
   production/compose; data migration script copies SQLite → Postgres;
   indexes + FKs enforced; transactions around task state transitions.
4. **Redis + workers.** Task execution moves out of the HTTP request:
   API enqueues, worker processes (separate container/process) claim tasks,
   heartbeat + checkpoint per tool step, cancellation via Redis pub/sub,
   WebSocket fan-out through Redis so multiple API replicas stay consistent.
   Queue choice: Redis Streams or a small job table in Postgres first;
   adopt Celery/RQ only if scheduling needs outgrow it.
5. **Recovery semantics.** Worker crash → task checkpoint resume without
   repeating completed tool calls (idempotency keys per step).

Exit criteria: compose stack runs backend + worker + Postgres + Redis;
restart-recovery E2E test passes; SQLite still works for local single-user.

## Phase C — Execution isolation

1. Per-project workspace directories with file locking / conflict detection
   for concurrent agent edits; proposed-change flow becomes the default for
   agent writes.
2. Command execution in containers (Docker) or restricted subprocess with
   resource limits (CPU/mem/time), env isolation, network policy per agent.
3. SSH gateway hardening: host-key pinning UI, per-agent server/path/command
   grants, session recording in audit log.
4. MCP sandboxing: allowlisted commands, env filtering (done), resource
   limits, per-server permission scopes.

## Phase D — Provider depth

1. Native adapters per provider (Anthropic, Gemini done in Phase A; then
   streaming everywhere, tool-use translation tests with recorded fixtures).
2. Official OAuth/device flows where providers offer them; CLI entitlement
   detection (Claude Code/Codex/OpenCode/Gemini CLI) documented honestly —
   never treat subscription auth as API keys.
3. Model registry with capability/context/cost metadata refreshed from
   provider `/models`; usage display only where officially exposed.
4. Skills injected into agent prompts; remote catalog import with signature/
   permission review; ECC compatibility layer maintained with attribution.

## Phase E — Clients & distribution

1. Android: signed release APK/AAB via `ANDROID_KEYSTORE_*` secrets
   (workflow support landed), notifications, secure storage for session
   token, deep-link OAuth callback.
2. Windows: code signing certificate, auto-update, bundled local backend
   sidecar (PyInstaller) so the desktop app works standalone.
3. Onboarding: provider → method → auth → test → models → assign (Phase A
   wizard) polished with Playwright screenshot review; Web Design Guidelines
   audit pass; RTL regression tests.

## Phase F — Quality gates

1. Frontend component tests (Vitest) + Playwright E2E for the 20-step
   acceptance scenario (register → workspace → two accounts same provider →
   agents → delegation → simulated rate-limit failover → file change →
   approval → restart recovery).
2. Security: pip-audit blocking once deps pinned, container scanning,
   dependency review on PRs, prompt-injection test fixtures.
3. Release process: `v*` tag → release.yml builds APK/AAB/exe/msi and
   publishes a GitHub Release; changelog from conventional commits.

## Architecture target

```
Android (Capacitor) ─┐
Windows (Tauri) ─────┼─ HTTPS/WSS ─ API (FastAPI, stateless replicas)
Web (React) ─────────┘                    │
                              PostgreSQL ─┤─ durable state, checkpoints
                              Redis ──────┤─ queue, pub/sub, rate limits
                              Workers ────┘─ agent runtime, tool loop,
                                             provider adapters, failover
Execution: per-project workspace dirs, container-sandboxed commands,
           SSH gateway, MCP subprocesses with explicit permissions
Integrations: GitHub / GitLab / Cloudflare adapters, encrypted tokens,
              approval-gated destructive operations
```

Until Phase B lands, the honest description remains: single-process
FastAPI + SQLite, synchronous execution, local-first. The plan above is the
path, not the current claim.
