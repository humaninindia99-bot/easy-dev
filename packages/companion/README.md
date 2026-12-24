# Easy Dev Companion

Kotlin + Ktor server that gives Easy Dev accounts and a safe way to reach
your `easydev` server from the mobile app / browser **without exposing the
easydev port (4096) to the internet**:

- Register / login (bcrypt passwords), JWT access tokens (15 min) +
  rotating, revocable refresh tokens (30 days, stored hashed) with
  **reuse detection**: presenting an already-rotated refresh token revokes
  the whole session family (one login/device). Sessions are listable and
  revocable (`/me/sessions`, `/auth/logout-all`), and security events land
  in a per-user audit log (`/me/audit`).
- Save your easydev servers (`name`, `url`, `token`); tokens are encrypted
  at rest with AES-256-GCM and are **never returned** by the API.
- Proxy mode: `ANY /proxy/{serverId}/...` forwards to that easydev server
  with `Authorization: Bearer <stored token>`, streaming responses chunk by
  chunk with flush (SSE `/event`, `/terminal/exec` keep flowing), SSE
  heartbeat comments on idle streams, upstream cancellation when the client
  disconnects, and retry-with-backoff for idempotent GET/HEAD calls
  (connect failures and upstream 502/503/504). Connect/socket/request
  timeouts are enforced separately so dead upstreams fail fast while long
  model calls and streams are not cut off.
- Website (FA/EN, RTL, Claude-like warm ivory/charcoal + terracotta,
  `easy_dev` wordmark bidi-isolated LTR) served by Ktor at `/`: landing,
  register/login (+ Google/GitHub OAuth buttons), dashboard for
  servers/tokens, Connect AI (API key + OpenRouter/Google/GitHub OAuth +
  subscription note), Media studio (generate/analyze/library), Features
  catalog, Zen API keys, usage/quotas, web chat with file upload and
  session save/fork/share/export/undo, organized settings, admin page,
  privacy/docs, APK download (`/download/apk`), CLI install section with
  a copyable `curl -fsSL https://easy-dev.aivern.online/install.sh | bash`.
  JSON API docs at
  `/api/docs`.
- **Easy Dev Zen gateway**: OpenAI-compatible `POST /v1/chat/completions`
  (SSE streaming, tool-calling passthrough), `GET /v1/models` (aliases with
  badges/capabilities) and `POST /v1/audio/transcriptions`, authenticated by
  JWT or a personal API key (`edz_…`, hashed at rest, shown once). Provider
  pool from env (Groq, Gemini, OpenRouter, Cloudflare, Mistral, Cerebras,
  GitHub Models, Ollama, plus Packet/Coarena DeepSeek as code/fast fallback
  when their keys are set): multi-key round-robin, health state, 429
  cooldown, fallback across providers/models. The free-agent catalog
  (>= 10 entries, `Catalog.kt`) is always listed by `GET /v1/models`:
  cloud aliases `auto` + `easydev-free-fast/code/vision/reasoning`, local
  aliases `easydev-local/-code/-vision`, and per-model local agents
  (`easydev-free-qwen`, `-qwen-mini`, `-qwen-coder`, `-qwen-coder-mini`,
  `-llama`, `-llama-mini`, `-phi`, `-gemma`, `-moondream`) targeting
  qwen2.5:3b/1.5b, qwen2.5-coder:7b/3b, llama3.2:3b/1b, phi3.5, gemma2:2b
  and moondream. A catalog target that is not pulled yet is reported with
  `pull_pending: true` and routing falls back to a suitable pulled local
  model instead of failing. Every Zen chat gets an Easy Dev system prompt
  (personality, app knowledge, Persian-friendly, the resolved model name),
  merged into the client's own system message when present; any message
  with an `image_url` part routes to a vision model. Per-user quotas
  (requests/minute, tokens/day), `ZEN_ENABLED` kill switch, usage records
  (`GET /me/usage`). Errors are always sent as JSON with their true status
  (never negotiated against `Accept`, so an expired JWT on a streaming
  `Accept: text/event-stream` request is a 401, not a 406).
