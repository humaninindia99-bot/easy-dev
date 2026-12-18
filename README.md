# EASY DEV

**Your AI Engineering Team. One Workspace.**

EASY DEV is a **real AI coding agent platform** in the class of OpenCode,
Claude Code, and Codex: open a project, start a coding session, and the agent
reads and searches real files, plans, modifies code through a tool execution
loop, runs terminal commands and tests, shows diffs, and asks for approval.

Its differentiator is the layer on top of that engine: instead of one
credential per provider, you connect **multiple independent AI accounts you
control** (several OpenAI, Anthropic, Gemini, OpenRouter, local Ollama, …)
and assign them to a team of specialised agents — architect, backend,
frontend, security, QA, reviewer, and more — that message each other,
delegate subtasks, share project context, and hand work over to another
connected account, preserving the session, when one is rate-limited or
unavailable. The router selects **provider + account + model**, not just a
model.

Architecture reference and honest gap analysis:
[docs/OPENCODE_ARCHITECTURE_ANALYSIS.md](docs/OPENCODE_ARCHITECTURE_ANALYSIS.md).
Inspired by OpenCode, Claude Code, OpenAI Codex, and Cursor. Not affiliated
with any of them.

> **Status: early development (Phases 1–9 implemented in one build, not
> production-ready).** This repository is being built in the open, phase by
> phase. The table below states honestly what exists, what is partial, and
> what is not built yet. Nothing here should be treated as production-ready
> until the acceptance criteria in [docs/ROADMAP.md](docs/ROADMAP.md) are met
> and tests pass in CI. Per-phase detail and limitations:
> [docs/PHASES.md](docs/PHASES.md).

## Feature status

| Area | Status | Notes |
|---|---|---|
| Application shell (React + TypeScript + Vite, Monaco) | 🟡 Phase 1 | Single-page shell: sidebar, task board, agent activity, terminal panel; EN/FA with true RTL, dark/light |
| Backend API (FastAPI, SQLite, WebSocket events) | 🟡 Phase 1 | See the API contract in [docs/CONTRACT.md](docs/CONTRACT.md) |
| AI provider registry | 🟡 Phase 2 | OpenAI, Anthropic, Google Gemini, OpenRouter, xAI, DeepSeek, Mistral, Meta Muse, Ollama, LM Studio, custom OpenAI-compatible |
| Multiple accounts per provider | 🟡 Phase 2 | API-key accounts; credentials encrypted at rest (Fernet), never returned by the API |
| OAuth account connection (PKCE) | 🟡 Phase 9 | Generic authorization-code + PKCE flow for GitHub/GitLab/Google (`/api/oauth/{provider}/start|exchange`). Requires **your own registered OAuth app client ID** (and secret where the provider demands one); no client IDs are bundled. See [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) |
| Model discovery / connection test | 🟡 Phase 2 | OpenAI-compatible `GET {base_url}/models`; mock provider for tests |
| Default agent team (12 agents) | 🟡 Phase 3 | Seeded agents, custom agents, per-agent account/model/instructions |
| Agent-to-agent messaging & delegation | 🟡 Phase 3 | Persisted event log, delegation depth cap (5), per-task step budget |
| Intelligent failover | 🟡 Phase 4 | On rate-limit/auth failure, classify the error and continue on the next compatible enabled account by priority, preserving task context. Can be disabled |
| Model router policies | 🔴 Planned | Phase 4+; per-agent/per-task selection first |
| Skills catalog + manager | 🟡 Phase 5 | Built-in catalog of 24 skills (ECC-inspired originals: planner, security-reviewer, autonomous-loops, verification-loop, continuous-learning, api-design, docker-patterns, …) embedded in the backend; install from catalog or SKILL.md content, enable/disable, delete, assign per agent. No remote marketplace yet |
| MCP execution | 🟡 Phase 5 | Stdio MCP servers actually spawn (only when enabled **and** permission-granted): JSON-RPC `initialize` + `tools/list` + `tools/call`, 15s timeout, process killed after, audit events. Treat servers as untrusted code; no OS-level sandbox yet |
| Hooks / project rules | 🟡 Phase 5 | `before_terminal` / `before_file_write` hooks with `log` or `block_pattern` actions; a pattern match returns 403 and is audit-logged |
| GitHub / GitLab / Cloudflare connections | 🟡 Phase 2+9 | Token-based, verified against each provider's official API, plus OAuth PKCE for GitHub/GitLab/Google. See [docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) |
| Workspace files + terminal | 🟡 Phase 6 | Path-traversal-guarded file API; terminal runs require approval for dangerous commands and are audit-logged. Synchronous subprocess, not a persistent PTY |
| Git integration | 🟡 Phase 6 | Status, log, diff, and commit (explicit approval required) via API/UI. No branch/merge/push UI yet |
| SSH execution | 🟡 Phase 7 | Server profiles with allowed paths plus real command execution via paramiko, under the same dangerous-command policy + approval + audit as the local terminal. Credentials never returned. No remote file browser/PTY yet |
| Memory layers | 🟡 Phase 8 | User/project/agent/task/team scopes with search and project isolation (project search returns only that project + user scope). Keyword search, not embeddings |
| Analytics | 🟡 Phase 8 | Tasks by status, events by type, accounts by provider, agent/message/failover counts from the local event log. Provider usage quotas only where officially exposed — not invented |
| Workflows | 🟡 Phase 8 | Reusable step workflows; built-in PLAN→ARCHITECTURE→IMPLEMENTATION→TESTING→REVIEW→SECURITY→DELIVERY chain creates and runs ordered tasks via the orchestrator |
| Task lifecycle | 🟡 Phase 8 | Pause/resume/cancel/retry, `depends_on` dependencies (run returns 409 until dependencies complete) |
| PostgreSQL / Redis | 🔴 Planned | SQLite is the default today; compose profiles exist for the future scale-out path |
| Android app (Capacitor) | 🟡 Phase 9 | Same web UI in a native shell; **debug-signed APK** built by GitHub Actions on every push to `main`. Not a Play Store release. Backend is **not bundled** — set the server URL in Settings |
| Windows app (Tauri) | 🟡 Phase 9 | Same web UI in a Tauri 2 desktop shell; NSIS `.exe` + `.msi` installers built by GitHub Actions on every push to `main`. **Unsigned** (SmartScreen warning expected). Backend is **not bundled** yet |

