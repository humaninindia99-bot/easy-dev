// Easy Dev TUI — full-screen, OpenCode-style terminal UI.
// Alternate screen, raw-mode input, centered logo home screen, bordered
// prompt box with agent/model line, slash + @file menus, command palette,
// model/agent/session pickers, streaming markdown, tool cards with colored
// diffs, sessions/todos sidebar, status bar, mouse-wheel + PgUp/PgDn scroll,
// permission & question modals. Zero dependencies (raw ANSI), Node + Bun.
import { readFileSync, existsSync } from "node:fs";
import { join, basename } from "node:path";
import { spawn } from "node:child_process";
import { Engine } from "../../core/src/engine.ts";
import { loadCommands, expandCommand } from "../../core/src/extensions.ts";
import { loadProviders } from "../../core/src/providers.ts";
import { walk } from "../../core/src/tools.ts";
import { displayLine, hasRTL, textWidth, mouseEnabled, InputTokenizer, colorEnabled, frameWidth, statusLine, collapsedToolLine, fuzzyMatch } from "./term.ts";
export { displayLine, displayText, shapeArabic, mouseEnabled, InputTokenizer, colorEnabled, frameWidth, statusLine, collapsedToolLine, fuzzyMatch } from "./term.ts";

// Monochrome by design: grayscale accents only. Color is reserved for
// diff +/- lines (and errors); NO_COLOR / TERM=dumb removes even that.
export const THEMES: Record<string, { accent: string; muted: string; bg: string }> = {
  dark: { accent: "\x1b[38;5;255m", muted: "\x1b[38;5;245m", bg: "" },
  light: { accent: "\x1b[38;5;16m", muted: "\x1b[38;5;240m", bg: "" },
  mono: { accent: "", muted: "\x1b[2m", bg: "" },
};
export const SLASH_COMMANDS = ["/help", "/init", "/models", "/agents", "/sessions", "/resume", "/new", "/clear", "/undo", "/redo",
  "/compact", "/share", "/unshare", "/export", "/themes", "/editor", "/details", "/thinking", "/connect",
  "/status", "/cost", "/diff", "/doctor", "/tools", "/skills", "/mcp", "/permissions", "/config", "/commands", "/exit"];
const SLASH_DESC: Record<string, string> = {
  "/help": "show commands & shortcuts", "/init": "create AGENTS.md", "/models": "switch model",
  "/agents": "switch agent", "/sessions": "resume a session", "/new": "new session",
  "/undo": "undo last change", "/redo": "redo", "/compact": "compact context",
  "/share": "share session", "/unshare": "unshare", "/export": "export markdown",
  "/themes": "cycle theme", "/editor": "compose in $EDITOR", "/details": "expand/collapse tool output",
  "/resume": "resume a previous session", "/clear": "clear and start fresh", "/status": "model, tokens, cost, session",
  "/cost": "token usage and cost", "/diff": "working-tree diff", "/doctor": "diagnose install/config",
  "/tools": "list built-in tools", "/skills": "list discovered skills", "/mcp": "list MCP servers",
  "/permissions": "effective permission rules", "/config": "effective config (redacted)", "/commands": "list slash commands",
  "/thinking": "toggle thinking", "/connect": "connect a provider", "/exit": "quit",
};

