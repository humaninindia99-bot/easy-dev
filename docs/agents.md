# Agents
Primary (Tab to switch): `build` full access, `plan` read-only/asks.
Subagents: `general`, `explore` — invoked via the task tool (child sessions
linked to the parent). `@agent` mentions are not routed yet.
Custom: `.easydev/agent/<name>.md` or `~/.config/easydev/agent/<name>.md`
with frontmatter (description, mode, model, temperature,
`tools: bash=false, edit=false`, `permission: edit=ask, bash=deny`,
`disable: true`) or the `agent` config key. `easydev agent create|list`.
