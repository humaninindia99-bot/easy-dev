# EASY DEV — Implementation Audit

Audit date: 2026-12-18. Base commit audited: `f0270a2` (compact UI redesign),
plus CONTRACT3 vertical slices landing in parallel at audit time (marked
**in-progress** below; not counted as implemented until merged and tested).

Classification key:

- **FULLY IMPLEMENTED AND TESTED** — real code path + automated test or CI evidence.
- **IMPLEMENTED, NOT FULLY TESTED** — real code path, no/partial automated coverage.
- **PARTIALLY IMPLEMENTED** — works for a subset; named gaps remain.
- **NOT IMPLEMENTED** — absent, placeholder, or documentation only.

## Stack as found

| Layer | Reality |
|---|---|
| Backend | Python 3.12, FastAPI, Pydantic models inline in one 820-line `backend/app/main.py`; modules: `db.py` (107), `extras.py` (575), `orchestrator.py` (79), `providers.py` (50), `policy.py` (42), `crypto.py` (30) |
| Database | **SQLite** via stdlib `sqlite3`, raw SQL, additive `ALTER TABLE` migrations. No SQLAlchemy, no Alembic, no PostgreSQL in use |
| Queue/workers | None. Tasks run synchronously inside the HTTP request |
| Frontend | React 18 + TypeScript + Vite, single `apps/web/src/App.tsx` (~1056 lines), Monaco, EN/FA RTL, cream design system |
| Android | Capacitor 6.2.4 wrapping the web build (`apps/web/android/`), debug APK built in CI |
| Windows | Tauri 2 shell (`apps/web/src-tauri/`), NSIS `.exe` + `.msi` built in CI, **unsigned** |
| Tests | 19 backend pytest tests (`tests/backend/`), no frontend tests, no E2E |
| CI (before this change) | `ci.yml` (backend+frontend+docker+gitleaks), `android.yml`, `windows.yml`, `build.yml` — all green on main as of `f1d4ee4` |

## Feature classification

### Core platform

| Feature | Class | Evidence / gaps |
|---|---|---|
| Multi-account per provider (independent records, priority, enable/disable, rename, delete) | FULLY IMPLEMENTED AND TESTED | `backend/app/main.py` `/api/accounts*`, `test_two_accounts_same_provider_and_secret_never_returned` |
| Credential encryption at rest (Fernet), never returned by API | FULLY IMPLEMENTED AND TESTED | `backend/app/crypto.py`, secret-absence assertions in tests. Dev fallback key if `EASYDEV_SECRET_KEY` unset (warned) |
| Provider registry (11 AI + GitHub/GitLab/Cloudflare) | FULLY IMPLEMENTED AND TESTED | `backend/app/providers.py`, `test_health_and_providers` |
| Model discovery / connection test | PARTIALLY IMPLEMENTED | Real OpenAI-compatible `GET {base}/models` in `orchestrator.test_account`; Anthropic/Gemini native shapes not used; Meta Muse has no base URL (honest empty) |
| Chat execution | PARTIALLY IMPLEMENTED | Single-shot OpenAI-compatible `POST /chat/completions` in `orchestrator.chat`; **no tool-calling loop** (agents cannot yet read/write files themselves), no streaming, no native Anthropic/Gemini adapters. CONTRACT3 in-progress |
| Mock provider | FULLY IMPLEMENTED AND TESTED | Explicit `mock://` / `mock-*` test double, labelled in responses; not reachable as a real provider |
| OAuth (GitHub/GitLab/Google PKCE start + exchange) | IMPLEMENTED, NOT FULLY TESTED | `/api/oauth/{provider}/start|exchange` in `main.py`; PKCE start tested, exchange never run against live providers; requires user-registered client IDs; frontend callback exchange not wired |
| Email/password provider login | NOT IMPLEMENTED (by policy) | Never collected; official OAuth/API-key only. Correct per provider terms |
| User auth for EASY DEV itself (register/login/sessions) | NOT IMPLEMENTED at base; CONTRACT3 in-progress | No users/sessions tables at `f0270a2`; API is open (local single-user assumption) |
| Workspaces / Projects entities | NOT IMPLEMENTED at base; CONTRACT3 in-progress | No tables/endpoints; "workspace" is a filesystem root only |
| Approvals inbox | NOT IMPLEMENTED at base; CONTRACT3 in-progress | Dangerous actions use an `approved=true` boolean, no persisted approval workflow |
| Usage records / audit log tables | NOT IMPLEMENTED at base; CONTRACT3 in-progress | Analytics aggregates events only; no per-run token/cost records |
| Rate limiting, SSRF guard | NOT IMPLEMENTED at base; CONTRACT3 in-progress | Provider `base_url` is user-supplied and fetched without private-IP checks |
| Restart recovery | PARTIALLY IMPLEMENTED | State persists in SQLite, but tasks stuck in `running` after a crash are not reconciled at base; CONTRACT3 in-progress |