- **Connect AI (premium)**: per-user provider keys, AES-GCM encrypted,
  masked in the API, validated with a cheap `GET /models` test call
  (`connected`/`error` status), dry-run validation (`POST
  /me/providers/validate`, nothing stored), status summary, per-connection
  preferred model, revoke (`POST /me/providers/{id}/revoke`). Catalog:
  Groq, Gemini, OpenRouter, Cloudflare, Mistral, Cerebras, GitHub Models,
  OpenAI, Anthropic, DeepSeek, xAI, Packet/Coarena, Ollama and Custom
  OpenAI-compatible (base URL + key + model id). A connected key is used by
  Zen before the free pool — including OpenAI/Anthropic/Custom.
  **ChatGPT Plus / Claude Pro subscriptions cannot be connected directly**:
  OpenAI/Anthropic offer no official API/OAuth for third-party apps on those
  plans. The catalog says so honestly (`chatgpt-plus`/`claude-pro` entries,
  `connectable:false`); the official routes are an OpenAI/Anthropic API key
  or OpenRouter OAuth. OAuth connect: OpenRouter PKCE (no secret needed),
  Google (links the Google identity; does **not** grant a Gemini API key)
  and GitHub (links the account identity; GitHub Models inference was
  retired 2026-07-30, so it never routes chat). Unconfigured OAuth (env client id/secret missing) -> honest
  `501` naming the env vars; API-key connect keeps working.
- **Google/GitHub sign-in**: `POST /auth/google` verifies the ID token
  against Google JWKS (RS256, issuer, audience=`GOOGLE_CLIENT_ID`, expiry,
  verified email). Authorization-code + PKCE OAuth sign-in for Google and
  GitHub: `POST /auth/oauth/{provider}/start` -> `{authUrl}`, callback parks
  a one-time exchange code (hashed, 5 min), `POST /auth/oauth/exchange
  {code}` -> tokens. Unset env -> honest `501`. Plus
  `POST /auth/logout-everywhere` and `DELETE /me` (account deletion).
- **Features catalog**: `GET /features` (+ `/features/{section}`) is the
  discovery document clients render: agents, modes, tools with honest
  availability (ffmpeg/whisper/terminal/zen state), MCP server catalog
  (filesystem, GitHub, fetch, memory, Playwright, Context7, SQLite) with
  commands, skills, slash commands, connect/media/session/settings maps.
- **Chat sessions**: companion-side `POST|GET /chat/sessions` with append
  messages, rename, delete, **fork** (up to a message/index), **export**
  (JSON/Markdown download), **share** (token shown once, hashed at rest,
  public read-only `GET /chat/shared/{token}`, revocable) and **undo**
  (last exchange by default).
- **Organized settings**: `GET|PUT /me/settings`, `PUT
  /me/settings/{section}` — allow-listed JSON sections
  (general/chat/connect/media/privacy) merged over defaults, type-checked.
- **Terminal**: `POST /terminal/run {command, session?, timeoutMs?}` (JWT
  only, banned accounts refused, one command at a time per user) runs a real
  shell in a per-user sandbox (`/tmp/easydev-terminal/<uid>`, optional named
  session subdir, `cd` persists in-session), 30s hard timeout with
  process-tree kill, capped stdout/stderr, and an allow-listed environment
  (companion secrets/provider keys are never inherited). `GET /terminal`
  describes the sandbox. `TERMINAL_ENABLED=false` disables it (and Team
  bot run/terminal actions + CLI engines). It is not a VM jail — run the
  companion unprivileged (the Docker image does); see `docs/SECURITY.md`
  for the assessment and the pending owner decision (disable vs isolate).
