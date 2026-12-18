# EASY DEV backend

FastAPI + SQLite (stdlib `sqlite3`) + Fernet-encrypted credentials. Implements
`docs/CONTRACT.md`: provider registry (AI + GitHub/GitLab/Cloudflare), multi-account
manager, 12 seeded agents, tasks/messages/delegation (depth ≤ 5), orchestrator with
classified-error failover, persisted events + `WS /ws/events`, real integration
verify calls, skills, MCP config, workspace files (traversal-guarded), terminal
with dangerous-command approval policy, SSH profiles (secrets encrypted, never returned).

## Run
```bash
python3 -m venv .venv && .venv/bin/pip install -r backend/requirements.txt
EASYDEV_SECRET_KEY='<long random secret>' DATABASE_PATH=backend/easydev.db \
  .venv/bin/uvicorn app.main:app --app-dir backend --port 8000
```
Without `EASYDEV_SECRET_KEY` an insecure dev fallback is used and a warning is logged — never in production.

## Notes / honesty
- No fake auth: OAuth is listed per provider, but until official OAuth client IDs are
  configured per provider, accounts connect via API key / token import. Subscriptions
  (Claude Code, Codex, Gemini CLI) are **not** interchangeable with API keys.
- `mock://` base URLs (or `mock-*` keys: `mock-ok`, `mock-rate-limit`, `mock-auth-fail`,
  `mock-outage`) are an explicit test double for failover tests, clearly labelled in responses.
- Integration test performs real HTTPS verify calls (GitHub `/user`, GitLab `/api/v4/user`,
  Cloudflare `/client/v4/user/tokens/verify`); failures are reported, never faked.
- Failover only switches to other user-connected enabled accounts, by priority, and can be
  disabled via `PATCH /api/settings {"auto_failover": false}`.

## Tests
```bash
.venv/bin/python -m pytest tests/backend -q
```
