# Easy Dev — Design System

**One place to write; everything happens there.** The web UI is a single
conversation. Assistant, coding, file analysis, image generation, terminal
and team bots all live inside that one chat. No capability gets its own
page, tab or menu.

Machine-readable tokens live in [`design-tokens.json`](design-tokens.json)
(repo root). The website mirrors them as CSS custom properties at the top
of `packages/companion/src/main/resources/static/index.html` (single file,
no framework, no build step).

## Layout

Only three things on screen:

1. **Sidebar** — 264px, on the right in RTL (drawer on mobile): new chat,
   search, the conversation list (saved chats, bots, channels), and at the
   bottom the user name, which opens Settings.
2. **Conversation** — max width 720px, centered.
3. **Composer** — stuck to the bottom, above the keyboard
   (`100dvh` + safe-area).

No header menu, no link footer, no second column. Old routes redirect to
`#/chat` and open the relevant surface (settings modal, model picker,
`/run` prefill, file attach). `#/signin` stays; sending while signed out
opens the sign-in modal without losing the typed text.

Where old pages went:

| Old page | New place |
|---|---|
| chat, coding, team | the conversation itself |
| sessions | sidebar |
| files | attach in the composer |
| terminal, git | `/run` in the conversation (approval card first) |
| models | small model button in the composer (default: auto) |
| connect, skills, settings, app, admin | one Settings modal, collapsible sections; admin only for admins |
| features, docs, privacy, landing | two small links, Help and Privacy, inside Settings; the welcome page is the empty conversation |

## Composer

Multiline text, `+` (attach file, generate image, run command), model
button, microphone when the browser supports it, send/stop. The user never
picks a mode; detection is automatic:

- Plain text or code → `POST /v1/chat/completions`, `stream:true`,
  `model:"auto"` (`easydev-free-code` when the text contains code).
- File (drag, paste, pick) → `POST /media/upload`, returned `context`
  appended to the message.
- «یه عکس از … بساز / بکش» or `/image` → `POST /media/generate-image`
  `{prompt,width,height,model:"flux"}`; the returned `url` is fetched with
  the Authorization header and shown as a blob. Ambiguous image requests
  get a text answer with a «همین رو عکس کن» button instead.
- `/run <command>` → approval card (run / cancel), then
  `POST /terminal/run`; stdout, stderr and exit code are shown.
- `@bot` → `POST /team/bots/{id}/messages`; approval cards decide via
  `/team/approvals/{id}/decide`. `#channel` →
  `POST /team/channels/{id}/messages`. Typing `@` or `#` opens the list.

History auto-saves (`GET/POST /chat/sessions`,
`POST /chat/sessions/{id}/messages`); there is no Save button. The title
comes from the first message. Fork, share, export and undo live in the
`⋯` menu above the conversation. Enter sends, Shift+Enter is a new line;
on mobile Enter is a new line.

## Messages

- User message: light gray box. Answer: plain text, no bubble, no avatar.
- Code: LTR, with copy and download buttons.
- Under each answer one small line: model, latency, route (from the
  `X-EasyDev-Model` and `X-EasyDev-Hops` headers); details expand on tap.
  No fabricated numbers.
- Errors say what happened and offer «دوباره» (retry). The user's text is
  never cleared on failure.
- Stop mid-stream uses `AbortController`; switching conversations never
  pours an answer into the wrong one.
- Markdown is rendered safely (escape first).

## Team (MausBot capabilities, in this chat)

Bots are contacts (`@` list), channels are `#`. Creating/editing a bot
(role, instructions, model, memory, approval level) happens in a temporary
side drawer. Approval cards cover every command or file write. A bot's
files and terminal are in that conversation's `⋯` menu. Scheduled jobs and
webhooks live in Settings → Routines, connected apps and engines (Claude
Code, Codex, …) in Settings → Connections, with real status. Routine
results arrive in the bot's conversation.

## Color

Black and white. Red is only for errors. The primary button is filled with
the text color.

| Token | Light | Dark |
|---|---|---|
| `bg` | `#FCFCFB` | `#101217` |
| `text` | `#16181D` | `#E9EAEE` |
| `muted` | `#666B73` | `#9A9FA9` |
| `border` | `#E2E4E7` | `#282C35` |
| `surface` | `#F2F3F4` | `#191C23` |
| `err` | `#B3261E` | `#F2B8B5` |

## Typography and shape

- Vazirmatn 400 / 500 / 700. JetBrains Mono only for code (and model ids).
  Body text 16px.
- Corners 6px. Shadow only for menus and modals.
- Full RTL with logical properties. Code and model names are LTR.
- Mobile 390px: no horizontal scroll, composer above the keyboard,
  targets at least 44px.
- Accessibility: full keyboard operation, visible focus, `aria-live` for
  answers, `prefers-reduced-motion` respected.

## Forbidden

Gradients, glow, purple, emoji as icons, three-card rows, eyebrow labels
above headings, 01/02 numbering, entry animations, fabricated claims or
statistics.

## Cyrus scene

The tomb-and-kings canvas code is kept unchanged. It shows only in the
empty conversation, below the composer (reachable by scrolling), never in
the middle of a conversation, and its animation loop stops while hidden.