// ---------- ANSI helpers ----------
const COLOR = colorEnabled(process.env, Boolean(process.stdout.isTTY));
const c = (code: string) => (COLOR ? code : "");
const R = c("\x1b[0m"), B = c("\x1b[1m"), DIM = c("\x1b[2m");
// Grayscale UI; green/red survive only for diff +/- and errors.
const GREEN = c("\x1b[32m"), RED = c("\x1b[31m"), YEL = c("\x1b[38;5;245m");
const CYAN = c("\x1b[38;5;250m"), WHITE = c("\x1b[38;5;255m");
const strip = (s: string) => s.replace(/\x1b\[[0-9;]*m/g, "");
export const visWidth = (s: string) => textWidth(strip(s));
function pad(s: string, w: number): string {
  const d = w - visWidth(s);
  return d > 0 ? s + " ".repeat(d) : s;
}
function trunc(s: string, w: number): string {
  if (visWidth(s) <= w) return s;
  let out = "", n = 0;
  for (const ch of strip(s)) { const cw = textWidth(ch); if (n + cw > w - 1) break; out += ch; n += cw; }
  return out + "…";
}
export function wrapText(text: string, width: number): string[] {
  const lines: string[] = [];
  for (const para of text.split("\n")) {
    if (!para) { lines.push(""); continue; }
    let cur = "";
    for (const word of para.split(/(?<=\s)/)) {
      if (visWidth(cur) + visWidth(word) > width && cur.trim()) { lines.push(cur.replace(/\s+$/, "")); cur = word.replace(/^\s+/, ""); }
      else cur += word;
      while (visWidth(cur) > width) { // hard-wrap long tokens (paths/code)
        let n = 0, i = 0;
        for (const ch of cur) { const cw = textWidth(ch); if (n + cw > width) break; n += cw; i += ch.length; }
        lines.push(cur.slice(0, i)); cur = cur.slice(i);
      }
    }
    lines.push(cur.replace(/\s+$/, ""));
  }
  return lines;
}
export function renderMarkdown(text: string, accent = ""): string {
  if (!colorEnabled(process.env, Boolean(process.stdout.isTTY))) return text;
  return text
    .replace(/```(\w*)\n([\s\S]*?)```/g, (_, _lang, code) => `\x1b[2m${code}\x1b[0m`)
    .replace(/^# (.*)$/gm, `${accent}\x1b[1m$1\x1b[0m`)
    .replace(/\*\*([^*]+)\*\*/g, "\x1b[1m$1\x1b[0m")
    .replace(/`([^`]+)`/g, "\x1b[1m$1\x1b[0m");
}
export function fuzzyFiles(files: string[], query: string): string[] {
  return files.filter((f) => fuzzyMatch(query, f)).slice(0, 10);
}
/** Colorize one diff/output line (+green / -red / @@ cyan). */
export function diffLine(line: string): string {
  if (/^\+(?!\+\+)/.test(line)) return GREEN + line + R;
  if (/^-(?!--)/.test(line)) return RED + line + R;
  if (line.startsWith("@@")) return CYAN + line + R;
  if (/^(diff |index |---|\+\+\+)/.test(line)) return DIM + line + R;
  return line;
}
const LOGO = [
  "███████╗ █████╗ ███████╗██╗   ██╗     ██████╗ ███████╗██╗   ██╗",
  "██╔════╝██╔══██╗██╔════╝╚██╗ ██╔╝     ██╔══██╗██╔════╝██║   ██║",
  "█████╗  ███████║███████╗ ╚████╔╝      ██║  ██║█████╗  ██║   ██║",
  "██╔══╝  ██╔══██║╚════██║  ╚██╔╝       ██║  ██║██╔══╝  ╚██╗ ██╔╝",
  "███████╗██║  ██║███████║   ██║        ██████╔╝███████╗ ╚████╔╝ ",
  "╚══════╝╚═╝  ╚═╝╚══════╝   ╚═╝        ╚═════╝ ╚══════╝  ╚═══╝  ",
];
const LOGO_SMALL = ["┌─ easy_dev ─────────────────────────────┐", "│  terminal AI coding agent              │", "└────────────────────────────────────────┘"];

interface Block { kind: "user" | "assistant" | "tool" | "system" | "error"; text: string; title?: string; output?: string; done?: boolean }
interface PickerItem { label: string; hint?: string; value: string }

export async function runTui(directory: string, opts: { sessionID?: string; model?: string; agent?: string } = {}): Promise<void> {
  const engine = new Engine(directory);
  await engine.init();
  let agentName = opts.agent ?? "build";
  let modelRef = opts.model;
  let themeName = engine.config.theme ?? "dark";
  let details = false, thinking = false; // tool output collapsed by default
  let session = opts.sessionID ? engine.store.getSession(opts.sessionID) : undefined;
  if (!session) session = engine.store.createSession(directory, agentName, opts.model);
  const theme = () => COLOR ? (THEMES[themeName] ?? THEMES.dark) : { accent: "", muted: "", bg: "" };
  const accent = () => theme().accent, muted = () => theme().muted;
  const primaries = engine.agents.filter((a) => a.mode !== "subagent").map((a) => a.name);
  const customCmds = () => loadCommands(directory, engine.config);
  const allSlash = () => [...SLASH_COMMANDS, ...customCmds().map((c) => "/" + c.name)];

  const blocks: Block[] = [];
  for (const m of engine.store.messages(session.id)) {
    if (m.role === "user") blocks.push({ kind: "user", text: m.content });
    else if (m.role === "assistant" && m.content) blocks.push({ kind: "assistant", text: m.content });
    else if (m.role === "tool") blocks.push({ kind: "tool", text: "", title: (m.toolCalls as { name?: string })?.name ?? "tool", output: m.content, done: true });
  }
  let todos: { content: string; status: string }[] = engine.store.getTodos(session.id) ?? [];
  let input = "", cursor = 0, busy = false, spinner = 0, scrollBack = 0;
  let menuIdx = 0, history: string[] = [], histIdx = -1;
  let picker: { title: string; items: PickerItem[]; query: string; idx: number; onPick: (v: string) => void } | null = null;
  let modal: { title: string; body: string; options: string[]; resolve: (v: string) => void } | null = null;
  let abort: AbortController | null = null;
  let quit = false, lastCtrlC = 0;
  const files = () => { try { return walk(directory); } catch { return []; } };

  const modelLabel = () => modelRef ?? engine.store.getSession(session!.id)?.model ?? engine.config.model ?? "easydev/easydev-free-code";
  const agentLabel = () => agentName.charAt(0).toUpperCase() + agentName.slice(1);

  // ---------- frame rendering ----------
  function mdLines(text: string, width: number): string[] {
    const out: string[] = [];
    let inCode = false;
    for (const raw of text.split("\n")) {
      if (raw.trim().startsWith("```")) { inCode = !inCode; out.push(muted() + "  " + raw.trim() + R); continue; }
      if (inCode) { for (const l of wrapText(raw, width - 2)) out.push(YEL + "  " + l + R); continue; }
      if (/^#{1,6} /.test(raw)) { out.push(accent() + B + displayLine(raw.replace(/^#+\s*/, "")) + R); continue; }
      if (/^\s*[-*] /.test(raw)) {
        const body = raw.replace(/^\s*[-*] /, "");
        wrapText(body, width - 4).forEach((l, i) => out.push((i === 0 ? accent() + "  • " + R : "    ") + inline(displayLine(l))));
        continue;
      }
      for (const l of wrapText(raw, width)) out.push(inline(displayLine(l)));
    }
    return out;
  }
  const inline = (s: string) => s
    .replace(/\*\*([^*]+)\*\*/g, B + WHITE + "$1" + R)
    .replace(/`([^`]+)`/g, YEL + "$1" + R);

  function blockLines(b: Block, width: number): string[] {
    if (b.kind === "user") {
      const inner = width - 4;
      const lines = wrapText(b.text, inner);
      return [muted() + "╭" + "─".repeat(width - 2) + "╮" + R,
        ...lines.map((l) => muted() + "│ " + R + WHITE + pad(displayLine(l), inner) + muted() + " │" + R),
        muted() + "╰" + "─".repeat(width - 2) + "╯" + R, ""];
    }
    if (b.kind === "tool") {
      if (!details) return [muted() + displayLine(trunc(collapsedToolLine(Boolean(b.done), b.title ?? "tool", b.text, b.output), width)) + R, ""];
      const head = `${b.done ? GREEN + "✓" : YEL + "◐"}${R} ${B}${b.title ?? "tool"}${R} ${muted()}${displayLine(trunc(b.text, width - 14))}${R}`;
      const lines = [head];
      if (details && b.output) {
        const outLines = b.output.split("\n").slice(0, 14);
        for (const l of outLines) for (const w of wrapText(l, width - 4)) lines.push(muted() + "│ " + R + diffLine(/^[+\-@]/.test(w) ? w : displayLine(w)));
        if (b.output.split("\n").length > 14) lines.push(muted() + `│ … ${b.output.split("\n").length - 14} more lines` + R);
      }
      lines.push("");
      return lines;
    }
    if (b.kind === "error") return [...wrapText(b.text, width - 2).map((l) => RED + "✗ " + displayLine(l) + R), ""];
    if (b.kind === "system") return [...wrapText(b.text, width - 2).map((l) => muted() + displayLine(l) + R), ""];
    return [...mdLines(b.text, width), ""];
  }

  function sidebarLines(h: number): string[] {
    const s = engine.store.getSession(session!.id)!;
    const lsp = engine.lsp.status().filter((l) => l.running).map((l) => l.name).join(", ") || "off";
    const lines: string[] = [
      B + WHITE + displayLine(trunc(s.title || "New session", 26)) + R, "",
      muted() + "Agent" + R, `  ${accent()}●${R} ${agentLabel()}`,
      muted() + "Model" + R, "  " + trunc(modelLabel(), 26),
      muted() + "Context" + R,
      `  ${(s.inputTokens + s.outputTokens).toLocaleString()} tok · $${s.cost.toFixed(4)}`,
      muted() + "LSP" + R, "  " + trunc(lsp, 26), "",
      B + "Sessions" + R,
    ];
    for (const x of engine.store.listSessions(directory).slice(0, 8))
      lines.push((x.id === session!.id ? accent() + "▸ " : muted() + "  ") + displayLine(trunc(x.title || x.id, 24)) + R);
    if (todos.length) {
      lines.push("", B + "Todos" + R);
      for (const t of todos.slice(0, 8))
        lines.push(`  ${t.status === "completed" ? GREEN + "✓" : t.status === "in_progress" ? YEL + "◐" : muted() + "○"}${R} ${displayLine(trunc(t.content, 22))}`);
    }
    lines.push("", muted() + trunc(directory, 26) + R);
    return lines.slice(0, h);
  }

  function menuItems(): { items: PickerItem[]; kind: "slash" | "file" } | null {
    if (input.startsWith("/") && !input.includes(" ") && !input.includes("\n")) {
      const q = input.toLowerCase();
      const items = allSlash().filter((c) => c.startsWith(q))
        .map((c) => ({ label: c, hint: SLASH_DESC[c] ?? customCmds().find((x) => "/" + x.name === c)?.description ?? "", value: c }));
      return items.length ? { items, kind: "slash" } : null;
    }
    const m = input.slice(0, cursor).match(/@([\w./-]*)$/);
    if (m) {
      const agents = engine.agents.filter((a) => fuzzyMatch(m[1], a.name))
        .map((a) => ({ label: "@" + a.name, hint: `agent — ${a.description}`, value: a.name }));
      const items = [...agents, ...fuzzyFiles(files(), m[1]).map((f) => ({ label: "@" + f, hint: "file", value: f }))].slice(0, 10);
      return items.length ? { items, kind: "file" } : null;
    }
    return null;
  }

  function frame(): string {
    const W = frameWidth(process.stdout.columns);
    const H = Math.max(12, process.stdout.rows || 24);
    const sideW = W >= 104 ? 30 : 0;
    const mainW = W - sideW - (sideW ? 3 : 2);
    const inputLines = wrapText(input || "", mainW - 4);
    const boxH = Math.min(6, Math.max(3, inputLines.length + 2));
    const menu = picker ? null : menuItems();
    const menuH = menu ? Math.min(8, menu.items.length) + 2 : 0;
    const bodyH = H - boxH - menuH - 2; // status line + gap
    const lines: string[] = [];

    // ---- body: logo home or messages ----
    let body: string[] = [];
    if (!blocks.length && !busy) {
      const logo = mainW >= 68 ? LOGO : LOGO_SMALL;
      const top = Math.max(0, Math.floor((bodyH - logo.length - 6) / 2));
      body = Array(top).fill("");
      for (const l of logo) body.push(accent() + B + " ".repeat(Math.max(0, Math.floor((mainW - visWidth(l)) / 2))) + l + R);
      body.push("", muted() + " ".repeat(Math.max(0, Math.floor((mainW - 44) / 2))) + "Ask anything…  / commands · @ files · ! shell" + R);
      body.push(muted() + " ".repeat(Math.max(0, Math.floor((mainW - 38) / 2))) + "tab agent · ctrl+p palette · ctrl+n new" + R);
    } else {
      for (const b of blocks) body.push(...blockLines(b, mainW));
      if (busy) body.push(`${accent()}${"⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"[spinner % 10]}${R} ${muted()}${agentLabel()} is working… esc to interrupt${R}`);
    }
    const maxScroll = Math.max(0, body.length - bodyH);
    scrollBack = Math.min(scrollBack, maxScroll);
    const view = body.slice(body.length - bodyH - scrollBack, body.length - scrollBack || undefined);
    while (view.length < bodyH) { if (!blocks.length && !busy) view.push(""); else view.unshift(""); }
    const side = sideW ? sidebarLines(bodyH) : [];
    for (let i = 0; i < bodyH; i++) {
      let line = " " + pad(view[i] ?? "", mainW);
      if (sideW) line += muted() + " │ " + R + pad(side[i] ?? "", sideW - 2);
      lines.push(pad(line, W));
    }

    // ---- slash / file menu ----
    if (menu) {
      const shown = menu.items.slice(0, 8);
      menuIdx = Math.min(menuIdx, shown.length - 1);
      lines.push(" " + muted() + "╭" + "─".repeat(mainW - 2) + "╮" + R);
      shown.forEach((it, i) => {
        const sel = i === menuIdx;
        lines.push(" " + muted() + "│" + R + (sel ? accent() + B + " ▸ " : "   ") +
          pad(displayLine(trunc(it.label, 22)), 22) + muted() + displayLine(trunc(it.hint ?? "", mainW - 30)) + R +
          " ".repeat(Math.max(0, mainW - 2 - 3 - 22 - visWidth(trunc(it.hint ?? "", mainW - 30)))) + muted() + "│" + R);
      });
      for (let i = shown.length; i < Math.min(8, menu.items.length); i++) lines.push("");
      lines.push(" " + muted() + "╰" + "─".repeat(mainW - 2) + "╯" + R);
    }

    // ---- input box ----
    const border = busy ? muted() : accent();
    lines.push(" " + border + "╭" + "─".repeat(mainW - 2) + "╮" + R);
    const shownInput = inputLines.slice(-(boxH - 2));
    for (let i = 0; i < boxH - 2; i++) {
      let content: string;
      if (!input && i === 0) content = muted() + `Ask ${agentLabel()}…  ( / commands · @ files )` + R;
      else content = WHITE + displayLine(shownInput[i] ?? "") + R;
      lines.push(" " + border + "│ " + R + pad(content, mainW - 4) + border + " │" + R);
    }
    lines.push(" " + border + "╰─ " + R + `${accent()}${B}${agentLabel()}${R} ${muted()}·${R} ${trunc(modelLabel(), mainW - 24)} ` +
      border + "─".repeat(Math.max(0, mainW - 8 - visWidth(agentLabel()) - visWidth(trunc(modelLabel(), mainW - 24)))) + "╯" + R);

    // ---- status + footer ----
    const s = engine.store.getSession(session!.id)!;
    const branch = (() => { try { return readFileSync(join(directory, ".git/HEAD"), "utf8").trim().replace("ref: refs/heads/", ""); } catch { return ""; } })();
    lines.push(pad(" " + muted() + statusLine({ dir: basename(directory), branch, agent: agentLabel(),
      model: modelLabel(), tokens: s.inputTokens + s.outputTokens, cost: s.cost }, W - 1) + R, W));

    // ---- picker / modal overlay (drawn over body area) ----
    if (picker || modal) {
      const items = picker ? picker.items.filter((i) => i.label.toLowerCase().includes(picker!.query.toLowerCase())) : [];
      const rows = modal ? modal.options.map((o, i) => `${i + 1}. ${o}`) : items.slice(0, 10).map((i) => i.label + (i.hint ? "  " + i.hint : ""));
      const title = modal ? modal.title : picker!.title + (picker!.query ? `  /${picker!.query}` : "");
      const bodyLines = modal ? modal.body.split("\n").slice(0, Math.max(1, H - rows.length - 6)) : [];
      const ow = Math.min(W - 4, Math.max(44, ...rows.map((r) => visWidth(r) + 6), visWidth(title) + 6,
        ...bodyLines.map((r) => Math.min(visWidth(r), W - 10) + 4)));
      const oh = rows.length + bodyLines.length + (modal ? 3 : 3);
      const x = Math.floor((W - ow) / 2), y = Math.max(1, Math.floor((H - oh) / 2));
      const overlay: string[] = [accent() + "╭" + "─".repeat(ow - 2) + "╮" + R,
        accent() + "│ " + R + B + pad(displayLine(trunc(title, ow - 4)), ow - 4) + accent() + " │" + R];
      for (const bl of bodyLines)
        overlay.push(accent() + "│ " + R + pad(diffLine(trunc(bl, ow - 4)), ow - 4) + accent() + " │" + R);
      rows.forEach((r, i) => {
        const sel = picker ? i === picker.idx : false;
        overlay.push(accent() + "│" + R + (sel ? accent() + B + " ▸ " : "   ") + pad(displayLine(trunc(r, ow - 6)), ow - 6) + accent() + "│" + R);
      });
      overlay.push(accent() + "╰" + "─".repeat(ow - 2) + "╯" + R);
      overlay.forEach((l, i) => { if (lines[y + i] !== undefined) lines[y + i] = " ".repeat(x) + l; });
    }
    return lines.slice(0, H).join("\r\n");
  }

  let renderQueued = false;
  function render() {
    if (!process.stdout.isTTY) return; // line mode: no frame painting
    if (renderQueued) return;
    renderQueued = true;
    setTimeout(() => {
      renderQueued = false;
      process.stdout.write("\x1b[H" + frame() + "\x1b[J");
      // place cursor in input box
      const H = Math.max(12, process.stdout.rows || 24);
      const W = frameWidth(process.stdout.columns);
      const sideW = W >= 104 ? 30 : 0, mainW = W - sideW - (sideW ? 3 : 2);
      const before = input.slice(0, cursor);
      const bl = wrapText(before, mainW - 4);
      const row = H - 1 - Math.min(6, Math.max(3, wrapText(input, mainW - 4).length + 2)) + 1 + Math.min(bl.length - 1, 3);
      const curLine = wrapText(input, mainW - 4)[Math.min(bl.length - 1, 3)] ?? "";
      const beforeW = visWidth(bl[bl.length - 1] ?? "");
      const col = hasRTL(curLine)
        ? 3 + Math.max(0, visWidth(curLine) - beforeW)
        : 3 + beforeW;
      process.stdout.write(`\x1b[${Math.max(1, row)};${col}H`);
    }, 16);
  }

  // ---------- actions ----------
  function sys(text: string) { blocks.push({ kind: "system", text }); scrollBack = 0; render(); }
  function openPicker(title: string, items: PickerItem[], onPick: (v: string) => void) {
    picker = { title, items, query: "", idx: 0, onPick }; render();
  }
  function pickModel() {
    const items = loadProviders().flatMap((p) => p.models.map((m) => ({
      label: `${p.id}/${m.id}`, hint: p.name, value: `${p.id}/${m.id}`,
    })));
    openPicker("Select model", items, (v) => { modelRef = v; engine.store.updateSession(session!.id, { model: v }); sys(`model → ${v}`); });
  }
  function pickAgent() {
    openPicker("Select agent", engine.agents.map((a) => ({ label: a.name, hint: a.description, value: a.name })),
      (v) => { agentName = v; sys(`agent → ${v}`); });
  }
  function pickSession() {
    openPicker("Resume session", engine.store.listSessions(directory).map((s) => ({
        label: s.title || s.id, hint: `${s.model ?? "easydev/easydev-free-code"} · ${s.inputTokens + s.outputTokens} tok`, value: s.id })),
      (v) => {
        const s = engine.store.getSession(v); if (!s) return;
        session = s; agentName = s.agent; modelRef = s.model; blocks.length = 0;
        for (const m of engine.store.messages(s.id)) {
          if (m.role === "user") blocks.push({ kind: "user", text: m.content });
          else if (m.role === "assistant" && m.content) blocks.push({ kind: "assistant", text: m.content });
          else if (m.role === "tool") blocks.push({ kind: "tool", text: "", title: (m.toolCalls as { name?: string })?.name ?? "tool", output: m.content, done: true });
        }
        todos = engine.store.getTodos(s.id) ?? []; sys(`resumed ${s.title || s.id}`); render();
      });
  }
  function palette() {
    openPicker("Commands", allSlash().map((c) => ({ label: c, hint: SLASH_DESC[c] ?? "", value: c })),
      (v) => { void handleLine(v); });
  }

  async function send(text: string, agent?: string, model?: string): Promise<void> {
    // @agent mention routes this prompt to that agent (mention stripped);
    // @path still attaches the file below.
    if (!agent) {
      const mention = text.match(/(?:^|\s)@([\w-]+)/);
      const target = mention && engine.agents.find((a) => a.name === mention[1]);
      if (target) { agent = target.name; text = text.replace(`@${target.name}`, "").trim() || text; }
    }
    let prompt = text;
    for (const match of text.matchAll(/@([\w./-]+)/g)) {
      const path = join(directory, match[1]);
      if (existsSync(path)) prompt += `\n<file path="${match[1]}">\n${readFileSync(path, "utf8").slice(0, 20000)}\n</file>`;
    }
    blocks.push({ kind: "user", text });
    const reply: Block = { kind: "assistant", text: "" };
    blocks.push(reply);
    busy = true; scrollBack = 0; abort = new AbortController(); render();
    const spin = setInterval(() => { spinner++; render(); }, 90);
    try {
      const result = await engine.prompt(session!.id, prompt, {
        agent: agent ?? agentName, model: model ?? modelRef, signal: abort.signal,
        ask: (tool, target, detail) => new Promise((resolve) =>
          modal = { title: `Allow ${tool}?`, body: detail ?? `${tool}  ${target}`, options: ["Allow once (y)", "Always allow (a)", "Reject (n)"],
            resolve: (v) => resolve(v.startsWith("Always") ? "always" : v.startsWith("Allow") ? "once" : "reject") }),
        askQuestion: (q, options) => new Promise((resolve) =>
          modal = { title: "Question", body: q, options, resolve }),
        onEvent: (e) => {
          if (e.type === "message.token") { reply.text += String((e.data as { token: string }).token); render(); }
          if (e.type === "tool.called") {
            const c = e.data as { name: string; args: Record<string, unknown> };
            const arg = String(c.args.filePath ?? c.args.command ?? c.args.pattern ?? c.args.path ?? JSON.stringify(c.args).slice(0, 80));
            blocks.splice(blocks.indexOf(reply), 0, { kind: "tool", text: arg, title: c.name, done: false });
            render();
          }
          if (e.type === "tool.result") {
            const d = e.data as { name: string; output: string };
            const t = [...blocks].reverse().find((b) => b.kind === "tool" && !b.done && b.title === d.name);
            if (t) { t.output = d.output; t.done = true; }
            render();
          }
          if (e.type === "todo.updated") { todos = e.data as typeof todos; render(); }
        },
      });
      if (!reply.text) reply.text = result.content || "(no text reply)";
    } catch (e) {
      if (!reply.text) blocks.splice(blocks.indexOf(reply), 1);
      blocks.push({ kind: "error", text: abort?.signal.aborted ? "Interrupted" : (e as Error).message });
    } finally {
      clearInterval(spin); busy = false; abort = null; modal = null; render();
    }
  }

  async function handleLine(raw: string): Promise<void> {
    const line = raw.trim();
    if (!line) return;
    history.unshift(line); histIdx = -1;
    try {
      if (line === "/exit" || line === "/quit") { quit = true; return; }
      if (line === "/help") sys(allSlash().map((c) => `${c} — ${SLASH_DESC[c] ?? ""}`).join("\n") +
        "\ntab switch agent · ctrl+p palette · ctrl+n new · ctrl+o tool details · @file/@agent · !shell · alt+enter newline · pgup/pgdn scroll · esc interrupt");
      else if (line === "/models") pickModel();
      else if (line === "/agents") pickAgent();
      else if (line === "/sessions" || line === "/resume") pickSession();
      else if (line === "/clear") { session = engine.store.createSession(directory, agentName, modelRef); blocks.length = 0; todos = []; render(); }
      else if (line === "/status") { const s = engine.store.getSession(session!.id)!;
        sys(`model ${modelLabel()} · agent ${agentLabel()} · ${s.inputTokens + s.outputTokens} tok · $${s.cost.toFixed(4)}\nsession ${s.id} — ${s.title}\ndirectory ${directory}`); }
      else if (line === "/cost") { const st = engine.store.stats();
        sys(`${st.sessions} sessions · ${st.messages} messages · ${st.inputTokens + st.outputTokens} tokens (${st.inputTokens} in / ${st.outputTokens} out) · $${st.cost.toFixed(4)}`); }
      else if (line === "/diff") sys((await engine.snapshots.diff()) || "(no changes)");
      else if (line === "/doctor") { const { collectDoctorReport, formatDoctorReport } = await import("../../core/src/doctor.ts");
        sys(formatDoctorReport(await collectDoctorReport(directory))); }
      else if (line === "/tools") { const { builtinTools } = await import("../../core/src/tools.ts");
        sys(builtinTools().map((t) => `${t.name} — ${t.description}`).join("\n")); }
      else if (line === "/skills") { const { discoverSkills } = await import("../../core/src/extensions.ts");
        const sk = discoverSkills(directory);
        sys(sk.length ? sk.map((s) => `${s.name} — ${s.description}`).join("\n") : "No skills discovered (.easydev/skill, .claude/skills, .agents/skills)."); }
      else if (line === "/mcp") { const mcp = Object.entries(engine.config.mcp ?? {});
        sys(mcp.length ? mcp.map(([n, c]) => `${n} ${c.type} ${c.enabled === false ? "disabled" : "enabled"}`).join("\n")
          : "No MCP servers configured. Add with `easydev mcp add <name> <command...>`"); }
      else if (line === "/permissions") { const { effectivePermissions } = await import("../../core/src/doctor.ts");
        const { agent, rules } = effectivePermissions(directory, agentName, engine.config);
        sys(`permissions for ${agent}:\n` + Object.entries(rules).map(([t, r]) => `${t} ${typeof r === "string" ? r : JSON.stringify(r)}`).join("\n")); }
      else if (line === "/config") { const { redactConfig } = await import("../../core/src/doctor.ts");
        sys(JSON.stringify(redactConfig(engine.config), null, 2)); }
      else if (line === "/commands") sys(allSlash().map((c) => `${c} — ${SLASH_DESC[c] ?? ""}`).join("\n"));
      else if (line === "/themes") { const n = Object.keys(THEMES); themeName = n[(n.indexOf(themeName) + 1) % n.length]; sys(`theme → ${themeName}`); }
      else if (line === "/details") { details = !details; sys(`tool details ${details ? "on" : "off"}`); }
      else if (line === "/thinking") { thinking = !thinking; sys(`thinking ${thinking ? "on" : "off"}`); }
      else if (line === "/new") { session = engine.store.createSession(directory, agentName, modelRef); blocks.length = 0; todos = []; render(); }
      else if (line === "/undo") sys((await engine.snapshots.undo()) ? "undone" : "nothing to undo");
      else if (line === "/redo") sys((await engine.snapshots.redo()) ? "redone" : "nothing to redo");
      else if (line === "/compact") sys(`compacted → ${await engine.compact(session!.id, modelRef)}`);
      else if (line === "/share") sys(`share link: /share/${engine.store.share(session!.id)}`);
      else if (line === "/unshare") { engine.store.unshare(session!.id); sys("unshared"); }
      else if (line === "/export") sys(engine.store.exportSession(session!.id, "markdown"));
      else if (line === "/init") { const { initAgentsFile } = await import("../../core/src/snapshot.ts"); sys(await initAgentsFile(directory)); }
      else if (line === "/connect") sys("Free models: `easydev auth login easydev` with a personal edz_ key from the website settings. Other providers: `easydev auth login <provider>` or set its API key env var.");
      else if (line === "/editor") {
        const tmp = join(directory, ".easydev-prompt.txt");
        await new Promise<void>((res) => {
          cleanup();
          const p = spawn(process.env.EDITOR ?? "vi", [tmp], { stdio: "inherit" });
          p.on("exit", () => { setup(); res(); });
        });
        const text = existsSync(tmp) ? readFileSync(tmp, "utf8").trim() : "";
        if (text) await send(text);
      }
      else if (line.startsWith("!")) {
        blocks.push({ kind: "user", text: line });
        const out = await new Promise<string>((res) => {
          const p = process.platform === "win32" ? spawn("cmd", ["/c", line.slice(1)], { cwd: directory }) : spawn("bash", ["-lc", line.slice(1)], { cwd: directory });
          let buf = ""; p.stdout.on("data", (d) => buf += d); p.stderr.on("data", (d) => buf += d);
          p.on("close", () => res(buf)); p.on("error", (e) => res(String(e)));
        });
        blocks.push({ kind: "tool", text: line.slice(1), title: "bash", output: out.slice(0, 4000), done: true });
        render();
      }
      else if (line.startsWith("/")) {
        const [name, ...rest] = line.slice(1).split(/\s+/);
        const cmd = customCmds().find((c) => c.name === name);
        if (cmd) await send(await expandCommand(cmd, rest.join(" "), directory), cmd.agent, cmd.model);
        else sys(`Unknown command /${name}. Try /help`);
      }
      else await send(line);
    } catch (e) { blocks.push({ kind: "error", text: (e as Error).message }); render(); }
  }

  // ---------- terminal setup / input ----------
  const stdin = process.stdin, stdout = process.stdout;
  const useMouse = mouseEnabled(process.env, stdout.columns || 80);
  function setup() {
    stdout.write("\x1b[?1049h" + (useMouse ? "\x1b[?1000h\x1b[?1006h" : "\x1b[?1000l\x1b[?1006l") + "\x1b[2J");
    if (stdin.isTTY) stdin.setRawMode(true);
    stdin.resume(); render();
  }
  function cleanup() {
    stdout.write("\x1b[?1000l\x1b[?1006l\x1b[?1049l");
    if (stdin.isTTY) stdin.setRawMode(false);
  }

  if (!stdin.isTTY || !stdout.isTTY) {
    // Non-TTY fallback (pipes/tests): logo + line mode.
    stdout.write(LOGO.join("\n") + `\n  easy_dev · ${agentLabel()} · ${modelLabel()}\n`);
    let buf = "";
    for await (const chunk of stdin) {
      buf += chunk.toString();
      let i: number;
      while ((i = buf.indexOf("\n")) >= 0) {
        const line = buf.slice(0, i); buf = buf.slice(i + 1);
        if (line.trim()) await handleLine(line);
        if (quit) break;
      }
      if (quit) break;
    }
    for (const b of blocks) if (b.kind === "assistant" || b.kind === "system") stdout.write(b.text + "\n");
    engine.close();
    return;
  }

  setup();
  stdout.on("resize", render);
  await new Promise<void>((done) => {
    const finish = () => { cleanup(); engine.close(); done(); };
    const tokenizer = new InputTokenizer({ mouseWheel: useMouse });
    let escTimer: ReturnType<typeof setTimeout> | null = null;
    stdin.on("data", (data: Buffer) => {
      // Robust tokenize: mouse/focus/unknown escapes are dropped entirely,
      // split sequences are buffered, bracketed paste is unwrapped.
      const tokens = tokenizer.push(data.toString("utf8"));
      for (const tok of tokens) { if (quit) break; onKey(tok); }
      if (escTimer) clearTimeout(escTimer);
      escTimer = setTimeout(() => { for (const tok of tokenizer.flush()) onKey(tok); }, 40);
    });
    function onKey(s: string) {
      // mouse wheel
      const mouse = s.match(/^\x1b\[<(64|65);\d+;\d+M$/);
      if (mouse) { scrollBack = Math.max(0, scrollBack + (mouse[1] === "64" ? 3 : -3)); render(); return; }
      if (/^\x1b\[</.test(s) || /^\x1b\[[IO]$/.test(s)) return; // mouse/focus never reaches input
      if (modal) {
        const k = s.toLowerCase();
        const idx = k === "y" ? 0 : k === "a" ? 1 : k === "n" || s === "\x1b" ? modal.options.length - 1
          : /^[1-9]$/.test(k) ? Number(k) - 1 : -1;
        if (idx >= 0 && modal.options[idx]) { const m = modal; modal = null; if (s === "\x1b") abort?.abort(); m.resolve(m.options[idx]); render(); }
        return;
      }
      if (picker) {
        const items = picker.items.filter((i) => i.label.toLowerCase().includes(picker!.query.toLowerCase()));
        if (s === "\x1b" || s === "\x03") { picker = null; }
        else if (s === "\x1b[A") picker.idx = Math.max(0, picker.idx - 1);
        else if (s === "\x1b[B") picker.idx = Math.min(items.length - 1, picker.idx + 1);
        else if (s === "\r" || s === "\n") { const p = picker; picker = null; if (items[p.idx]) p.onPick(items[p.idx].value); }
        else if (s === "\x7f") { picker.query = picker.query.slice(0, -1); picker.idx = 0; }
        else if (/^[\x20-\x7e]$/.test(s)) { picker.query += s; picker.idx = 0; }
        render(); return;
      }
      const menu = menuItems();
      switch (s) {
        case "\x03": // ctrl+c
          if (busy) { abort?.abort(); }
          else if (Date.now() - lastCtrlC < 1500 || !input) { quit = true; finish(); return; }
          else { input = ""; cursor = 0; lastCtrlC = Date.now(); }
          break;
        case "\x04": quit = true; finish(); return; // ctrl+d
        case "\x1b": if (busy) abort?.abort(); else { input = ""; cursor = 0; } break;
        case "\t": {
          if (menu) {
            const it = menu.items[menuIdx];
            if (menu.kind === "slash") { input = it.value + " "; cursor = input.length; }
            else { input = input.slice(0, cursor).replace(/@[\w./-]*$/, "@" + it.value + " ") + input.slice(cursor); cursor = input.length; }
            menuIdx = 0;
          } else {
            agentName = primaries[(primaries.indexOf(agentName) + 1) % primaries.length];
          }
          break;
        }
        case "\x10": palette(); break; // ctrl+p
        case "\x0f": details = !details; break; // ctrl+o expand/collapse tool output
        case "\x0e": void handleLine("/new"); break; // ctrl+n
        case "\x0c": scrollBack = 0; break; // ctrl+l
        case "\x01": cursor = 0; break;
        case "\x05": cursor = input.length; break;
        case "\x15": input = input.slice(cursor); cursor = 0; break; // ctrl+u
        case "\x0b": input = input.slice(0, cursor); break; // ctrl+k
        case "\x17": { const b = input.slice(0, cursor).replace(/\S+\s*$/, ""); input = b + input.slice(cursor); cursor = b.length; break; }
        case "\x1b[A":
          if (menu) menuIdx = Math.max(0, menuIdx - 1);
          else if (history.length) { histIdx = Math.min(history.length - 1, histIdx + 1); input = history[histIdx]; cursor = input.length; }
          break;
        case "\x1b[B":
          if (menu) menuIdx = Math.min(menu.items.length - 1, menuIdx + 1);
          else if (histIdx > 0) { histIdx--; input = history[histIdx]; cursor = input.length; }
          else { histIdx = -1; input = ""; cursor = 0; }
          break;
        case "\x1b[C": cursor = Math.min(input.length, cursor + 1); break;
        case "\x1b[D": cursor = Math.max(0, cursor - 1); break;
        case "\x1b[H": case "\x1b[1~": cursor = 0; break;
        case "\x1b[F": case "\x1b[4~": cursor = input.length; break;
        case "\x1b[5~": scrollBack += 10; break;
        case "\x1b[6~": scrollBack = Math.max(0, scrollBack - 10); break;
        case "\x1b[3~": input = input.slice(0, cursor) + input.slice(cursor + 1); break;
        case "\x7f": case "\b":
          if (cursor > 0) { input = input.slice(0, cursor - 1) + input.slice(cursor); cursor--; menuIdx = 0; }
          break;
        case "\r": case "\n": {
          if (menu && menu.kind === "slash" && input.trim() === menu.items[menuIdx]?.value.replace(/ $/, "") && !SLASH_COMMANDS.includes(input.trim())) {
            input = menu.items[menuIdx].value + " "; cursor = input.length; break;
          }
          if (busy) break;
          const line = input; input = ""; cursor = 0; menuIdx = 0;
          void handleLine(line).then(() => { if (quit) finish(); else render(); });
          break;
        }
        case "\x1b\r": case "\x0a": // alt+enter / ctrl+j newline
          input = input.slice(0, cursor) + "\n" + input.slice(cursor); cursor++; break;
        default: {
          const text = s.replace(/\x1b\[[<>=?0-9;]*[@-~]/g, "").replace(/\x1b[\s\S]?/g, "")
            .replace(/[\x00-\x08\x0b-\x1f\x7f]/g, "");
          if (text) { input = input.slice(0, cursor) + text + input.slice(cursor); cursor += text.length; menuIdx = 0; }
        }
      }
      render();
    }
  });
}
export { walk };
