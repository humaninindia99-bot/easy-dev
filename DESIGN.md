# Easy Dev — Design System

**Direction: a developer's instrument panel.** Not a chatbot toy, not an
AI-generated landing page. The product's proof is measurement: every answer
shows where it came from. The interface behaves like a well-made tool —
dense, legible, honest about state.

Machine-readable tokens live in [`design-tokens.json`](design-tokens.json)
(repo root) and are shared with the Android app. The website mirrors them as
CSS custom properties at the top of
`packages/companion/src/main/resources/static/index.html` (the companion
serves exactly one HTML file at `/` and `/app`, so the site is single-file
by construction — no build step, no framework).

## Signature: the route strip

Every chat answer carries a **route strip**: a mono, LTR instrument readout
under the answer with a 3px acid-lime start border.

```
gemini:gemini-2.5-flash [free] | latency 1.84s  first token 1.21s  96 tok/s  86 tokens | via [groq 429] → [gemini]
```

Contents, in order:

1. **Model that actually answered** (`provider:model`, bold mono).
2. **Badge**: `free` (Zen pool, lime outline), `local` (Ollama, steel
   outline), `your key` (connected provider, amber outline).
3. **Latency** (total), **first token** (TTFT), **tok/s** (completion
   tokens ÷ generation time, when usage is reported), **tokens**.
4. **Hops**: the fallback chain. Each hop is a chip with a status dot;
   failed hops are dimmed, struck through, and carry their reason
   (`429`, `timeout`, `503`). Successful final hop is full-contrast.

Data sources, in priority order: `X-EasyDev-Model` / `X-EasyDev-Hops`
response headers when the backend sends them; otherwise the streamed
chunk's `model`/`usage` fields; latency/TTFT are always measured
client-side. The strip appears immediately in a "routing…" state with a
live timer, so waiting is also instrumented. The landing page demos the
strip with three labelled sample scenarios (direct / cloud fallback /
down to local) using real model ids from the provider catalog.

The strip is always `dir="ltr"` (model ids and numbers read left-to-right)
even inside the RTL Persian UI; its labels localize.

## Color

Warm near-black, never pure black, never blue-gray. One sharp accent:
acid lime. Status colors are muted, earthy versions of green/amber/red —
they report state, they don't decorate.

| Token | Dark | Light (paper) | Use |
|---|---|---|---|
| `bg` | `#141210` | `#F4EFE3` | page |
| `surface` | `#1C1915` | `#FCF9F1` | panels, cards |
| `surface-2` | `#24201A` | `#EFE9DA` | raised rows, panel bars |
| `inset` | `#0F0D0B` | `#ECE5D4` | inputs, code, route strip |
| `border` | `#332E25` | `#DCD2BB` | hairlines |
| `border-strong` | `#4C4536` | `#B7AB8E` | panel edges, controls |
| `text` | `#EDE8DC` | `#221E15` | primary text |
| `muted` | `#ACA28F` | `#655C49` | secondary text |
| `faint` | `#8A8069` | `#6E6350` | labels, meta (≥4.5:1 on bg) |
| `accent` | `#C8F542` | `#C8F542` | fills, ticks, primary buttons |
| `on-accent` | `#1B2104` | `#1B2104` | text on accent |
| `accent-text` | `#C8F542` | `#4E6B00` | accent as text/links (paper needs the darker ink) |
| `ok` | `#93BC6E` | `#4E7A34` | healthy, success |
| `warn` | `#D9A441` | `#96690F` | limited, unknown, your-key badge |
| `err` | `#DE7A68` | `#B2442F` | failed hop, errors, down |
| `info` | `#8FA9B8` | `#47697E` | local badge/dot only |

Rules:

- **One accent.** Lime means "live / primary / measured". If everything is
  lime, nothing is. Status colors appear only as dots, badges and error
  text — never as fills or backgrounds (offline banner excepted).
- No gradients (the only one in the codebase is the neutral skeleton
  shimmer), no glow, no glass, no drop shadows except one soft panel
  shadow for floating surfaces (chat panel, picker popover, toast).
- Contrast: body text ≥ 7:1, muted ≥ 5.7:1, faint ≥ 4.5:1 in both themes
  (verified numerically; see `docs/DESIGN-LOG.md`).

## Typography

