# Agents
Primary (Tab to switch): `build` full access, `plan` read-only/asks.
Subagents: `general`, `explore` — invoked via the task tool or @mention.
Custom: `.easydev/agent/<name>.md` or `~/.config/easydev/agent/<name>.md`
with frontmatter (description, mode, model, temperature, tools, permission)
or `agent` config. Subagents run in child sessions linked to the parent.
