# Plugins & skills
Plugins: `.easydev/plugin/*.ts`, `~/.config/easydev/plugin/`, or npm names in
`plugin` config. Hooks: event, tool.execute.before/after, chat.message,
permission.ask, shell.env, config, auth. Custom tools: `.easydev/tool/*.ts`.
Typed helpers: `@easydev/plugin` (definePlugin/defineTool).
(Claude-style hooks in settings JSON are not supported; plugins are the
mechanism.)
Skills: `SKILL.md` folders discovered from `.easydev/skill/<name>/`
(highest precedence), `.claude/skills/`, `.agents/skills/`,
`.opencode/skill/`, `~/.config/easydev/skill/` and `~/.claude/skills/`;
loaded on demand via the skill tool. List them with `easydev skills list`.
