# Permissions
`allow | ask | deny` per tool and pattern:
```json
{ "permission": { "bash": { "git *": "allow", "rm *": "ask" }, "edit": "ask", "webfetch": "deny" } }
```
Most specific pattern wins. Interactive prompt: once / always (session) /
reject. Paths outside the project root ask via `external_directory`.
Per-agent overrides in agent config/frontmatter
(`permission: edit=ask, bash=deny`). Inspect the merged result with
`easydev permissions [--agent plan] [--json]`. There is no OS sandbox or
worktree isolation yet — the permission gate is the boundary.
