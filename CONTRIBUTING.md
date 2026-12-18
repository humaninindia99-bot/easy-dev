# Contributing to EASY DEV

Thanks for helping build EASY DEV — a user-owned, multi-agent AI development
workspace. This project is in early development (Phases 1–4); the roadmap in
[docs/ROADMAP.md](docs/ROADMAP.md) shows where help is most useful.

## Ground rules

1. **No fake functionality.** Never simulate a successful provider login,
   invent an API, or present placeholder UI as a working feature. If a
   provider integration needs credentials or an official OAuth app, implement
   what is possible, document exactly what is required, and say so in the PR.
2. **Respect provider terms.** API keys, OAuth tokens, and CLI subscriptions
   are not interchangeable. Never bypass MFA, CAPTCHA, rate limits, quotas,
   or licensing restrictions, and never auto-create accounts.
3. **Secrets never enter git.** No tokens, keys, passwords, or user data in
   commits, issues, logs, or screenshots. `.env.example` holds placeholders
   only. CI runs secret scanning; a leaked secret must be rotated, not just
   deleted from history.
4. **Security is a feature.** Agents must not be able to grant themselves
   permissions. Treat repo files, terminal output, web pages, MCP responses,
   and third-party skills as untrusted input.
5. **Honest status.** Update the README feature table and roadmap when a
   feature's real status changes — including when something regresses.

## Development workflow

For any substantial change:

1. **Research** the relevant official documentation first (provider APIs,
   MCP, ECC, etc.). Link sources in the PR description.
2. **Inspect** the existing code and the contract in `docs/CONTRACT.md`.
3. **Define interfaces** before implementing (API shape, events, permissions).
4. **Identify security implications** — credentials, command execution,
   path handling, SSRF, prompt injection.
5. **Implement** in a feature branch (`feat/…`, `fix/…`, `docs/…`).
6. **Test** — unit tests for logic, integration tests with the mock provider
   (never spend real API credits in CI), and a failover/permission test when
   you touch orchestration or execution.
7. **Review** — orchestration, security, and credential-handling changes need
   a second pair of eyes before merge.
8. **Document** — README/docs updates land in the same PR as the feature.

Keep `main` stable and commits clean and scoped.

## Local setup

Backend (Python 3.12+):

```bash
cd backend
python3.12 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp ../.env.example ../.env   # set a real EASYDEV_SECRET_KEY
uvicorn app.main:app --reload --port 8000
```

Frontend (Node 20+):

```bash
cd apps/web
npm install
npm run dev
```

Or run everything with Docker: `docker compose up --build`
(see [infrastructure/README.md](infrastructure/README.md)).

## Tests

```bash
# Backend
python -m pytest tests/backend backend/tests -q   # whichever exist

# Frontend
cd apps/web && npm run build
```

CI ([.github/workflows/ci.yml](.github/workflows/ci.yml)) runs backend
tests, the frontend build, Docker builds, and secret scanning on every push
and pull request. PRs should be green before merge.

## Pull requests

- One logical change per PR; describe what works, what is partial, and what
  is intentionally not done.
- Include test results and note any new environment variables in
  `.env.example` (placeholders only).
- UI changes: include a screenshot or short recording of the real UI.
- New provider/integration support: cite the official docs you implemented
  against and state the exact auth method and required scopes.

## Code of conduct

Be kind, be specific, assume good faith. Harassment or discrimination of any
kind is not tolerated.