- **Media pipeline**: `POST /media/upload` (auth, size limit, magic-byte
  MIME sniffing, retention cleanup) plus typed aliases
  `POST /media/analyze-image|analyze-video|analyze-voice` (kind enforced
  against the sniffed type, custom `prompt`/`language` fields). Images go
  to the Zen vision model (local moondream fallback), audio to Groq/Mistral
  transcription with a local whisper fallback (host service `WHISPER_URL`,
  default `http://127.0.0.1:18098/transcribe`, raw audio bytes in,
  `{text,language}` out; or `WHISPER_CMD` / a python3 faster-whisper
  install), video gets ffprobe duration + ffmpeg frames (up to 3 described,
  timestamped) + transcript, PDFs get text extraction (`pdftotext`,
  built-in fallback, OCR when tesseract+pdftoppm exist). Missing pieces are
  reported as warnings, never faked. **Image generation**:
  `POST /media/generate-image {prompt,width?,height?,model?(flux|turbo),
  seed?,enhance?,format?(json|bytes),includeDataUri?}` fetches Pollinations
  server-side (prompt/size/model validated, upstream bytes sniffed and
  size-capped, optional `POLLINATIONS_TOKEN` sent as a header only), stores
  the image and returns `{id,url:/media/{id}/content,...}` or raw bytes.
  Media library: `GET /media`, `GET|DELETE /media/{id}`,
  `GET /media/{id}/content` (own files only, auth required).
- **Admin**: emails in `ADMIN_EMAILS` get provider health, usage, quotas
  and user ban/unban (`/admin/*`).
- Hardening: bounded HikariCP connection pool over SQLite/WAL, per-IP **and**
  per-user sliding-window rate limiting (auth 20/min/IP, general 600/min/IP,
  1200/min/user), request timeouts, body-size caps, structured errors
  (`{error, code, message, requestId}` + `X-Request-Id` header, `error`
  kept for older clients), deep `/health` (db + upstream easydev probe,
  version, uptime; `/health/ready` for readiness), `/metrics` (JSON or
  Prometheus; localhost or `METRICS_TOKEN`), CORS, security headers
  (CSP, nosniff, frame deny, …), input validation, graceful shutdown that
  drains in-flight requests on SIGTERM.

## Run

```bash
./run.sh                      # builds with Gradle, then runs on :8080
# or
docker compose up -d --build  # data in the companion-data volume
BASE_URL=http://127.0.0.1:8080 ./smoke-test.sh
```

Requires JDK 17+ for `./run.sh` (Gradle wrapper downloads Gradle 8.2.1).

## Environment

