# Plugins & skills
Plugins: `.easydev/plugin/*.ts`, `~/.config/easydev/plugin/`, or npm names in
`plugin` config. Hooks: event, tool.execute.before/after, chat.message,
permission.ask, shell.env, config, auth. Custom tools: `.easydev/tool/*.ts`.
Typed helpers: `@easydev/plugin` (definePlugin/defineTool).
Skills: `.easydev/skill/<name>/SKILL.md`, discovered and loaded on demand
via the skill tool.