Persian-first. **Vazirmatn** (400/500/700/800) for UI text, **JetBrains
Mono** (400/600/700) for anything measured or machine-named: model ids,
numbers, code, the route strip, kickers. Loaded from Google Fonts with
Tahoma/system fallback so the page works fully offline-ish and in
restricted networks.

- Scale: 11 / 12 / 13 / 14 / 16 (base) / 18 / 22 / 28 / 40 (hero, fluid).
- Numbers are always tabular (`font-variant-numeric: tabular-nums`);
  Persian numerals in fa UI copy, Latin numerals inside the route strip
  and code.
- Headings are tight (line-height 1.35), body is generous (1.75 — Persian
  needs the air). Weight does the hierarchy work; size jumps are small.

## Spacing, radii, layout

- Spacing scale: 4 / 8 / 12 / 16 / 24 / 32 / 48 / 72.
- Radii are small and instrumental: 4 (chips, strip), 6 (controls),
  10 (panels). Pills only for badges/status. No `rounded-2xl` cards.
- Content max-width 1180px. **Editorial asymmetry**: landing and section
  heads use a 5fr/7fr split (statement / evidence), feature lists are
  numbered spec rows with hairline rules — never a 3-column card grid.
- Dense but breathable: tables and list rows over cards; cards only where
  a surface genuinely groups controls.
- Full RTL: logical properties (`margin-inline-start`, `padding-inline`)
  everywhere; `dir="ltr"` islands only for code, model ids, URLs, the
  route strip.

## Components

- **Header**: wordmark in mono with a 10px lime square tick (the only
  "logo"), text nav with a 2px lime underline for the current page,
  language + theme toggles. Mobile: hamburger → stacked nav.
- **Buttons**: primary = lime fill, dark text; secondary = surface with
  strong border; ghost = text only; danger = red text. 1px borders, 6px
  radius, bold 14px. Press = 1px translate.
- **Inputs**: inset background, hairline border, lime focus ring
  (3px wash + border). Labels are 13px muted above the field.
- **Segmented control**: inset track, selected segment gets surface fill
  + 2px lime underline (auth tabs, demo scenarios, theme/language).
- **Model picker**: custom listbox grouped **Connected (your key) / Free
  (Zen) / Local**, each row with a health dot (ok/warn/err), mono model
  id, muted sub-line (resolves-to / status detail), and badge. Esc and
  outside-click close it.
- **Tables**: hairline rows, 12px faint headers, mono ids, health dot
  before provider names. Wide tables scroll horizontally inside their
  wrap — the page never scrolls sideways.
- **Stat grid**: hairline-divided cells (1px gaps over border color),
  big mono numbers, 12px faint labels, quota meter in lime (amber >85%).
- **States**: skeleton shimmer while loading; dashed-border empty states
  with icon + one-line explanation + action; error states with the real
  error message in mono and a retry button; offline banner + auto-recover
  toast. Honest status everywhere: a provider is "connected" only when a
  real test said so, with `statusDetail` and last-checked time shown.
- **Icons**: inline SVG sprite, Lucide-style paths, **one stroke width
  (1.5)**, round caps, `currentColor`. No emoji icons anywhere.

## Motion

120–240ms, `cubic-bezier(.2,.7,.2,1)` ease-out. View entry is a 6px rise
+ fade; hovers are color-only; the demo types and resolves hops
sequentially. `prefers-reduced-motion` collapses all of it to instant.
Nothing bounces, nothing glows, nothing loops except the pending-hop dot
and the streaming caret.

## Voice

Persian micro-copy is short and direct — a colleague, not a marketer:
«هر جواب می‌گه از کجا اومد.» «کلید تو، اولویت تو.» Errors say what
happened and what to do («ورود با گوگل روی این سرور تنظیم نشده… با ایمیل
ادامه بده»). English is a full parity translation, same register, not a
literal gloss. Numbers and model names are never translated. Sample/demo
data is always labelled as sample («داده نمونه»).

## Forbidden list (self-check on every change)

No purple/indigo anything · no gradients (except skeleton shimmer) · no
glassmorphism · no glowing orbs · no emoji icons · no sparkle icons · no
rounded-2xl 3-column card grid · no pure black / blue-gray base · no
second accent color · no fake status (a green dot must be measured).