| Var | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `JWT_SECRET` | auto-generated | HMAC secret for access tokens |
| `ENCRYPTION_KEY` | auto-generated | AES-GCM key for server tokens (base64 32 bytes, or any passphrase) |
| `DB_URL` | `jdbc:sqlite:data/companion.db` | SQLite location (`jdbc:sqlite:/path` or plain path) |
| `APK_URL` | GitHub releases page | target of `/download/apk` |
| `TRUST_PROXY` | unset | `true` behind Caddy/nginx so rate limiting uses `X-Forwarded-For` |
| `DEFAULT_EASYDEV_URL` / `DEFAULT_EASYDEV_TOKEN` | unset | hosted easydev server seeded for new users; also the upstream probed by deep `/health` |
| `METRICS_TOKEN` | unset | token for `/metrics` (`X-Metrics-Token` header). **Set this in production**, especially behind a proxy where loopback checks don't apply |
| `DB_POOL_SIZE` | `8` | HikariCP pool size |
| `REQUEST_TIMEOUT_MS` | `30000` | overall timeout for non-proxy API requests |
| `AUTH_RATE_LIMIT_PER_MINUTE` | `20` | auth endpoints, per IP |
| `GENERAL_RATE_LIMIT_PER_MINUTE` | `600` | all endpoints, per IP |
| `USER_RATE_LIMIT_PER_MINUTE` | `1200` | authenticated traffic, per user |
| `REFRESH_REUSE_LEEWAY_MS` | `0` | grace window after rotation before old-token reuse counts as theft (0 = strict) |
| `SSE_HEARTBEAT_MS` | `15000` | SSE heartbeat interval on idle proxied streams |
| `UPSTREAM_RETRY_ATTEMPTS` | `3` | attempts for idempotent GET/HEAD proxy + health calls |
| `ZEN_ENABLED` | `true` | kill switch for the Zen gateway (`false` -> `/v1/*` 503) |
| `ZEN_QUOTA_REQUESTS_PER_MINUTE` | `20` | per-user Zen quota |
| `ZEN_QUOTA_TOKENS_PER_DAY` | `200000` | per-user Zen quota (UTC day); premium accounts (admin panel) are exempt |
| `ADMIN_USERNAME` / `ADMIN_PASSWORD_HASH` | `admin` / — | website admin-panel login; password stored only as a bcrypt hash |
| `GROQ_API_KEYS` / `GEMINI_API_KEYS` / `OPENROUTER_API_KEYS` / `MISTRAL_API_KEYS` / `CEREBRAS_API_KEYS` | unset | comma-separated provider keys for the Zen pool (singular `*_API_KEY` also works) |
| `ZAI_API_KEY` / `NVIDIA_API_KEY` / `SAMBANOVA_API_KEY` / `COHERE_API_KEY` / `AION_LABS_API_KEY` / `LLM7_API_KEY` / `SCALEWAY_API_KEY` / `HF_TOKEN` | unset | free/trial-tier provider keys for the Zen pool (plural `*_API_KEYS` also works; terms in the provider table below) |
| `MODELSCOPE_ACCESS_TOKEN` / `SILICONFLOW_API_KEY` | unset | ModelScope / SiliconFlow (China) pool entries; both need real-name-verified accounts |
| `POLLINATIONS_TEXT_API_KEY` | unset | Pollinations text pool entry (spends Pollen/Quest balance; image `POLLINATIONS_TOKEN` is separate and not reused) |
| `KILO_API_KEY` / `KILO_KEYLESS_ENABLED` | unset | Kilo free models: key raises limits, or `KILO_KEYLESS_ENABLED=true` opts into official anonymous access (per-IP limits, prompts may be logged/used for improvement) |
| `OVH_API_KEY` / `OVH_KEYLESS_ENABLED` | unset | OVHcloud AI Endpoints: `OVH_KEYLESS_ENABLED=true` opts into the official anonymous 2 req/min/IP/model tier; a key makes chat models billed per token |
| `AIHUBMIX_API_KEY` / `OLLAMA_CLOUD_API_KEY` / `GONKA_API_KEY` | unset | AIHubMix `*-free` models / Ollama Cloud free plan / Gonka broker free tier pool entries (plural `*_API_KEYS` also works) |
| `VERCEL_AI_GATEWAY_API_KEY` (or `AI_GATEWAY_API_KEY`) | unset | Vercel AI Gateway free models; a payment card on file is required, usage past the free allowance is billed |
| `AMD_TOKENLAB_API_KEY` / `FIREWORKS_API_KEY` / `BASETEN_API_KEY` | unset | AMD Token Lab free allowance / Fireworks / Baseten trial-credit pool entries (Fireworks/Baseten bill per token after credits) |
| `DASHSCOPE_API_KEY` | unset | Alibaba DashScope (Qwen, international endpoint); free quota rolls into pay-as-you-go billing — set spend limits first. Sits late in every fallback chain |
| `AIHORDE_API_KEY` / `AIHORDE_KEYLESS_ENABLED` | unset | AI Horde community inference: `AIHORDE_KEYLESS_ENABLED=true` opts into keyless volunteer-worker access (low priority, prompts go to volunteers); a registered key raises priority |
| `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID` | unset | Cloudflare Workers AI pool entry (10,000 free Neurons/day) |
| `OLLAMA_BASE_URL` | unset | e.g. `http://127.0.0.1:11434` (local Ollama pool entry) |
| `PACKET_API_KEY` / `COARENA_API_KEY` | unset | DeepSeek code/fast fallback entries; override endpoint/model with `PACKET_BASE_URL`, `PACKET_MODEL_CODE`, … |
| `<PROVIDER>_BASE_URL`, `<PROVIDER>_MODEL_FAST/CODE/VISION/REASONING` | unset | per-provider endpoint/model overrides |
| `GOOGLE_CLIENT_ID` | unset | enables Google sign-in + website button |
| `GOOGLE_CLIENT_SECRET` | unset | enables Google OAuth auth-code flow (sign-in + connect); unset -> that flow is `501` |
| `GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET` | unset | enables GitHub OAuth sign-in + connect (`GITHUB_OAUTH_CLIENT_ID/SECRET` also accepted); unset -> `501` |
| `POLLINATIONS_BASE_URL` / `POLLINATIONS_TOKEN` / `POLLINATIONS_MODELS` | `https://image.pollinations.ai` / unset / `flux,turbo` | image generation upstream, optional header token, allowed models |
| `GENERATED_IMAGE_MAX_BYTES` | 12MB | cap on generated-image upstream bytes |
| `ADMIN_EMAILS` | unset | comma-separated admin emails |
| `PUBLIC_BASE_URL` | unset | public origin for OAuth callbacks |
| `TEST_MODE` | unset | `true` shows the test-mode banner on the website |
| `MEDIA_MAX_BYTES` / `MEDIA_RETENTION_HOURS` / `MEDIA_DIR` | 25MB / 72 / `<db dir>/media` | media upload limits + cleanup |
| `WHISPER_URL` | `http://127.0.0.1:18098/transcribe` | host whisper service for local transcription fallback (POST raw audio -> `{text,language}`); `off` disables |
| `WHISPER_TOKEN` / `WHISPER_CMD` / `WHISPER_MODEL` / `WHISPER_TIMEOUT_MS` | unset / unset / `base` / `300000` | bearer token for the whisper service; local whisper command (audio path as last arg, text or JSON out); faster-whisper model; local transcription timeout |
| `TERMINAL_ENABLED` / `TERMINAL_BASE_DIR` / `TERMINAL_TIMEOUT_MS` | `true` / `/tmp/easydev-terminal` / `30000` | terminal kill switch (also disables Team bot run/terminal + CLI engines), sandbox base dir, timeout cap (max 30s). Default stays on because web/Android `/run` depends on it; it is not a container jail — owner decision in `docs/SECURITY.md` |
| `FREELLMAPI_ENABLED` / `FREELLMAPI_API_KEY` | unset | optional FreeLLMAPI sidecar on `127.0.0.1:3001` (model `auto`). **Personal experimentation only** per upstream: double-gated (both vars required), excluded from Connect AI, never for public users without owner approval + upstream terms check |

