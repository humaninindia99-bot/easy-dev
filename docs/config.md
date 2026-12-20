# Config
JSON/JSONC + `easydev.schema.json`. Precedence: remote defaults < global
`~/.config/easydev/easydev.json` < `EASYDEV_CONFIG` < project
`easydev.json`/`.easydev/` < `EASYDEV_CONFIG_CONTENT`. `{env:VAR}` and
`{file:path}` substitution. Keys: model, small_model, provider, agent,
command, mcp, permission, tools, formatter, lsp, instructions, keybinds,
theme, share, autoupdate, plugin, disabled_providers, server.
`AGENTS.md`/`CLAUDE.md` (project + global) load into the system prompt;
`/init` generates AGENTS.md.
