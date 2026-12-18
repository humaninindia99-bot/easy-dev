# EASY DEV — Phase 1-4 Contract (2026-12-18)

Owner account on GitHub: humaninindia99-bot. Repo name: easy-dev.
Repo creation via Muse GitHub App returned 403 "Resource not accessible by integration",
so code is built locally first; user creates/selects the repo, then we push and Actions builds it.

## Architecture decision
- Backend: Python 3.12 + FastAPI, SQLite by default (DATABASE_PATH), stdlib sqlite3 repository layer,
  cryptography (Fernet) for credential encryption at rest. WebSocket event stream.
- Frontend: React + TypeScript + Vite, plain CSS design system (no Tailwind build risk),
  Monaco via @monaco-editor/react, EN/FA with true RTL toggle, dark/light.
- CI: GitHub Actions — backend pytest, frontend typecheck+build, docker build, upload web dist artifact.

## API contract (backend implements, frontend consumes; base http://localhost:8000)
- GET  /health -> {status, version}
- GET  /api/providers -> [{id,name,kind:ai|service,auth_types[],base_url,models_hint[]}]
  AI: openai, anthropic, google-gemini, openrouter, xai, deepseek, mistral, meta-muse, ollama, lm-studio, custom-openai
  Service: github, gitlab, cloudflare
- GET/POST /api/accounts ; POST body {provider_id,label,auth_type:api_key|oauth|none,base_url?,api_key?,priority?,enabled?}
  Response NEVER includes secret. Multiple accounts per provider allowed.
- POST /api/accounts/{id}/test -> {ok, detail, models[]}  (OpenAI-compatible GET {base_url}/models; mock provider for tests)
- PATCH /api/accounts/{id} {label?,priority?,enabled?} ; DELETE /api/accounts/{id}
- GET/POST /api/agents (12 defaults seeded) ; PATCH /api/agents/{id} {account_id?,model?,instructions?,enabled?}
- GET/POST /api/tasks ; POST /api/tasks/{id}/delegate {to_agent_id,note} ; POST /api/tasks/{id}/run
  run: orchestrator picks agent account, on rate-limit/auth failure classifies error, failover to next
  compatible enabled account by priority, preserves task context, emits events, returns {status,account_id,output,events[]}
- GET/POST /api/messages {from_agent_id,to_agent_id,task_id?,body,kind}
- GET  /api/events?limit= ; WS /ws/events
- GET/POST /api/integrations {kind:github|gitlab|cloudflare,label,token,base_url?,external_account_id?}
  POST /api/integrations/{id}/test -> real API verify (github /user, gitlab /api/v4/user,
  cloudflare /client/v4/user/tokens/verify). Token encrypted, never returned.
- GET/POST /api/skills (SKILL.md content import), POST /api/skills/{id}/assign {agent_id}
- GET/POST /api/mcp-servers {name,command,args,enabled} (config only, explicit permission flag required to enable)
- GET  /api/workspace/tree?root= ; GET/POST /api/workspace/file {path,content?} path-traversal guarded
- POST /api/terminal/run {command,cwd?,approved} dangerous commands denied unless approved=true; audit event
- GET/POST /api/ssh-servers {label,host,port,username,allowed_paths[]} credentials encrypted if given, never returned

## Security invariants
- Secrets encrypted at rest (EASYDEV_SECRET_KEY env, dev fallback clearly warned), never in API responses/logs.
- No fake auth: OAuth providers listed as auth_type but token paste/import only until official flow configured;
  document required client IDs. Never bypass MFA/CAPTCHA/limits.
- Failover only to user-connected accounts; user can disable via settings auto_failover=false.
- Delegation depth max 5, per-task step budget, event log persisted in SQLite.

## Frontend screens (single-page shell, panels)
Sidebar: Workspace, Agents, AI Accounts, Integrations (GitHub/GitLab/Cloudflare), Skills, MCP, Servers, Tasks, Settings
Center: task board + agent conversation / editor placeholder wired to workspace file API + Monaco
Right: live agent activity + events. Bottom: terminal panel (calls /api/terminal/run).
If backend unreachable, show clear offline banner (no fake success).