### Zen free-provider pool (verified Dec 2026)

Providers join the pool only when their key env var is set (keyless tiers
only with explicit `*_KEYLESS_ENABLED=true`); nothing is connected by
default, no shared keys are used, and each Connect AI catalog entry carries
the same terms note. Fallback order per alias is in `ALIAS_PROVIDER_ORDER`
(Zen.kt); a user's own connected key always goes first, local Ollama last.
Default models can be overridden per provider/alias
(`<PROVIDER>_MODEL_FAST/CODE/VISION/REASONING`, `<PROVIDER>_BASE_URL`).

| Provider | Base URL | Free terms / caveat |
|---|---|---|
| Groq | `api.groq.com/openai/v1` | Free plan, per-model daily limits. Defaults now `openai/gpt-oss-20b/120b` (Llama 3.1/3.3 shut down 2026-08-16); no free vision model. |
| Google Gemini | `generativelanguage.googleapis.com/v1beta/openai` | AI Studio free tier, rate/region limits. Defaults `gemini-3.5-flash-lite` / `gemini-3.8-flash` (2.0/2.5 left the free tier). |
| OpenRouter | `openrouter.ai/api/v1` | `:free` models $0, ~20/min and 50/day until $10 lifetime credit; lineup rotates. |
| Cloudflare Workers AI | `api.cloudflare.com/client/v4/accounts/<id>/ai/v1` | 10,000 Neurons/day free, shared across models. |
| Z.ai (GLM) | `api.z.ai/api/paas/v4` | `glm-4.5-flash`/`glm-4.7-flash`/`glm-4.6v-flash` priced Free; other GLM models billed. Concurrency-limited. |
| NVIDIA NIM | `integrate.api.nvidia.com/v1` | Free Endpoint models for prototyping under trial terms; region limits, no confidential data. |
| SambaNova | `api.sambanova.ai/v1` | Free tier 20 req/day + 200k tokens/day per model; Preview/evaluation-only models. |
| Kilo AI Gateway | `ai-gateway.kilo.ai/api/v1` | Official anonymous free models (per-IP limits) or keyed; free routes may log prompts and use them for improvement. Keyless pooling is opt-in. |
| ModelScope | `api-inference.modelscope.cn/v1` | Free API-Inference with daily caps; Alibaba Cloud binding + real-name verification, dev/testing positioning, no SLA. |
| SiliconFlow | `api.siliconflow.cn/v1` | Zero-priced small models on the China platform after real-name verification; roster rotates. International endpoint is pay-as-you-go. |
| Cohere | `api.cohere.com/compatibility/v1` | Trial key 1,000 calls/month; evaluation/personal use only, not production/commercial. |
| Aion Labs | `api.aionlabs.ai/v1` | Small daily free allowance (~20k tokens/day); card verification required to activate API keys. |
| LLM7.io | `api.llm7.io/v1` | Small unpublished free allowance on a few models, rest pay-as-you-go; expect 429s. Deliberately not keyless here. |
| Scaleway | `api.scaleway.ai/v1` | One-time 1M free tokens, then billing; payment method required. |
| Hugging Face | `router.huggingface.co/v1` | No free credits for free accounts; needs bought/PRO credits. Included as BYOK, late fallback. |
| Pollinations (text) | `gen.pollinations.ai/v1` | Spends Pollen/Quest balance, pricing varies; not guaranteed free. |
| OVHcloud | `oai.endpoints.kepler.ai.cloud.ovh.net/v1` | Official anonymous 2 req/min/IP/model; keyed chat is billed. Keyless pooling is opt-in. |
| AIHubMix | `aihubmix.com/v1` | Only `*-free` models are $0 (`glm-4.7-flash-free`, `coding-minimax-m3-free`, `gemma-4-31b-it-free`, `coding-glm-5.4-free`); lineup rotates, other models billed. |
| Ollama Cloud | `ollama.com/v1` | Free plan with usage limits (`gpt-oss:20b`, `deepseek-v4-pro:0813`, `gemma4:31b`); separate from local Ollama. |
| Gonka Broker | `proxy.gonkabroker.com/v1` | Free tier via broker proxy (`zai-org/GLM-5.3-Flash`, `deepseek-ai/DeepSeek-V4-Flash-0731`, `MiniMaxAI/MiniMax-M2.7`); quotas/lineup vary. |
| Vercel AI Gateway | `ai-gateway.vercel.sh/v1` | Free models (`nvidia/nemotron-3.5-lightning-free`, `recursive/flint-v1.1`) require a payment card on file; past the free allowance is billed. |
| AMD Token Lab | `api.tokenlab.amd.com/v1` | Free evaluation token allowance (`DeepSeek-V4-Flash`, `DeepSeek-V4.1-Flash`); limits/lineup can change. |
| Fireworks AI | `api.fireworks.ai/inference/v1` | Trial credits only, then per-token billing; no permanent free tier. |
| Baseten | `inference.baseten.co/v1` | Trial credits only, then per-token billing; no permanent free tier. |
| AI Horde | `oai.aihorde.net/v1` | Keyless community inference on volunteer workers (`koboldcpp/Meta-Llama-3.1-8B-Instruct`); anonymous is low-priority/slow, no confidential data. Keyless pooling is opt-in. |
| Alibaba DashScope | `dashscope-intl.aliyuncs.com/compatible-mode/v1` | **Billing warning:** free quota rolls into pay-as-you-go billing. Late in every chain; set spend limits before pooling a key. |
| OpenCode Zen | `opencode.ai/zen/v1` | **BYOK only:** never pooled (no env key); routes only with a user's own connected key. Free models (`big-pickle`, `north-mini-code-free`, `nemotron-3-ultra-free`) and their terms are OpenCode-controlled. |
| Mistral / Cerebras | `api.mistral.ai/v1` / `api.cerebras.ai/v1` | No permanent free API tier any more (Mistral Free is browser-only; Cerebras is a $5/30-day trial after adding a card). Kept as BYOK/late fallback with current model ids. |
| GitHub Models | — | Retired 2026-07-30; removed from inference routing. GitHub OAuth only links identity. |