Legend: 🟢 done · 🟡 in progress / partial · 🔴 not built yet.

## Architecture

```mermaid
flowchart TB
    subgraph Client["Web app — React + TypeScript + Vite"]
        UI["Workspace shell<br/>agents · tasks · accounts · integrations<br/>skills · MCP · servers · terminal"]
        Monaco["Monaco editor"]
    end

    subgraph Backend["Backend — Python 3.12 + FastAPI"]
        API["REST API"]
        WS["WebSocket event stream"]
        Orch["Orchestrator<br/>delegation · failover · budgets"]
        Providers["Provider registry<br/>OpenAI-compatible adapters"]
        Services["Service integrations<br/>GitHub · GitLab · Cloudflare"]
        Vault["Credential vault<br/>Fernet encryption at rest"]
    end

    DB[("SQLite<br/>accounts · agents · tasks<br/>messages · events")]
    AI["User-connected AI accounts<br/>multiple accounts per provider"]
    SVC["GitHub / GitLab / Cloudflare APIs"]
    Local["Local workspace files<br/>guarded terminal"]

    UI -->|HTTP| API
    UI -->|live events| WS
    Monaco --> API
    API --> Orch
    API --> Providers
    API --> Services
    API --> Vault
    Orch --> Providers
    Providers --> AI
    Services --> SVC
    API --> DB
    Orch --> DB
    API --> Local
```

More detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) ·
[docs/PROVIDERS.md](docs/PROVIDERS.md) ·
[docs/INTEGRATIONS.md](docs/INTEGRATIONS.md) ·
[docs/ROADMAP.md](docs/ROADMAP.md) ·
[docs/PHASES.md](docs/PHASES.md)

## Screenshots

_Screenshots will be added once the Phase 1 shell is visually stable. No
mockups are presented as real UI._

## Quick start (local development)

Prerequisites: Python 3.12+, Node.js 20+.

```bash
# 1. Backend
cd backend
python3.12 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp ../.env.example ../.env   # then set a real EASYDEV_SECRET_KEY
uvicorn app.main:app --reload --port 8000
```

> If the backend package layout differs in your checkout, check
> `backend/README.md` / `docs/CONTRACT.md` for the exact entrypoint module.
> The Docker entrypoint in `infrastructure/` auto-detects the common layouts.

```bash
# 2. Frontend (new terminal)
cd apps/web
npm install
npm run dev
```

Open the Vite URL it prints (default `http://localhost:5173`). The frontend
talks to the backend at `http://localhost:8000` and shows an explicit offline
banner if the backend is unreachable — it never fakes success.

## Docker

```bash
cp .env.example .env   # set EASYDEV_SECRET_KEY first
docker compose up --build
```

This starts the backend (port 8000) and the web app (port 8080).
PostgreSQL and Redis are available behind an opt-in profile for the future
scale-out path — the current backend does not require them:

```bash
docker compose --profile scale up --build
```

See [infrastructure/README.md](infrastructure/README.md).

## Connecting accounts

### AI providers

Add accounts from **AI Accounts** in the UI. You can connect several accounts
from the same provider and assign different accounts/models to different
agents. API keys are encrypted at rest and are never returned by the API or
written to logs.

An API key, an OAuth token, and a CLI subscription (Claude Code, Codex,
Gemini CLI, …) are **not interchangeable**. EASY DEV only uses authentication
methods each provider officially offers, and never bypasses MFA, CAPTCHA,
rate limits, or subscription restrictions. Details and current limitations:
[docs/PROVIDERS.md](docs/PROVIDERS.md).

### GitHub, GitLab, and Cloudflare

From **Integrations** you can connect:

- **GitHub** — fine-grained personal access token (or GitHub App, planned),
  verified via `GET /user`.
- **GitLab** — personal/project access token, verified via `GET /api/v4/user`
  (self-managed instances supported via custom base URL).
