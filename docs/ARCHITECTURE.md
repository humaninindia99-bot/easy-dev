# EASY DEV — Architecture

Status: phases 1–9 foundation plus CONTRACT3 vertical slices in progress.
For what actually works today see
[IMPLEMENTATION_AUDIT.md](IMPLEMENTATION_AUDIT.md); for where this is going
(PostgreSQL/Redis/workers, execution isolation, signed releases) see
[MASTER_IMPLEMENTATION_PLAN.md](MASTER_IMPLEMENTATION_PLAN.md).

**Current reality, stated plainly:** single-process FastAPI + SQLite,
synchronous in-request task execution, Capacitor Android (debug APK) and
Tauri Windows (unsigned installers) shells connecting to a separately
running backend. PostgreSQL/Redis/Alembic and background workers are the
target architecture, not the current one.

## Design principles

1. **User-owned.** Users connect their own AI/service accounts and
   infrastructure. EASY DEV orchestrates; it does not resell access or pool
   other people's subscriptions.
2. **Agents as a team, not chat windows.** Agents message, delegate, review,
   and hand over work through a persisted event system.
3. **Failover without context loss.** When an account is rate-limited or
   unavailable, work continues on another user-connected account with the
   task context intact.
4. **Security boundaries first.** Credentials encrypted and isolated,
   per-agent permissions, approval-gated execution, full audit trail.
5. **Honest integrations.** Only officially documented provider interfaces;
   no fake auth, no invented APIs, no limit circumvention.
6. **Independently testable modules.** Providers, orchestrator, router,
   skills, MCP, terminal, SSH, and memory are separate concerns with a mock
   provider for tests that spend no real credits.

## System overview

```mermaid
flowchart TB
    subgraph Client["Web app — React + TypeScript + Vite"]
        Shell["App shell: sidebar · workspace · activity · terminal<br/>EN/FA true RTL · dark/light"]
        Editor["Monaco editor"]
    end

    subgraph Backend["Backend — Python 3.12 + FastAPI"]
        API["REST API"]
        WS["WebSocket /ws/events"]
        Orch["Orchestrator<br/>delegation · budgets · failover"]
        Router["Model/account selection<br/>priority + compatibility"]
        Providers["Provider registry & adapters"]
        Services["Service integrations"]
        Exec["Execution gateway<br/>workspace files · terminal · SSH"]
        Vault["Credential vault (Fernet)"]
    end

    DB[("SQLite (default)<br/>accounts · agents · tasks · messages · events")]
    AI["AI providers<br/>user-connected accounts"]
    SVC["GitHub · GitLab · Cloudflare"]
    Host["Local workspace / SSH servers"]

    Shell --> API
    Shell --> WS
    Editor --> API
    API --> Orch --> Router --> Providers --> AI
    API --> Services --> SVC
    API --> Exec --> Host
    API --> Vault
    API --> DB
    Orch --> DB
```

## Components

### Frontend (`apps/web/`)

React + TypeScript + Vite, plain-CSS design system, Monaco via
`@monaco-editor/react`, English/Persian with a true RTL layout toggle,
dark/light themes. Single-page shell:

- **Left:** workspace switcher; Projects, Agents, AI Accounts, Integrations
  (GitHub/GitLab/Cloudflare), Skills, MCP, Servers, Tasks, Settings.
- **Center:** task board, agent conversations, code editor wired to the
  workspace file API.
- **Right:** live agent activity and event stream.
- **Bottom:** integrated terminal panel calling the guarded terminal API.

If the backend is unreachable the UI shows an explicit offline banner; it
never fabricates success states.

### Backend (`backend/`)

Python 3.12 + FastAPI. SQLite by default (`DATABASE_PATH`) through a stdlib
`sqlite3` repository layer — zero external services needed to run locally.
PostgreSQL/Redis are the planned scale-out path (compose `scale` profile),
not a current dependency.

Key modules (current + planned):

| Module | Responsibility | Phase |
|---|---|---|
| `api` | REST endpoints + WebSocket event stream | 1 |
| `providers` | Provider registry, adapters, model discovery, connection tests | 2 |
| `accounts` | Multi-account management, encrypted credential storage | 2 |
| `integrations` | GitHub/GitLab/Cloudflare token verification + API access | 2 |
| `agents` | Agent definitions, defaults, custom agents | 3 |
| `orchestrator` | Task execution, delegation, messaging, budgets, failover | 3–4 |
| `model_router` | Routing policies, fallback chains, cost/context checks | 4 |
| `skills` | SKILL.md import, assignment, (marketplace later) | 5 |
| `mcp` | MCP server config, permissions, health | 5 |
| `workspace` / `terminal` / `git` | Guarded files, approved commands, Git | 6 |
| `ssh` | Server profiles, remote execution gateway | 7 |
| `memory` | User/project/agent/task/team memory layers | 8 |
| `security` | Encryption, permission checks, audit, command policy | all |

