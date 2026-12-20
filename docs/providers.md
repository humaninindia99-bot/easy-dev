# Providers
75+ providers in the built-in registry (`easydev models [provider]`,
`easydev models --refresh` pulls models.dev and caches it). Any
OpenAI-compatible endpoint: set `provider.<id>.baseURL` + `apiKey` in
config. Credentials: `~/.local/share/easydev/auth.json` (0600) or env vars.
Model per agent/session/global: `"model": "anthropic/claude-sonnet-4-5"`,
`"small_model"` for titles/summaries. Per-model temperature/top_p/
reasoningEffort/maxTokens under `provider.<id>.models.<model>`.
Usage and cost are tracked per session (`easydev stats`).