### Agents & orchestration

| Feature | Class | Evidence / gaps |
|---|---|---|
| 12 default agents + custom agents, per-agent account/model/instructions | FULLY IMPLEMENTED AND TESTED | `providers.DEFAULT_AGENTS`, `/api/agents*`, `test_twelve_default_agents_and_messaging_delegation`. 13th agent (AI Infrastructure) is CONTRACT3 in-progress |
| Agent messaging (persisted, task-linked) | FULLY IMPLEMENTED AND TESTED | `/api/messages`, delegation test. Messages are created by API/delegation calls, not autonomously by agents mid-run |
| Delegation with depth cap (5), dependencies, pause/resume/cancel/retry | FULLY IMPLEMENTED AND TESTED | `test_task_dependency_block_pause_cancel_retry`, delegation test |
| Workflows (seeded PLAN→…→DELIVERY, chained tasks) | FULLY IMPLEMENTED AND TESTED | `test_workflow_run_with_mock_account`; sequential only, no parallel execution |
| Failover on rate-limit/auth/outage with context preservation | FULLY IMPLEMENTED AND TESTED | `test_rate_limit_failover_to_second_account_resumes_task`, `test_failover_disabled_does_not_switch`. Classification limited to rate_limit/auth/outage/unknown; routing is priority-only (strategies are CONTRACT3 in-progress) |
| Execution budgets / timeouts / loop prevention | PARTIALLY IMPLEMENTED | Delegation depth cap exists; no token/cost budgets, no per-task timeout enforcement |
| Agent tool use (read/write files, run commands) | NOT IMPLEMENTED at base; CONTRACT3 in-progress | The single biggest product gap: agents produce text, they do not yet act on the repo |
| Memory layers + search + project isolation | FULLY IMPLEMENTED AND TESTED | `/api/memory*`, `test_memory_isolation_and_search`; keyword search only, no embeddings |
| Events (persisted) + WebSocket stream | FULLY IMPLEMENTED AND TESTED | `/api/events`, `/ws/events`; payloads are ad-hoc, no user/workspace/project IDs on events |

### Integrations

| Feature | Class | Evidence / gaps |
|---|---|---|
| GitHub/GitLab/Cloudflare token connect + real verify | FULLY IMPLEMENTED AND TESTED (storage/verify) | `/api/integrations*`, token-encryption test; verify calls real `/user`, `/api/v4/user`, `/user/tokens/verify` |
| GitHub repo/PR/issue/Actions operations | NOT IMPLEMENTED at base; CONTRACT3 in-progress | No repo browsing or PR creation from EASY DEV yet |
| GitLab projects/MRs/pipelines | NOT IMPLEMENTED at base; CONTRACT3 in-progress | — |
| Cloudflare zones/DNS/Workers/Pages | NOT IMPLEMENTED at base; CONTRACT3 in-progress | — |
| Multiple integration accounts | FULLY IMPLEMENTED AND TESTED | Same multi-account table pattern as AI accounts |

### Workspace, terminal, SSH

| Feature | Class | Evidence / gaps |
|---|---|---|
| File tree/read/write with traversal guard | FULLY IMPLEMENTED AND TESTED | `/api/workspace/*`, `test_workspace_traversal_rejected_and_roundtrip` |
| Monaco editor wired to file API | IMPLEMENTED, NOT FULLY TESTED | `apps/web/src/App.tsx`; no frontend tests |
| Proposed changes / diff approve-reject-revert | NOT IMPLEMENTED at base; CONTRACT3 in-progress | Writes are direct |
| Git status/log/diff/commit (approved) | FULLY IMPLEMENTED AND TESTED | `test_git_status_log_diff_commit_on_temp_repo`; no branch/push/pull UI |
| Terminal one-shot run + dangerous-command policy + hooks | FULLY IMPLEMENTED AND TESTED | `test_dangerous_command_rejected_and_safe_runs`, hook tests. Synchronous subprocess, 30s cap |
| Interactive terminal sessions (PTY, streaming) | NOT IMPLEMENTED at base; CONTRACT3 in-progress (poll-buffer sessions) | No PTY |
| SSH profiles (encrypted) + exec via paramiko + policy | IMPLEMENTED, NOT FULLY TESTED | Policy rejection tested; no live-server test; host keys fail closed via known_hosts |
| Remote file browsing (SFTP) | NOT IMPLEMENTED at base; CONTRACT3 in-progress | — |
| Sandboxing (Docker/container isolation for agent commands) | NOT IMPLEMENTED | Commands run as the backend user; policy + approval only |