### Provider layer

A registry describes each provider (`id`, name, kind `ai|service`,
supported auth types, default base URL, model hints). Adapters implement
connection testing and model discovery — for OpenAI-compatible providers via
`GET {base_url}/models` — and chat/tool execution behind a common interface
so the orchestrator never depends on a vendor SDK directly. Multiple
accounts per provider are first-class records with label, priority,
enabled flag, health, and last-success tracking.

Auth reality is documented in [PROVIDERS.md](PROVIDERS.md): API keys work
today; OAuth requires an officially registered app per provider; CLI
subscriptions are not API credentials.

### Orchestration engine

- **Tasks** have status, priority, assignee, dependencies, and a step budget.
- **Delegation** creates subtasks/messages between agents with a maximum
  depth of 5 to prevent circular delegation and runaway token spend.
- **Messages** between agents (review requests, findings, handover,
  escalation) are persisted with identity, timestamp, task ID, and context.
- **Events** (`TaskCreated`, `TaskDelegated`, `AgentMessageSent`,
  `AccountRateLimited`, `ModelFallbackStarted/Completed`, `FileModified`,
  `CommandExecuted`, `ApprovalRequested/Granted`, `TaskCompleted/Failed`, …)
  are persisted in SQLite and streamed over WebSocket, giving restart
  recovery and a full audit trail.

### Failover

```mermaid
sequenceDiagram
    participant A as Agent (account 1)
    participant O as Orchestrator
    participant B as Agent (account 2)
    A->>O: request fails (429 / quota / auth)
    O->>O: classify failure
    O->>O: select next compatible enabled account by priority
    O->>B: transfer task context (task, progress, messages, files, remaining steps)
    B->>O: continue execution
    O-->>A: event: ModelFallbackCompleted (user notified)
```

Failure classes are distinguished honestly: known quota exhaustion, HTTP
rate limiting, temporary provider outage, authentication expiration, and
unknown. EASY DEV does not claim to know remaining subscription quota when
a provider does not expose it. Failover only ever moves work between
accounts the user connected, and can be disabled
(`auto_failover=false`).

### Execution gateway

All side effects go through controlled gateways, never directly from model
output:

- **Workspace files:** path-traversal-guarded read/write inside an allowed
  root.
- **Terminal:** dangerous commands denied unless explicitly approved;
  every run is audit-logged.
- **SSH (Phase 7):** per-server/per-agent allowed paths and command
  policies; credentials never exposed to the model; destructive or
  production-impacting operations require approval.

### Security architecture

- Credentials encrypted at rest with Fernet (`EASYDEV_SECRET_KEY`); never in
  API responses, frontend JS, or logs. Development fallback key is warned.
- Per-agent tool/account/path permissions; agents cannot self-escalate.
- Least-privilege integration tokens ([INTEGRATIONS.md](INTEGRATIONS.md)).
- Untrusted-input handling for repo files, terminal output, web content,
  MCP responses, and third-party skills (prompt-injection defence).
- Secret scanning in CI; `.env` git-ignored; placeholders only in
  `.env.example`.

See [../SECURITY.md](../SECURITY.md).

## Data model (core entities)

`providers` (registry) · `accounts` (provider, label, auth type, encrypted
secret, priority, enabled, health) · `agents` (identity, instructions,
account, model, skills, permissions) · `tasks` (status, assignee, parent,
budget) · `messages` (from/to agent, task, kind, body) · `events`
(type, payload, timestamp) · `integrations` (kind, label, encrypted token)
· `skills` + assignments · `mcp_servers` · `ssh_servers` (allowed paths).

## Deployment

Local: backend on `:8000`, Vite dev server for the web app.
Docker: `docker compose up --build` (web on `:8080`, backend on `:8000`,
SQLite in a named volume). CI/CD: GitHub Actions runs tests, builds the web
bundle as a downloadable artifact, and builds both Docker images; `v*` tags
run the release build. See [../infrastructure/README.md](../infrastructure/README.md).

## Known limitations (Phases 1–4)

- No production OAuth flows yet (token/API-key connection only).
- SQLite single-node storage; no multi-user RBAC yet.
- MCP is configuration + permission records; sandboxed execution is Phase 5.
- SSH is server profiles; the remote execution gateway is Phase 7.
- No registry publishing for Docker images yet.
