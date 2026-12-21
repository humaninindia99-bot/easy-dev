# Commands

Single source of truth: `packages/core/src/catalog.ts`
(`SLASH_COMMANDS_CATALOG`); `easydev commands [--json]` prints it live,
including your custom prompt commands. Status meanings: **implemented** =
works in the TUI today; **cli-only** = works via the CLI equivalent, slash
form not wired into the TUI yet; **planned** = not implemented (see
`TODO.md`). Feature-by-feature comparison: [FEATURE-MATRIX.md](FEATURE-MATRIX.md).

### implemented

| Command | Description | CLI equivalent | Origin |
|---|---|---|---|
| `/help` | List slash commands and keys | `easydev commands` | opencode |
| `/init` | Generate AGENTS.md for this project | — | opencode |
| `/models` | List available provider/model pairs | `easydev models` | opencode |
| `/agents` | List primary agents and subagents | `easydev agent list` | claude-code |
| `/sessions` | List sessions for this directory (/resume picker planned) | `easydev session list` | opencode |
| `/new` | Start a new session | — | opencode |
| `/undo` | Undo last snapshot (git shadow index) | — | opencode |
| `/redo` | Redo an undone snapshot | — | opencode |
| `/compact` | Summarize the session into a fresh one | — | opencode |
| `/share` | Create a read-only share link (own server) | `easydev session share <id>` | opencode |
| `/unshare` | Revoke the share link | `easydev session unshare <id>` | opencode |
| `/export` | Export the session as markdown | `easydev export <id> [--markdown]` | opencode |
| `/themes` | Cycle TUI themes | — | opencode |
| `/editor` | Compose the prompt in $EDITOR | — | opencode |
| `/details` | Toggle tool-call details | — | opencode |
| `/thinking` | Toggle thinking display | — | opencode |
| `/connect` | How to connect a provider (auth login) | `easydev auth login <provider>` | opencode |
| `/exit` (/quit) | Exit the TUI | — | opencode |
| `/review` | Review the working-tree diff for bugs | `easydev run "/review"` | codex |
| `/security-review` | Security review of the working-tree diff | `easydev run "/security-review"` | claude-code |
| `/commit` | Stage and commit with a generated message | `easydev run "/commit"` | claude-code |

### cli-only

| Command | Description | CLI equivalent | Origin |
|---|---|---|---|
| `/diff` | Show working-tree diff incl. untracked files | `easydev diff` | codex |
| `/doctor` | Diagnose install, config, providers, MCP, skills | `easydev doctor` | claude-code |
| `/status` | Project, git, model, agents, MCP, latest session | `easydev status` | codex |
| `/cost` (/usage) | Token usage and cost across sessions | `easydev cost` | claude-code |
| `/tools` | List built-in tools | `easydev tools` | easydev |
| `/skills` | List discovered skills | `easydev skills list` | claude-code |
| `/mcp` | List/add/enable/disable/remove MCP servers | `easydev mcp list` | claude-code |
| `/permissions` (/approvals) | Show effective permission rules for an agent | `easydev permissions [--agent plan]` | claude-code |
| `/config` | Show effective config (secrets redacted) | `easydev config` | claude-code |
| `/commands` | List slash + custom + built-in prompt commands | `easydev commands` | easydev |

### planned

| Command | Description | CLI equivalent | Origin |
|---|---|---|---|
| `/clear` | Clear conversation (= /new in Claude Code; use /new) | — | claude-code |
| `/memory` | View/edit AGENTS.md memory files | — | claude-code |
| `/hooks` | Manage lifecycle hooks from config | — | claude-code |
| `/add-dir` | Add an extra working directory | — | claude-code |
| `/vim` | Vim editing mode in the TUI | — | claude-code |
| `/statusline` | Custom status line | — | claude-code |
| `/mention` | Fuzzy @file/@agent mention picker | — | codex |
| `/feedback` (/bug) | File feedback/bug report | — | codex |

## Prompt commands (built-in + custom)

Built-in: `/review`, `/security-review`, `/commit` — they run through the
same custom-command path in the TUI and `easydev run "/review"`, and a user
command of the same name overrides the built-in.

Custom: `.easydev/command/<name>.md` (or `~/.config/easydev/command/`) with
frontmatter (description, agent, model), or the `command` config key.
Template supports `$ARGUMENTS`, `$1..$N`, `` !`shell` ``, and `@file`.

## CLI

```
easydev [path]                  TUI (Tab switches agent, Ctrl+P palette)
easydev run "<prompt>" [--model p/m] [--agent build] [--continue]
        [--session id] [--share] [--format json|text] [--file f] [--auto]
easydev serve|web [--port 4096] [--hostname 127.0.0.1]
easydev attach <url>            TUI against a remote server
easydev auth login|list|logout [provider]
easydev models [provider] [--refresh]
easydev agent create|list
easydev mcp add|list|auth|enable|disable|remove
easydev session list [--here] [--json] | show|rename|fork|share|unshare|delete [id]
easydev doctor|status [--json]  Diagnose / project+session status
easydev diff                    Working-tree diff incl. untracked files
easydev commands|tools|skills list [--json]
easydev config                  Effective config, secrets redacted
easydev permissions [--agent plan] [--json]
easydev stats|cost|usage | export <id> [--markdown] | import <file> | upgrade
easydev github install|run
easydev acp                     Agent Client Protocol (stdio JSON-RPC)
```

In the TUI prompt: `@path` attaches a file, `!cmd` runs a shell command.
`@agent` mentions are not routed to subagents yet (use the `task` tool /
ask the primary agent to delegate) — see TODO.md.
