# EASY DEV — Phases 5-9 Contract (all-at-once build)

Goal: one push, then Android APK + Windows + CI build automatically.
Fix android.yml/windows.yml triggers: remove `paths:` filters (they prevented runs);
keep push branches [main] + tags v* + workflow_dispatch.

## New backend API (extend existing FastAPI app, keep all old endpoints working)
- Skills: GET /api/skills/catalog (built-in catalog entries), POST /api/skills/install {catalog_id} or {name,content},
  DELETE /api/skills/{id}, PATCH /api/skills/{id} {enabled}, existing assign stays.
  Ship 6 built-in skills (code-review, security-audit, tdd, debugging, documentation, research-first) as SKILL.md content in code.
- MCP execution: POST /api/mcp-servers/{id}/tools -> spawn stdio server (only if permission_granted+enabled),
  JSON-RPC initialize + tools/list, return tools; POST /api/mcp-servers/{id}/call {tool,arguments} -> tools/call.
  Timeout 15s, kill process after, audit event. Untrusted: never auto-enable.
- Hooks/rules: GET/POST/DELETE /api/hooks {event,action:log|block_pattern,pattern?,enabled}; enforced in terminal run
  (before_terminal) and file write (before_file_write): block_pattern match -> 403 + event.
- SSH execution: POST /api/ssh-servers/{id}/exec {command,approved} using paramiko if installed,
  dangerous-command policy same as terminal, allowed_paths check for cd targets, audit event, never return credentials.
  Add paramiko to requirements. Unit-test policy path with mock (no real server).
- Memory: GET/POST /api/memory {scope:user|project|agent|task|team,project_id?,agent_id?,title,content,tags[]},
  GET /api/memory/search?q=&scope=&project_id=, DELETE /api/memory/{id}. Project isolation: search with project_id
  returns only that project + user scope.
- Analytics: GET /api/analytics -> {tasks_by_status, events_by_type, accounts_by_provider, agents, failovers, messages}
- Workflows: GET/POST /api/workflows {name,steps:[{agent_role,title}]}, POST /api/workflows/{id}/run {goal}
  creates chained tasks in order, runs each via orchestrator, returns results. Built-in default workflow seeded
  PLAN->ARCHITECTURE->IMPLEMENTATION->TESTING->REVIEW->SECURITY->DELIVERY mapped to default agents.
- Tasks: POST /api/tasks/{id}/pause|resume|cancel|retry ; dependencies: create task accepts depends_on[] ids,
  run returns 409 if dependency not completed.
- Git: GET /api/git/status?root=, GET /api/git/log?root=&limit=, GET /api/git/diff?root=,
  POST /api/git/commit {root,message,approved} (approved required). Guard root inside workspace root env or cwd.
- OAuth (generic, real): GET /api/oauth/{provider}/start?client_id=&redirect_uri= returns authorize URL with PKCE
  for github/gitlab/google; POST /api/oauth/{provider}/exchange {code,code_verifier,client_id,client_secret?,redirect_uri}
  exchanges at provider token endpoint, stores encrypted account. No fake success; errors surfaced.
- Settings: GET/PATCH /api/settings already partly; ensure auto_failover persisted.

## Frontend
Add views/panels wired to above: Skills catalog+install+enable/disable+assign, MCP tools list+call,
Memory search+add, Analytics summary cards, Workflows list+run, Git status/diff/commit, SSH exec form,
task pause/resume/cancel/retry buttons, hooks manager in Settings. EN/FA labels for new UI (at least headings).
Keep offline-honest behavior. Build must pass.

## Docs
ROADMAP/README honest status per phase, docs/PHASES.md, security notes for MCP/SSH execution.
Do not claim Play Store / signed release / bundled backend.
