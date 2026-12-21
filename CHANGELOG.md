# Changelog
## Unreleased
- Slash-command catalog (`packages/core/src/catalog.ts`) + docs/commands.md
  rewrite and docs/FEATURE-MATRIX.md (agents/subagents/tools/MCP/skills/
  permissions/todos/diff/git/files/share/export vs OpenCode/Claude/Codex).
- New CLI: `doctor`, `status`, `diff`, `cost`/`usage`, `commands`, `tools`,
  `skills list`, `config` (secrets redacted), `permissions`/`approvals`;
  `session show|rename|fork|share|unshare|delete`; `mcp enable|disable|remove`.
- Built-in prompt commands `/review`, `/security-review`, `/commit`
  (user-overridable). Skills also discovered from `.claude/skills`,
  `.agents/skills`, `.opencode/skill`. Agent frontmatter now parses
  `tools:`/`permission:`/`disable:`.
- Todos are persisted in SQLite (survive restart; fork/export/import carry
  them; session delete cleans todos/shares).
## 0.1.0
- Initial release: core engine, providers registry (75+), tools, permissions,
  sessions/SQLite, server REST+SSE+OpenAPI, TUI, CLI, MCP, skills, plugins,
  LSP/formatters, snapshots, share, web UI, VS Code extension, ACP, GitHub Action.