Excluded on purpose: any directory entry whose free terms, base URL or
model ids could not be verified on official pages. OpenCode Zen free
models are included as BYOK only (own connected key, never pooled),
since their terms may restrict use to OpenCode clients.

Missing `JWT_SECRET` / `ENCRYPTION_KEY` are generated on first run and
persisted to `secrets.properties` next to the database (owner-only).
**Back up the database and `secrets.properties` together** — without the
encryption key, saved server tokens cannot be decrypted; changing
`JWT_SECRET` logs everyone out.

## API

```
GET  /health                     deep health { ok, status, version, uptimeSeconds, db, upstream }
                                 (?deep=1 -> 503 when degraded; /health/ready = readiness probe)
GET  /install.sh                 CLI installer (text/x-shellscript): installs Bun if missing,
                                 downloads the GitHub tarball to ~/.easydev/app, shims in ~/.local/bin
GET  /metrics                    counters/latency/db-pool (localhost or X-Metrics-Token; ?format=prometheus)
POST /auth/register              { email, password, name? } -> { user, accessToken, refreshToken, expiresIn }
POST /auth/login                 { email, password } -> tokens
POST /auth/refresh               { refreshToken } -> rotated tokens (reuse of an old token revokes the session)
POST /auth/logout                { refreshToken } -> { ok }
POST /auth/logout-all            revoke all my sessions (Bearer)
GET  /me                         Bearer access token
GET  /me/audit                   my audit log ?limit&offset (Bearer)
GET  /me/sessions                my active sessions (Bearer)
DELETE /me/sessions/{id}         revoke one session (Bearer)
GET  /servers                    list mine (token never included, hasToken flag only)
POST /servers                    { name, url, token? }
GET  /servers/{id}
PUT  /servers/{id}               { name, url, token }  token: null=keep, ""=clear, value=replace
DELETE /servers/{id}
ANY  /proxy/{serverId}/...       forward to that easydev server with its stored token
GET  /config/public              { googleClientId, zenEnabled, testMode, zenAliases, quotas }
POST /auth/google                { idToken } -> tokens (501 if GOOGLE_CLIENT_ID unset)
POST /auth/logout-everywhere     revoke all sessions (Bearer)
DELETE /me                       delete account + data (Bearer)
GET  /v1/models                  Zen aliases + real models, badges/capabilities (JWT or edz_ key)
POST /v1/chat/completions        OpenAI-compatible chat (stream SSE, tools, fallback, quotas)
POST /v1/audio/transcriptions    multipart transcription (Groq/Mistral, local whisper fallback)
GET  /terminal                   terminal sandbox info (Bearer JWT)
POST /terminal/run               { command, session?, timeoutMs? } -> { ok, exitCode, stdout, stderr, output, cwd, durationMs, timedOut }
POST|GET|DELETE /me/api-keys     personal Zen API keys (shown once)
GET  /me/usage                   usage today + quotas + recent records
GET  /me/providers/catalog       Connect AI catalog
GET|POST|PUT|DELETE /me/providers  own provider keys (encrypted, masked, validated)
POST /me/providers/{id}/test     re-validate a connected provider
POST /me/providers/ollama/detect probe local Ollama -> { found, baseUrl, models }
POST /me/providers/openrouter/oauth/start  -> { authUrl } (PKCE; callback stores the key)
POST /media/upload               multipart/raw file -> extracted context JSON
POST /media/generate-image       { prompt, width?, height?, model?, seed?, format? } -> stored image { id, url } or bytes
POST /media/analyze-image|analyze-video|analyze-voice  typed analysis (kind enforced)
GET  /media, GET|DELETE /media/{id}, GET /media/{id}/content   own media library
GET  /connect/catalog            public connect catalog + subscription note
GET  /me/providers/status, GET /me/providers/oauth/status, GET /me/providers/{id}
POST /me/providers/validate      dry-run key validation (nothing stored)
POST /me/providers/{id}/validate|revoke   re-validate / revoke a connection
POST /me/providers/{openrouter|google|github}/oauth/start  -> { authUrl } (501 if env unset)
GET  /auth/oauth/providers, POST /auth/oauth/{google|github}/start, POST /auth/oauth/exchange { code }
GET  /features, GET /features/{section}   agents/tools/MCP/skills/slash-commands catalog
POST|GET /chat/sessions, GET|PUT|DELETE /chat/sessions/{id}
POST /chat/sessions/{id}/messages|fork|share|undo, DELETE /chat/sessions/{id}/share
GET  /chat/sessions/{id}/export?format=markdown|json, GET /chat/shared/{token}
GET|PUT /me/settings, PUT /me/settings/{section}   organized settings
GET  /admin/overview             provider health, usage, quotas (admin)
GET  /admin/users                user list (admin)
POST /admin/users/{id}/ban       { banned } (admin)
```

