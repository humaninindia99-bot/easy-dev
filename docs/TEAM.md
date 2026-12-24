# Easy Dev Team (agent roster)

Original implementation of the "team of agents in a chat app" shape
(inspired by OpenMausBot's feature set; no code or assets copied).

## What you get

- **Bots as contacts** — create/edit/duplicate/pin/hide/delete, each with
  emoji avatar, role, personality, standing instructions, its own model,
  engine, approval level, computer, voice and Markdown memory.
  Four starter bots are seeded per account (Chief of Staff, Coder,
  Researcher, Writer).
- **Channels** — group bots per context with shared instructions,
  member roster and responder rules (`auto` keyword routing, `lead`,
  `mention` with `@Name`).
- **Approvals** — `/run <cmd>` and `/write <path>` in a bot chat become
  Allow/Deny cards; approved actions run in a per-user/per-bot sandbox
  workspace on the server. `full` approval level runs directly.
- **Computer panel** — per-bot server workspace: file list + terminal.
  `local` computer is reported unavailable until a local companion pairs.
- **Triggers** — schedules (interval or weekday+time, Asia/Tehran),
  webhooks (`POST /team/hooks/{id}`, secret shown once, stored hashed),
  manual/app-event runs, run history, pause/resume, overlap guard.
- **Engines (bring your own agent)** — Zen default, any OpenAI-compatible
  endpoint (key AES-GCM encrypted, never returned), CLI engines on the
  server, and on Windows the desktop app detects/runs locally installed
  Claude Code, Codex, Grok, OpenCode and Easy Dev CLIs on your own
  logins, with an approval prompt before every run. ACP engines can be
  registered; chatting through ACP is not implemented yet.
- **Connected apps** — Gmail/Slack/GitHub/Notion/Linear/Composio/MCP
  catalog with honest connection state (existing Connect AI / MCP data
  is reused; API keys are stored encrypted).
- **Voice** — spoken replies (browser/Android TTS, per-bot voice toggle)
  and dictation where the platform supports it.
- **Team portability** — export the whole team (bots, channels, triggers,
  engines without secrets) as one Markdown file; import it back with
  routines paused and no credentials carried.
- **Search** across bots, channels, triggers and messages.

Surfaces: web `#/team`, Windows desktop (same UI + local engine bridge,
Ctrl+Shift+T), Android native Team tab. All data is per-account isolated
on the companion server (`/team/*` API, JWT required).