- **Cloudflare** — API token, verified via
  `GET /client/v4/user/tokens/verify`.

Use least-privilege scopes — recommended scopes are listed in
[docs/INTEGRATIONS.md](docs/INTEGRATIONS.md). Tokens are encrypted at rest
and never returned by the API.

## How failover works

When an agent's account returns a rate-limit, quota, or authentication error,
the orchestrator classifies the failure, picks the next compatible enabled
account you have connected (by your priority order), transfers the task
context — original task, progress, messages, modified files, remaining
subtasks — and continues. You are notified of the switch, and you can turn
automatic failover off. EASY DEV never creates accounts or circumvents
provider limits; it only moves work between accounts you connected.

## Repository layout

```
easy-dev/
├── apps/web/            # React + TypeScript + Vite frontend
├── backend/             # FastAPI backend (providers, agents, orchestrator)
├── docs/                # Architecture, roadmap, providers, integrations
├── infrastructure/      # Dockerfiles, nginx, compose notes
├── integrations/        # ECC and CLI integration notes
├── skills/              # SKILL.md definitions and examples
├── agents/              # Default agent team definitions
├── tests/               # Cross-cutting tests
├── docker-compose.yml
└── .github/workflows/   # CI and release builds (GitHub Actions)
```

## Building with GitHub Actions

Every push to `main` runs the split workflows: [Backend CI](.github/workflows/backend-ci.yml) (pytest, byte-compile lint, Docker build), [Frontend CI](.github/workflows/frontend-ci.yml) (typecheck + build + artifact), [Android APK](.github/workflows/android-build.yml) (debug APK + release AAB/APK; signed only if `ANDROID_KEYSTORE_*` secrets are set), [Windows app](.github/workflows/windows-build.yml) (`.exe` + `.msi`), and [Security](.github/workflows/security.yml) (gitleaks + pip-audit). Tagging `v*` runs [Release](.github/workflows/release.yml), which builds APK/AAB/Windows once and attaches them to a GitHub Release.

## Android app (APK)

The web UI is wrapped with [Capacitor](https://capacitorjs.com) as a native
Android app (`com.easydev.app`). GitHub Actions builds an installable
**debug APK** on every push to `main`:

1. Open the repository's **Actions** tab → **Android APK** workflow → latest
   run, and download the **`easy-dev-debug-apk`** artifact (a zip containing
   `app-debug.apk`). Tagged releases (`v*`) also attach the APK to the
   GitHub Release.
2. Copy the APK to your phone and open it. Android will ask you to allow
   installing unknown apps for your browser/file manager — allow it, then
   install. (Debug APKs are signed with the shared Android debug key, so
   they install fine for personal use but are not Play Store releases. A
   properly signed release build needs a private keystore kept as a CI
   secret; that is not set up yet.)
3. The app needs a running EASY DEV backend. On a phone, `localhost` is the
   phone itself — it does **not** reach a backend on your computer. Open
   **Settings → Backend server URL** in the app and enter either:
   - your computer's LAN address, e.g. `http://192.168.1.10:8000`
     (phone and computer on the same Wi-Fi; start the backend with
     `uvicorn app.main:app --host 0.0.0.0 --port 8000`), or
   - the URL of a deployed backend, e.g. `https://your-server.example.com`.

   Plain `http://` LAN addresses are allowed by the app
   (`usesCleartextTraffic`); prefer HTTPS for anything beyond your home
   network.

## Windows app

The same web UI also ships as a native Windows desktop app built with
[Tauri 2](https://tauri.app) (`apps/web/src-tauri`, identifier
`com.easydev.app`). GitHub Actions builds **NSIS `.exe` and `.msi`
installers** on every push to `main`:

1. Open the repository's **Actions** tab → **Windows app** workflow → latest
   run, and download the **`easy-dev-windows`** artifact (a zip containing
   the `.exe` and `.msi` installers). Tagged releases (`v*`) also attach
   both installers to the GitHub Release.
2. Run the `.exe` (per-user install, no admin needed) or the `.msi`.
   The installers are **not code-signed yet** — there is no signing
   certificate in CI, and we do not fake one — so Windows SmartScreen will
   show "Windows protected your PC" on first run. Click **More info →
   Run anyway** to install. A signed build needs a code-signing
   certificate kept as a CI secret; that is not set up yet.
3. The app needs a running EASY DEV backend. If the backend runs on the
   same PC, the default `http://localhost:8000` works as-is. Otherwise open
   **Settings → Backend server URL** in the app and enter your server's
   address, e.g. `http://192.168.1.10:8000` or
   `https://your-server.example.com`.

For local desktop development (Rust toolchain required):
`cd apps/web && npm install && npm run tauri dev`.

## Security

Security is a first-class requirement: encrypted credentials, permission
boundaries per agent, approval for dangerous commands, audit events, and
least-privilege tokens. Please read [SECURITY.md](SECURITY.md) before
reporting issues, and never commit secrets — `.env` is git-ignored and
`.env.example` contains placeholders only.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Research first, define interfaces,
implement, test, review, document — and never report placeholder
functionality as complete.

## License

[MIT](LICENSE)
