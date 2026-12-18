# ECC Integration (compatibility layer)

EASY DEV studies [affaan-m/ecc](https://github.com/affaan-m/ecc) as an
important reference for its skills ecosystem: agents, skills, rules, hooks,
memory systems, continuous learning, research-first development,
test-driven development, security scanning, context optimisation,
multi-agent workflows, and MCP integration.

## Status

🟡 **Compatibility mapping documented and partially implemented (Phase 5).**

Verified upstream (checked 2026-12-18 via the GitHub API): ECC
(affaan-m/ECC) is MIT-licensed (Copyright (c) 2026 Affaan Mustafa) and
describes itself as "the agent harness performance optimization system" —
skills, instincts, memory, security and research-first development for
Claude Code, Codex, OpenCode, Cursor and beyond. Its layout includes
`agents/*.md` role definitions, ~329 `skills/<name>/SKILL.md` packages,
~99 `commands/*.md` slash commands, per-language `rules/` folders, and
`hooks/` configuration for several harnesses. EASY DEV adapts these
*concepts* with original content; no ECC files are copied verbatim, and
the MIT attribution above is preserved.
No ECC code or content is vendored in this repository. The EASY DEV
surfaces ECC concepts map onto — skills catalog/install/assign, agent
definitions, lifecycle hooks, layered memory, workflow templates, MCP
configuration with explicit permission — now exist natively (see
[../../docs/PHASES.md](../../docs/PHASES.md)). Importing actual ECC
packages automatically is **not** implemented yet; ECC `SKILL.md` content
can be installed manually through the skills install API after review.

## Principles

1. **Do not blindly copy.** Inspect ECC's repository, documentation,
   installation process, supported adapters, license, and security model
   before adapting anything.
2. **Attribution and licensing.** Preserve upstream attribution and comply
   with ECC's license for any adapted material. If license terms are unclear
   for a component, reimplement the concept cleanly instead of copying it.
3. **No identical-behaviour assumption.** ECC components target specific
   harnesses (e.g. Claude Code); they may not behave identically across
   providers or inside EASY DEV's orchestrator. Each adapted component gets
   its own tests.
4. **Untrusted by default.** Third-party skills/hooks are executable
   instructions. They install only with explicit user action, run under
   per-agent permissions, and are reviewed like code.

## Compatibility mapping

| ECC concept | EASY DEV equivalent | Status |
|---|---|---|
| Agents (role definitions, system prompts) | Agent definitions: 12 seeded default agents + custom agents with per-agent instructions, account/model, skills, permissions | ✅ Native equivalent; ECC agent files are not auto-imported |
| Skills (`SKILL.md`) | 24-skill built-in catalog (ECC-inspired originals: planner, architect-review, tdd-guide, security-reviewer, build-error-resolver, autonomous-loops, context-budget, verification-loop, continuous-learning, api-design, frontend/backend patterns, migrations, deployment, docker, …) + install by `catalog_id` or raw SKILL.md, enable/disable, per-agent assignment | 🟡 Catalog native; no ECC package importer/marketplace yet |
| Rules (project conventions) | Hooks/rules manager (`log` / `block_pattern`) + project memory | 🟡 Enforcement hooks exist; rule-file import not implemented |
| Hooks (lifecycle) | `before_terminal` / `before_file_write` hooks with 403-on-block + audit events, plus 8 ECC-inspired installable presets (`GET /api/hooks/presets`): block rm -rf, force-push, .env/SSH-key writes, curl\|sh, secret commits, DROP DATABASE, terminal audit log | 🟡 Two lifecycle points; before/after task & completion hooks open |
| Memory / instincts / continuous learning | Layered memory (user/project/agent/task/team) with search + project isolation | 🟡 Storage/search native; instinct extraction/continuous learning not implemented |
| Research-first development | Built-in `research-first` catalog skill + workflow template | ✅ Adapted as original content, not copied |
| Test-driven development | Built-in `tdd` catalog skill | ✅ Adapted as original content, not copied |
| Security scanning | Built-in `security-audit` skill, dangerous-command policy, CI secret scanning | 🟡 Partial; no ECC scanner integration |
| Context optimisation | Shared task context + event log + memory retrieval | 🟡 No automatic context compression yet |
| Multi-agent workflows | Workflows engine; built-in PLAN→…→DELIVERY chain over default agents | ✅ Native equivalent |
| MCP integration | Stdio MCP execution (`tools/list`/`tools/call`) behind explicit per-server permission, timeout, audit | 🟡 No OS-level sandbox; stdio transport only |

Where a row says "adapted", the EASY DEV content was written for this
project from the concept, not copied from ECC files. If any ECC material
is ever adapted directly, it will carry the attribution and license
notices its license requires, recorded in the Attribution section below.

## Attribution

ECC is created by its upstream authors at
https://github.com/affaan-m/ecc. EASY DEV is an independent project and is
not affiliated with or endorsed by ECC or its authors. Any future adapted
material will carry the notices its license requires, recorded here.
