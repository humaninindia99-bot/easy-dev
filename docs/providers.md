# Providers
75+ providers in the built-in registry (`easydev models [provider]`,
`easydev models --refresh` pulls models.dev and caches it). Any
OpenAI-compatible endpoint: set `provider.<id>.baseURL` + `apiKey` in
config. Credentials: `~/.local/share/easydev/auth.json` (0600) or env vars.
Model per agent/session/global: `"model": "anthropic/claude-sonnet-4-5"`,
`"small_model"` for titles/summaries. Per-model temperature/top_p/
reasoningEffort/maxTokens under `provider.<id>.models.<model>`.
Usage and cost are tracked per session (`easydev stats`).

## Easy Dev Zen (free models, no provider key)
Run the companion (`packages/companion`, see its README) and sign in once:
```bash
easydev auth login zen --url http://YOUR_HOST:8080          # email + password
easydev auth login zen --url http://YOUR_HOST:8080 --register   # create the account
easydev auth login zen --url http://YOUR_HOST:8080 --key edz_...   # key made in the web dashboard
easydev models zen          # live catalog from GET /v1/models
easydev run "hello"         # default model becomes zen/auto after login
```
Models: `zen/auto`, `zen/easydev-free-fast|code|vision|reasoning`. The key is stored
in `auth.json` (0600) together with the companion URL; override per shell with
`EASYDEV_ZEN_URL` / `EASYDEV_ZEN_API_KEY`. Wrong address? A page that answers with
HTML instead of JSON is reported as "This address is not an Easy Dev API".
