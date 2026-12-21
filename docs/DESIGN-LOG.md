# Design log — website redesign (Part B)

## 2026-12-21 — Instrument-panel redesign

Replaced the single-card green dashboard page with a hash-routed SPA in the
same single file (`packages/companion/src/main/resources/static/index.html`,
~104 KB, no build step). The companion backend serves only this file at `/`
and `/app`, so everything (CSS, JS, icon sprite) stays inline; fonts load
from Google Fonts (Vazirmatn + JetBrains Mono) with system fallbacks.

### Screens

- **Landing** (`#/`) — asymmetric 5/7 hero; interactive route-strip demo
  with three labelled sample scenarios (direct / cloud fallback / down to
  local) using real catalog model ids; numbered spec rows; live alias
  table from `/config/public` (+ `/v1/models` when signed in); APK + CLI.
- **Sign in** (`#/signin`) — email/password + Google button; when
  `googleClientId` is null (backend 501 path) shows an honest dashed
  notice instead of a dead button.
- **Dashboard** (`#/app`) — usage stat grid + quota meter, recent
  requests table (alias/provider/model/tokens/status), servers CRUD with
  proxy copy + connection test, Zen API keys (shown once).
- **Web chat** (`#/chat`) — streaming chat + file upload (`/media/upload`),
  grouped model picker (Connected / Free / Local, health dots), route
  strip on every answer, legend card, Enter-to-send.
- **Connect AI** (`#/connect`) — connected providers with measured status,
  `statusDetail`, last-checked; connect form; OpenRouter OAuth; Ollama
  detect; full catalog table with docs links.
- **Models / Status** (`#/models`) — alias table (badges, capabilities,
  resolves-to, provider chain as hops), real provider models, `/health`,
  zen pool providers, admin provider-health table when admin. Public
  visitors see aliases from `/config/public` + sign-in prompt (the
  `/v1/models` endpoint requires auth).
- **Settings** (`#/settings`) — account, theme, language, active sessions
  (`GET/DELETE /me/sessions`), log out everywhere, delete account.
- **Admin** (`#/admin`) — overview stats, provider health, user ban/unban.
- **Docs / Privacy** (`#/docs`, `#/privacy`) — API reference incl. the
  route-strip headers, curl example, privacy text.

All previous API calls preserved 1:1 (auth, refresh rotation, servers,
proxy test, providers, api-keys, usage, models, chat streaming, media
upload, admin, google, apk download, test-mode banner, fa/en + RTL).

### Route strip data

Reads `X-EasyDev-Model` and `X-EasyDev-Hops` headers defensively:
JSON array of strings/objects, or `a:model(429)>b:model` chains, or
`provider/model:timeout` tokens, optional `@412ms` per hop. Falls back to
stream chunk `model`/`usage`; latency + TTFT always measured client-side;
tok/s = completion tokens ÷ (end − first token). Badge: local for
ollama, "your key" when the answering provider is a connected user
provider, else free. Strip shows a live "routing… 1.2s" state while
waiting. **Backend TODO (other agent): emit those two headers on
`/v1/chat/completions`** — until then hops simply don't render and the
model comes from the stream chunk (which Zen rewrites to the requested
alias, so the strip may show the alias rather than the real model).

### Decisions

- Warm near-black `#141210` + acid lime `#C8F542` as the single accent;
  paper light mode `#F4EFE3` with darker lime ink `#4E6B00` for text
  (lime-on-paper fails contrast; lime stays as fill).
- Vazirmatn Persian-first; mono for everything measured. Tabular numbers.
- Editorial asymmetry + spec rows instead of card grids; radii 4/6/10.
- Lucide-style inline SVG sprite, stroke 1.5, zero emoji (removed the old
  🔐/🛰/💻/📎/🧑/🤖).
- Theme: system preference first, persisted toggle, pre-paint script to
  avoid flash. Language persisted, full fa/en parity, logical CSS props.
- States: skeletons, dashed empty states, error + retry, offline banner.
- `design-tokens.json` at repo root for the Android agent; DESIGN.md is
  the human-readable system.

### Forbidden-list self-check

Purple/indigo: none (grep clean). Gradients: only the neutral skeleton
shimmer. Glassmorphism/backdrop-filter: none. Glowing orbs: none. Emoji
icons: none. Sparkle icons: none. Rounded-2xl 3-col card grid: none
(max radius 10px panels; features are spec rows). Pure black/blue-gray:
base is warm `#141210`. Second accent: none — status colors are dots/
badges/text only.

### Verification

- No headless browser in the sandbox (no chromium/firefox/playwright), so
  no screenshots. Instead:
  - `node --check` on all 6 extracted script blocks: clean.
  - Node `vm` DOM-stub smoke test: all 10 views render without errors
    (landing, signin, docs, privacy, models, dashboard, chat, connect,
    settings, admin), model picker grouping verified
    (Connected/Free/Local).
  - `parseHops` unit-checked against 7 header formats incl. JSON,
    parenthesized reasons, `:timeout` tails, `@ms`, empty/null.
  - Served via `python3 -m http.server`, `GET /index.html` → 200.
  - Contrast computed numerically: dark text 15.3:1, muted 7.4:1, faint
    4.8:1, accent 14.8:1, err 6.3:1; light text 14.5:1, muted 5.8:1,
    faint 5.1:1, accent-text 5.3:1, err 4.9:1. (Faint was bumped from
    4.1/3.5 to pass AA.)
  - Horizontal-scroll audit: tables wrapped in `.tbl-wrap{overflow-x:auto}`,
    route strip wraps, `pre.code` scrolls internally, hero/chat grids
    collapse ≤960px, nav collapses to hamburger. Focus-visible ring on
    all interactive elements; aria labels on icon buttons, picker
    listbox semantics, `aria-live` on chat log.
- **Still needs a real-browser pass** (parent/user): visual check of RTL
  landing + chat at mobile width, Google button rendering when
  `GOOGLE_CLIENT_ID` is set, and the strip once backend headers land.

### Known gaps / TODO

- Backend: emit `X-EasyDev-Model` / `X-EasyDev-Hops` (format documented in
  DESIGN.md + docs page). Until then, no hop chain in live chat.
- `/v1/models` requires auth, so the public models table can't show
  resolves-to/chain; a public read-only variant would fix the landing.
- Chat history is in-memory only (same as before); no persistence.
- Fonts depend on Google Fonts CDN; self-hosting Vazirmatn woff2 would
  need the backend to serve static assets (currently only index.html).
