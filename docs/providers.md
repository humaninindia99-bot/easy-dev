# Providers

## Free models, zero setup: `easydev`

```bash
easydev auth login easydev   # paste your personal edz_... key
easydev                      # default model: easydev/easydev-free-code
```

The `easydev` provider points at `https://easy-dev.aivern.online/v1`
(Easy Dev Zen). Create the personal `edz_...` key in the website
settings; the login prompt does not echo it, and it is stored in
`~/.local/share/easydev/auth.json` (0600). `EASYDEV_API_KEY` works too.
Models: `easydev-free-code` (default), `easydev-free-fast`,
`easydev-free-vision`, `easydev-free-reasoning`, `auto`, `easydev-local`.
The old `zen/<model>` spelling still works as a legacy alias. A daily
token quota applies to regular accounts. Tool calls are sent in the
standard OpenAI shape; whether a given free upstream honours them
depends on the route Zen picks, so test with your model before relying
on it (not verified live against every `easydev-free-*` alias).

On the server side, Zen only routes to a provider when its key is in
the server environment (`GROQ_API_KEY`, `GEMINI_API_KEY`,
`OPENROUTER_API_KEY`, `ZAI_API_KEY`, … — full list in
`packages/companion/README.md`). No key ever goes in `index.html` or git.
The model picker only shows what `GET /v1/models` returns.

## Free-tier and keyless providers (CLI)

`easydev models --free` lists them with their terms. Highlights:

| Provider | Free terms / caveat |
|---|---|
| `easydev` | Personal `edz_` key; daily quota for regular accounts. |
| `groq` | Free plan, per-model daily limits, no card. |
| `google` (Gemini) | AI Studio free tier; free-tier data may be used to improve Google products. |
| `openrouter` | `:free` models are $0 but capped; lineup rotates. |
| `zai` | GLM flash models priced Free; other GLM models on the key are billed. |
| `kilo` | Anonymous free models, per-IP limits; free routes may log prompts/outputs. Keyless needs `KILO_KEYLESS_ENABLED=true`. |
| `ovh` | Anonymous 2 requests/min per IP per model; keyed chat is billed. Keyless needs `OVH_KEYLESS_ENABLED=true`. |
| `aihorde` | Volunteer workers serve prompts — never send personal/confidential data. Keyless needs `AIHORDE_KEYLESS_ENABLED=true`. |
| `cerebras` | Trial credit only; no permanent free tier. |
| `ollama` / `lmstudio` / `llamacpp` / `vllm` | Local/self-hosted; nothing leaves your machine. |
| `freellmapi` | Optional local sidecar (`http://127.0.0.1:3001/v1`, `FREELLMAPI_API_KEY`, model `auto`). **Personal experimentation only** per the upstream project — do not expose it to public users without the site owner's approval and a check of each upstream provider's terms. On the companion it additionally requires `FREELLMAPI_ENABLED=true` and is never offered in Connect AI. |

Keyless tiers are **opt-in only**: without `*_KEYLESS_ENABLED=true`
there is no credential and nothing is sent. See [privacy.md](privacy.md).

## Everything else

75+ providers in the built-in registry (`easydev models [provider]`,
`easydev models --refresh` pulls models.dev and caches it; builtin-only
entries such as `easydev` are always merged back in). Any
OpenAI-compatible endpoint: set `provider.<id>.baseURL` + `apiKey` in
config. Credentials: `~/.local/share/easydev/auth.json` (0600) or env
vars. Model per agent/session/global:
`"model": "anthropic/claude-sonnet-4-5"`, `"small_model"` for
titles/summaries. Per-model temperature/top_p/reasoningEffort/maxTokens
under `provider.<id>.models.<model>`. Usage and cost are tracked per
session (`easydev stats`, `/cost` in the TUI).
