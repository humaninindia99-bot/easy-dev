# Skills

Skills are reusable capability packages that teach an agent how to do a
specific job well — a workflow, a checklist, domain conventions, and
guardrails — in a `SKILL.md` definition.

## Status

🟡 Phase 5 implemented: a built-in catalog, install (from catalog or raw
`SKILL.md` content), enable/disable, delete, and per-agent assignment via
the API/UI. There is **no remote marketplace** yet — no third-party
registry, update channel, or skill signing. See
[../docs/PHASES.md](../docs/PHASES.md).

## Built-in catalog

The 24 built-in skills are embedded as `SKILL.md` content in the backend
(not as folders in this directory) and served from
`GET /api/skills/catalog`; install one with
`POST /api/skills/install {"catalog_id": "<id>"}`:

| Catalog ID | Purpose | Typical agent |
|---|---|---|
| `code-review` | Structured review: correctness, security, tests, maintainability | Code Reviewer |
| `security-audit` | Threat-focused audit of auth, secrets, injection, permissions | Security Engineer |
| `tdd` | Test-driven development: failing test first, minimal implementation, refactor | Backend / Frontend / QA |
| `debugging` | Systematic reproduce → isolate → hypothesise → verify debugging | Debugging Agent |
| `documentation` | Accurate, example-driven docs that match implemented behaviour | Documentation Agent |
| `research-first` | Research official docs and existing code before implementing | Research Agent / Architect |

Custom skills install with
`POST /api/skills/install {"name": "…", "content": "<SKILL.md>"}` and then
behave exactly like catalog skills: enable/disable with
`PATCH /api/skills/{id}`, remove with `DELETE /api/skills/{id}`, assign to
agents from the Skills view.

## Format

Each skill lives in its own folder with a `SKILL.md`:

```
skills/
└── example-code-review/
    └── SKILL.md
```

`SKILL.md` starts with YAML frontmatter, followed by Markdown instructions:

```markdown
---
name: example-code-review
description: When to use this skill, in one or two sentences.
---

# Example Code Review

Step-by-step instructions the agent follows…
```

Frontmatter fields:

| Field | Required | Meaning |
|---|---|---|
| `name` | yes | Unique kebab-case identifier |
| `description` | yes | When the skill applies — used for discovery/selection |
| `version` | no | Skill version (semver) |
| `tools` | no | Tools the skill expects (subject to agent permissions) |

## Compatibility

The format is intentionally aligned with `SKILL.md`-style definitions used
by Claude Code, OpenCode, Codex, and ECC so skills can be imported across
tools. Compatibility adapters may translate frontmatter differences;
behaviour is not assumed identical across providers, and imported skills
should be reviewed before enabling.

## Security

Skills are instructions that influence agent behaviour — treat third-party
skills as untrusted code:

- Review a skill's full content before installing or assigning it.
- A skill can never grant an agent tools, accounts, paths, or approvals;
  agent permissions always win.
- Skills must not contain secrets or instruct agents to exfiltrate data,
  bypass approvals, or circumvent provider limits.

## Example

[`example-code-review/SKILL.md`](example-code-review/SKILL.md) is a working
example you can import and assign to the Code Reviewer agent.