Zen example:

```bash
curl $COMPANION/v1/chat/completions \
  -H "Authorization: Bearer edz_…" -H "content-type: application/json" \
  -d '{"model":"easydev-free-code","stream":true,
       "messages":[{"role":"user","content":"write a haiku about Kotlin"}]}'
```

Errors are structured: `{ "error": "...", "code": "rate_limited",
"message": "...", "requestId": "..." }` with a matching `X-Request-Id`
response header (send your own `X-Request-Id` to correlate). `code` is the
stable machine-readable identifier; `error` keeps the human message for
older clients.

Clients must send `Accept: application/json` and check the response
`Content-Type` before parsing; HTML back means the address is a web page,
not an API ("This address is not an Easy Dev API (got HTML). Check the URL
and port."). Test connectivity with `GET /health` before login/connect.

## Connecting an easydev server

On the machine that runs Easy Dev:

```bash
EASYDEV_SERVER_PASSWORD=secret easydev serve --hostname 0.0.0.0 --port 4096
```

Then save it in the dashboard: URL `http://<that-machine>:4096`, token =
the server password. In the mobile app use the proxy address shown in the
dashboard (`https://your-companion/proxy/<id>`) with your companion access
token, or connect directly — see `docs/mobile-connect.md` in the repo root.

The companion must be able to reach the easydev server. If easydev runs on
your home PC and the companion on a VPS, the companion cannot dial into
your LAN: run the companion on the same machine/LAN, or join both to a
Tailscale/WireGuard network and use the VPN address as the server URL.

## Firewall guide

Only the companion port needs to be reachable; keep easydev's 4096 closed
to the internet (the proxy reaches it locally / over VPN).

```bash
# Companion on a VPS, direct (prefer Caddy HTTPS in front, see Caddyfile):
sudo ufw allow 8080/tcp
# With Caddy (recommended): expose 80/443 only, companion stays on localhost
sudo ufw allow 80/tcp && sudo ufw allow 443/tcp
sudo ufw deny 4096/tcp        # easydev: never public
```

- Cloud VPS: mirror the same rules in the provider security group.
- Home router: forward only the companion/Caddy port to the host; do **not**
  forward 4096. CGNAT connections cannot receive port forwards at all —
  use Tailscale or host the companion on a VPS that can reach your machine
  over VPN.
- Put HTTPS in front for anything beyond localhost (tokens travel in
  headers): use the included `Caddyfile`, set `TRUST_PROXY=true`, and bind
  the companion to localhost via your compose/port mapping
  (`127.0.0.1:8080:8080`).

## Development

```bash
./gradlew test          # unit + API tests (auth, AES-GCM, JWT, proxy)
./gradlew installDist   # build/install/easydev-companion/bin/easydev-companion
```

CI: `.github/workflows/companion.yml` builds, tests, smoke-tests the built
server, and uploads the distribution as the `easydev-companion` artifact.