### Skills, MCP, hooks

| Feature | Class | Evidence / gaps |
|---|---|---|
| Skills catalog (30 built-ins), install/enable/delete/assign, SKILL.md import | FULLY IMPLEMENTED AND TESTED | `backend/app/extras.py`, catalog + preset tests |
| Skills actually injected into agent prompts | PARTIALLY IMPLEMENTED | Assignments stored; prompt assembly does not yet include skill content systematically |
| Remote skills marketplace / updates | NOT IMPLEMENTED | Local catalog + manual import only |
| MCP config + permission gate | FULLY IMPLEMENTED AND TESTED | `test_skills_mcp_and_ssh` |
| MCP stdio execution (initialize/tools/list/tools/call) | FULLY IMPLEMENTED AND TESTED | `test_mcp_stdio_tools_list_and_call` against a real tiny stdio server; one-shot spawn per request, unsandboxed |
| Hooks + 8 security presets, enforced on terminal/file-write | FULLY IMPLEMENTED AND TESTED | `test_hook_blocks_terminal_and_file_write`, `test_hook_presets_install_and_block` |

### Clients & delivery

| Feature | Class | Evidence / gaps |
|---|---|---|
| Web UI (compact cream design, bottom nav, Connect view, EN/FA RTL, dark/light) | IMPLEMENTED, NOT FULLY TESTED | Builds in CI; no component/E2E tests, no Playwright screenshots yet |
| Android debug APK via Actions | FULLY IMPLEMENTED AND TESTED (CI) | Green run on `f1d4ee4`; artifact `easy-dev-debug-apk` |
| Android release APK/AAB + signing | PARTIALLY IMPLEMENTED (this change) | `android-build.yml` now builds AAB + release APK; signing only if `ANDROID_KEYSTORE_*` secrets are set, otherwise unsigned |
| Android native features (notifications, secure storage) | NOT IMPLEMENTED | Capacitor WebView shell; backend URL in Settings; secrets never stored on device |
| Windows exe/msi via Actions | FULLY IMPLEMENTED AND TESTED (CI) | Green run on `f1d4ee4`; **unsigned**, SmartScreen warns |
| Backend bundled in Android/Windows apps | NOT IMPLEMENTED | Both apps connect to a separately running backend |
| Docker Compose stack | IMPLEMENTED, NOT FULLY TESTED | `docker-compose.yml` + `infrastructure/`; backend+web default, Postgres/Redis behind `scale` profile, **not used by the backend** |
| PostgreSQL / Redis / Alembic / workers | NOT IMPLEMENTED | Target architecture only; see MASTER_IMPLEMENTATION_PLAN.md |
| GitHub Actions split (backend/frontend/android/windows/security/release) | IMPLEMENTED (this change), CI verification pending push | Replaces `ci.yml`/`android.yml`/`windows.yml`/`build.yml` to avoid duplicate heavy builds |

## What is mocked or fake

- Mock provider (`mock://`) — explicit test double, labelled, used by tests and
  failover simulation. Not presented as a real provider.
- Nothing else returns hardcoded success: provider tests, integration verify,
  MCP, SSH policy, git and terminal paths all execute real code and surface
  real errors. OAuth exchange and SSH exec are real code without live
  end-to-end verification (credentials/server required).

## Top gaps by product impact

1. **Agent tool loop** — agents must read/write/search/run to be an engineering
   team, not text generators. (CONTRACT3 in-progress)
2. **Auth + workspaces/projects + approvals** — required before any multi-user
   or hosted use. (CONTRACT3 in-progress)
3. **Integration operations** — GitHub/GitLab/Cloudflare beyond token verify.
   (CONTRACT3 in-progress)
4. **PostgreSQL + workers** — synchronous in-request execution does not scale
   to long multi-agent runs.
5. **Signed releases + bundled/local backend** — distribution quality.
6. **Frontend/E2E tests** — UI regressions currently caught only by typecheck.
