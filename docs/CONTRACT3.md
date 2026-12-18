# EASY DEV — Platform Rebuild Contract (vertical slices, one push)

Existing: FastAPI+SQLite backend (19 tests), React/Vite/Capacitor/Tauri, CI+Android+Windows green.
Do NOT throw away. Extend with real vertical features. Honest classification in audit.

## Backend A (core platform) — backend/, tests/backend/
- Auth: POST /api/auth/register {email,password,name}, POST /api/auth/login, GET /api/auth/me,
  POST /api/auth/logout. PBKDF2-HMAC-SHA256 password hashing (stdlib), opaque session token
  (hashed at rest), Authorization: Bearer. Auth optional for existing local endpoints? Add
  EASYDEV_REQUIRE_AUTH env: when true, mutating endpoints require valid session; default false for
  local single-user, documented. /api/auth/me requires token.
- Workspaces/Projects: CRUD /api/workspaces, /api/projects {workspace_id,name,path?,repo_url?},
  POST /api/projects/{id}/clone (git clone into workspace root, guarded), GET project detail.
- Approvals: POST/GET /api/approvals, POST /api/approvals/{id}/approve|reject. Terminal dangerous
  command + git commit + file-change apply create approval requests when not pre-approved.
- File changes: POST /api/workspace/propose {path,content,agent_id?} -> diff stored;
  GET /api/file-changes, POST /api/file-changes/{id}/apply|reject|revert. History persisted.
- Agent tool loop: orchestrator run supports tool calling for OpenAI-compatible providers:
  tools read_file, write_file(propose or direct per permission), list_files, run_command(approved policy),
  search_code. Loop max steps (budget), each tool call event + message. Mock provider supports a
  scripted tool sequence for tests (mock-tools). Native adapters: Anthropic Messages API and
  Gemini generateContent translation in providers module (real HTTP, tested with mocked transport/unit).
- Routing strategies: settings routing_strategy: priority|cheapest|capability|fastest|context|balanced;
  account fields cost_per_1k, capability_score, context_window, avg_latency_ms updated on test/run.
  Failover classification expanded: quota, model_unavailable, context_exceeded, timeout, server_error.
- Usage records + audit: usage_records table written per run (tokens if provider returns usage),
  GET /api/audit-logs, GET /api/usage. Rate-limit middleware (per-IP token bucket, env configurable).
  SSRF guard: block private/metadata IPs for provider base_url unless EASYDEV_ALLOW_PRIVATE_ENDPOINTS=1
  (Ollama/LMStudio localhost allowed explicitly).
- Recovery: on startup, tasks stuck in running -> status paused + event TaskRecovered; POST /api/tasks/{id}/resume works.
- DB: keep SQLite default; add DATABASE_URL support note + SQLAlchemy? NO risky rewrite: implement
  repository functions in db.py cleanly, add Alembic-style migration version table (schema_migrations)
  and docs explaining Postgres path. Honest in audit: Postgres NOT yet primary.
- 13th agent AI Infrastructure Engineer seeded.
Tests for all above.

## Backend B (integrations+execution) — backend/app/integrations_ops.py + routes registration via main.py minimal hook?
Coordinate: Backend A owns main.py. B creates backend/app/integrations_ops.py with APIRouter `router`
and B must NOT edit main.py; A imports router if present (try/except). Similarly execution_ops.py.
- GitHub ops via stored integration token: GET /api/integrations/{id}/github/repos,
  /github/repos/{owner}/{repo}/branches|pulls|issues|commits, POST .../pulls, POST .../issues,
  GET /api/integrations/{id}/github/actions (workflow runs). Real api.github.com calls, errors surfaced.
- GitLab: /gitlab/projects, /gitlab/projects/{id}/merge_requests|pipelines|branches, POST merge_requests.
- Cloudflare: /cloudflare/accounts|zones, /cloudflare/zones/{id}/dns_records GET/POST(approval for delete),
  /cloudflare/workers, /cloudflare/pages. Real api.cloudflare.com/client/v4.
- Terminal sessions: POST /api/terminals {cwd} spawn shell subprocess, POST /api/terminals/{id}/input,
  GET /api/terminals/{id}/output (poll buffer), DELETE kill. Audit + dangerous policy on input lines.
- SSH: POST /api/ssh-servers/{id}/ls {path} remote file browse via paramiko SFTP, policy allowed_paths.
Tests: mock httpx transport for integration ops, terminal session echo test, policy tests.

## Frontend — apps/web/src/
- Auth screens (login/register, token in localStorage, me), Projects view (create/list/clone),
  Approvals inbox (approve/reject), Integrations explorer (GitHub repos/PRs/issues, GitLab projects,
  Cloudflare zones/DNS list), onboarding wizard in Connect (provider->method->auth->test->models->assign),
  routing strategy selector in Settings, usage/audit mini view in Analytics.
Keep compact cream design, bottom nav, EN/FA. Build passes.

## Docs/CI — docs/, .github/workflows/, README
- docs/IMPLEMENTATION_AUDIT.md (actual code audit, classify FULLY/PARTIAL/NOT), docs/MASTER_IMPLEMENTATION_PLAN.md,
  update docs/ARCHITECTURE.md.
- Split workflows: backend-ci.yml, frontend-ci.yml, android-build.yml (APK+AAB, optional signing from secrets),
  windows-build.yml, security.yml, release.yml (tag: APK+AAB+exe+msi to Release). Keep ci.yml? Replace with
  backend/frontend to avoid duplication; android.yml/windows.yml renamed equivalents — ensure no duplicate
  heavy builds on push: backend+frontend+android+windows on push main, security on push, release on tags.
- .env.example complete.
