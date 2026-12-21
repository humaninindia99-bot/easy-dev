# Server (VPS) — measured 2026-12-21

Host `ubuntu-32gb-nbg1-2` (Hetzner), companion live on `:18099`
(Docker `easydev-companion:zen`, host network, data volume
`/opt/easydev-data/companion` → `/data`, env file `/opt/easydev-data/companion.env`).

| Item | Measured |
|---|---|
| CPU | 8 vCPU, AMD EPYC-Milan (4 cores × 2 threads), AVX2/AVX512, KVM |
| RAM | 30 GiB total, ~11 GiB used, ~18 GiB available, no swap |
| Disk | 225 G total, 69 G used, 148 G free (32%) |
| GPU | none (virtio VGA only) — local inference is CPU-only |
| OS | Ubuntu, kernel 5.15.0-208-generic x86_64 |
| Docker | 29.10.1, Compose v5.8.1 |

Other services on the box (do not disturb): Telegram bots, Xray (:443),
HRMP downloader, selfbot manager + Postgres/Redis, PasarGuard nodes.

## Local Ollama

- Container `easydev-ollama` (`ollama/ollama:latest`), restart `unless-stopped`,
  `--memory=10g --cpus=6`, volume `/opt/easydev-data/ollama` → `/root/.ollama`.
- **Bound to `127.0.0.1:11434` only — never public.** Verified with `ss -tln`.
- Env: `OLLAMA_NUM_PARALLEL=1`, `OLLAMA_MAX_LOADED_MODELS=1`, `OLLAMA_KEEP_ALIVE=24h`.
- Repo compose equivalent: `packages/companion/docker-compose.yml` service `ollama`
  (there the companion reaches it as `http://ollama:11434` docker-internal;
  on this host-network deploy `OLLAMA_BASE_URL=http://127.0.0.1:11434`, which is
  also the code default).
- Models pulled: `qwen2.5-coder:7b` (4.7 GB), `qwen2.5:3b` (1.9 GB),
  `moondream:latest` (1.7 GB, vision). See `docs/BENCHMARK.md`.
- Keep-warm: systemd timer `easydev-ollama-warm.timer` pings `qwen2.5:3b`
  (1 token) every 10 min so the general model stays loaded.
- Zen queue: 1 concurrent local generation, bounded queue (`LOCAL_QUEUE_MAX`,
  default 4), then HTTP 429 `local_busy`.

## Zen routing (local)

- Auto-discovery: `GET $OLLAMA_BASE_URL/api/tags` (cached 30 s).
- Aliases: `easydev-local` (best general), `easydev-local-code`,
  `easydev-local-vision` (if a vision model is pulled), real names `local/<model>`.
- `auto` / `easydev-free-*`: cloud providers first, local **last** fallback;
  hop on 429/5xx/timeout (`ZEN_CANDIDATE_TIMEOUT_MS`, default 45 s cloud).
- `DEMO_OFFLINE=true`: local only, cloud never tried.
- Response shows the route: headers `X-EasyDev-Model`, `X-EasyDev-Provider`,
  `X-EasyDev-Hops` (+ `X-EasyDev-Local`), JSON `easydev{provider,model,hops,local}`
  on non-streaming, an SSE comment line on streaming.
- `/v1/models` lists local aliases/models with badges `Local`/`Free`.
- Check everything: `BASE=http://127.0.0.1:18099 bash scripts/demo-check.sh`
