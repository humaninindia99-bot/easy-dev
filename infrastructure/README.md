# Infrastructure

Docker and deployment notes for EASY DEV. The app is built and verified by
GitHub Actions (`.github/workflows/ci.yml`, `.github/workflows/build.yml`);
Docker is the self-hosting path.

## Layout

| File | Purpose |
|---|---|
| `../docker-compose.yml` | Backend + web by default; PostgreSQL/Redis behind the `scale` profile |
| `Dockerfile.backend` | Python 3.12 + FastAPI image (non-root, `/data` volume for SQLite) |
| `backend-entrypoint.sh` | Detects the FastAPI entrypoint (`backend/app/main.py` preferred, `backend/main.py` supported, or `EASYDEV_APP_MODULE=module:app`) and starts uvicorn |
| `Dockerfile.web` | Node 20 Vite build → nginx static hosting |
| `nginx.conf` | SPA fallback, asset caching, basic security headers |

Dockerfiles live here (not in `backend/` or `apps/`) so the build contexts
stay the repository root and both images can copy shared files.

## Run

```bash
cp .env.example .env
# Edit .env: set EASYDEV_SECRET_KEY to a generated Fernet key.
docker compose up --build
```

- Web: http://localhost:8080
- Backend: http://localhost:8000 (`GET /health`)

Data persists in the `easydev-data` volume (SQLite database). Back up that
volume **and** your `EASYDEV_SECRET_KEY` together — without the key, stored
credentials cannot be decrypted.

## PostgreSQL / Redis (future)

```bash
docker compose --profile scale up --build
```

Honest status: the Phase 1–4 backend uses SQLite and does not connect to
PostgreSQL or Redis yet. These services exist so the scale-out migration
(event store, background jobs) has a ready target. Do not assume data written
to them is used by the app today.

## Production notes

- EASY DEV is early-stage software. Do not expose it directly to the
  internet; put it behind your own authenticated reverse proxy / VPN.
- Set `VITE_API_BASE_URL` to the browser-reachable backend URL **before**
  building the web image — it is baked in at build time.
- Restrict `EASYDEV_CORS_ORIGINS` to your real web origin.
- Use least-privilege, expiring tokens for GitHub/GitLab/Cloudflare and AI
  providers (see `../docs/INTEGRATIONS.md` and `../docs/PROVIDERS.md`).
- Image publishing to a registry is not configured yet; the build workflow
  builds images to verify they compile. Add registry login/push steps with
  repository secrets when you are ready to publish.
