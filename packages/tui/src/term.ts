// Terminal text helpers: Persian/Arabic shaping + bidi visual ordering for
// terminals without bidi support (Termux), and a robust input tokenizer that
// strips mouse/focus/unknown escape sequences so taps never leak garbage
// into the prompt. Display-only: logical text (input, sessions) is untouched.

// ---------- width ----------
export function charWidth(ch: string): number {
  const cp = ch.codePointAt(0)!;
  if (cp === 0) return 0;
  if (cp < 32 || (cp >= 0x7f && cp < 0xa0)) return 0;
  if (cp >= 0x300 && cp <= 0x36f) return 0; // combining marks
  if (cp >= 0x610 && cp <= 0x61a) return 0;
  if (cp >= 0x64b && cp <= 0x65f) return 0; // Arabic vowel marks
  if (cp === 0x670 || cp === 0x200c || cp === 0x200d || cp === 0xfeff) return 0;
  // Wide: CJK, fullwidth, emoji planes. Arabic/Hebrew/presentation forms = 1.
  if ((cp >= 0x1100 && cp <= 0x115f) || (cp >= 0x2e80 && cp <= 0xa4cf) ||
      (cp >= 0xac00 && cp <= 0xd7a3) || (cp >= 0xf900 && cp <= 0xfaff) ||
      (cp >= 0xfe30 && cp <= 0xfe6f) || (cp >= 0xff00 && cp <= 0xff60) ||
      (cp >= 0x1f300 && cp <= 0x1faff) || (cp >= 0x20000 && cp <= 0x3fffd)) return 2;
  return 1;
}
export const textWidth = (s: string) => [...s].reduce((n, ch) => n + charWidth(ch), 0);

// ---------- Arabic/Persian shaping ----------
type Form = [string, string, string?, string?]; // isolated, final, initial, medial
const FORMS: Record<string, Form> = {
  "ء": ["\ufe80", "\ufe80"],
  "آ": ["\ufe81", "\ufe82"], "أ": ["\ufe83", "\ufe84"], "ؤ": ["\ufe85", "\ufe86"],
  "إ": ["\ufe87", "\ufe88"], "ئ": ["\ufe89", "\ufe8a", "\ufe8b", "\ufe8c"],
  "ا": ["\ufe8d", "\ufe8e"], "ب": ["\ufe8f", "\ufe90", "\ufe91", "\ufe92"],
  "ة": ["\ufe93", "\ufe94"], "ت": ["\ufe95", "\ufe96", "\ufe97", "\ufe98"],
  "ث": ["\ufe99", "\ufe9a", "\ufe9b", "\ufe9c"], "ج": ["\ufe9d", "\ufe9e", "\ufe9f", "\ufea0"],
  "ح": ["\ufea1", "\ufea2", "\ufea3", "\ufea4"], "خ": ["\ufea5", "\ufea6", "\ufea7", "\ufea8"],
  "د": ["\ufea9", "\ufeaa"], "ذ": ["\ufeab", "\ufeac"], "ر": ["\ufead", "\ufeae"],
  "ز": ["\ufeaf", "\ufeb0"], "س": ["\ufeb1", "\ufeb2", "\ufeb3", "\ufeb4"],
  "ش": ["\ufeb5", "\ufeb6", "\ufeb7", "\ufeb8"], "ص": ["\ufeb9", "\ufeba", "\ufebb", "\ufebc"],
  "ض": ["\ufebd", "\ufebe", "\ufebf", "\ufec0"], "ط": ["\ufec1", "\ufec2", "\ufec3", "\ufec4"],
  "ظ": ["\ufec5", "\ufec6", "\ufec7", "\ufec8"], "ع": ["\ufec9", "\ufeca", "\ufecb", "\ufecc"],
  "غ": ["\ufecd", "\ufece", "\ufecf", "\ufed0"], "ف": ["\ufed1", "\ufed2", "\ufed3", "\ufed4"],
  "ق": ["\ufed5", "\ufed6", "\ufed7", "\ufed8"], "ك": ["\ufed9", "\ufeda", "\ufedb", "\ufedc"],
  "ل": ["\ufedd", "\ufede", "\ufedf", "\ufee0"], "م": ["\ufee1", "\ufee2", "\ufee3", "\ufee4"],
  "ن": ["\ufee5", "\ufee6", "\ufee7", "\ufee8"], "ه": ["\ufee9", "\ufeea", "\ufeeb", "\ufeec"],
  "و": ["\ufeed", "\ufeee"], "ى": ["\ufeef", "\ufef0"], "ي": ["\ufef1", "\ufef2", "\ufef3", "\ufef4"],
  // Persian / Urdu letters
  "پ": ["\ufb56", "\ufb57", "\ufb58", "\ufb59"], "چ": ["\ufb7a", "\ufb7b", "\ufb7c", "\ufb7d"],
  "ژ": ["\ufb8a", "\ufb8b"], "ک": ["\ufb8e", "\ufb8f", "\ufb90", "\ufb91"],
  "گ": ["\ufb92", "\ufb93", "\ufb94", "\ufb95"], "ی": ["\ufbfc", "\ufbfd", "\ufbfe", "\ufbff"],
  "ے": ["\ufbae", "\ufbaf"], "ھ": ["\ufbaa", "\ufbab", "\ufbac", "\ufbad"],
  "ٹ": ["\ufb66", "\ufb67", "\ufb68", "\ufb69"], "ڈ": ["\ufb88", "\ufb89"],
  "ڑ": ["\ufb8c", "\ufb8d"], "ں": ["\ufb9e", "\ufb9f"],
};
const RIGHT_JOINING = new Set([..."اآأإدذرزژوؤةىےڈڑ"]); // join to previous only
const NON_JOINING = new Set([..."ء"]);
const LAM_ALEF: Record<string, [string, string]> = {
  "آ": ["\ufef5", "\ufef6"], "أ": ["\ufef7", "\ufef8"],
  "إ": ["\ufef9", "\ufefa"], "ا": ["\ufefb", "\ufefc"],
};
const isMark = (ch: string) => {
  const cp = ch.codePointAt(0)!;
  return (cp >= 0x64b && cp <= 0x65f) || cp === 0x670 || (cp >= 0x610 && cp <= 0x61a);
};
const joinsForward = (ch: string) => !!FORMS[ch] && !RIGHT_JOINING.has(ch) && !NON_JOINING.has(ch);
const joinsBackward = (ch: string) => !!FORMS[ch] && !NON_JOINING.has(ch);

/** Shape Arabic/Persian letters into presentation forms (logical order kept). */
export function shapeArabic(text: string): string {
  const chars = [...text];
  let out = "";
  for (let i = 0; i < chars.length; i++) {
    const ch = chars[i];
    if (ch === "\u200c") continue; // ZWNJ: breaks joining, invisible
    if (!FORMS[ch]) { out += ch; continue; }
    // lam-alef ligature
    if (ch === "ل") {
      let j = i + 1;
      while (j < chars.length && isMark(chars[j])) j++;
      const lig = j < chars.length ? LAM_ALEF[chars[j]] : undefined;
      if (lig) {
        let p = i - 1;
        while (p >= 0 && isMark(chars[p])) p--;
        const prevJoins = p >= 0 && (joinsForward(chars[p]) || chars[p] === "\u200d");
        out += prevJoins ? lig[1] : lig[0];
        out += chars.slice(i + 1, j).join("");
        i = j;
        continue;
      }
    }
    let p = i - 1;
    while (p >= 0 && isMark(chars[p])) p--;
    let n = i + 1;
    while (n < chars.length && isMark(chars[n])) n++;
    const prevJoins = p >= 0 && (joinsForward(chars[p]) || chars[p] === "\u200d") && joinsBackward(ch);
    const nextJoins = n < chars.length && joinsForward(ch) && (joinsBackward(chars[n]) || chars[n] === "\u200d");
    const f = FORMS[ch];
    out += prevJoins && nextJoins ? (f[3] ?? f[1]) : prevJoins ? f[1] : nextJoins ? (f[2] ?? f[0]) : f[0];
  }
  return out.replace(/\u200d/g, "");
}

// ---------- bidi visual ordering ----------
const isRTLChar = (ch: string) => {
  const cp = ch.codePointAt(0)!;
  return (cp >= 0x590 && cp <= 0x5ff) || (cp >= 0x600 && cp <= 0x6ff) ||
    (cp >= 0x750 && cp <= 0x77f) || (cp >= 0x8a0 && cp <= 0x8ff) ||
    (cp >= 0xfb1d && cp <= 0xfdff) || (cp >= 0xfe70 && cp <= 0xfeff);
};
export const hasRTL = (s: string) => [...s].some(isRTLChar);
type Dir = "R" | "L" | "N";
const charDir = (ch: string): Dir => {
  if (isRTLChar(ch)) return "R";
  if (/[A-Za-z\u00c0-\u024f]/.test(ch)) return "L";
  if (/[0-9]/.test(ch)) return "L"; // numbers render LTR
  return "N";
};

/**
 * Convert one logical-order line to visual order for terminals with no bidi
 * support. Pure-LTR lines pass through unchanged. Embedded LTR runs (paths,
 * English, numbers) keep their internal order.
 */
export function displayLine(line: string): string {
  if (!hasRTL(line)) return line;
  const shaped = shapeArabic(line);
  const chars = [...shaped];
  const para: Dir = (() => {
    for (const ch of chars) { const d = charDir(ch); if (d !== "N") return d; }
    return "L";
  })();
  // runs of R / L / N
  const runs: { dir: Dir; text: string }[] = [];
  for (const ch of chars) {
    const d = charDir(ch);
    if (runs.length && runs[runs.length - 1].dir === d) runs[runs.length - 1].text += ch;
    else runs.push({ dir: d, text: ch });
  }
  // resolve neutrals: between same dirs take that dir, else paragraph dir
  for (let i = 0; i < runs.length; i++) {
    if (runs[i].dir !== "N") continue;
    const before = runs[i - 1]?.dir, after = runs[i + 1]?.dir;
    runs[i].dir = before && before === after ? before : para;
  }
  const merged: { dir: Dir; text: string }[] = [];
  for (const r of runs) {
    if (merged.length && merged[merged.length - 1].dir === r.dir) merged[merged.length - 1].text += r.text;
    else merged.push({ ...r });
  }
  const visual = (r: { dir: Dir; text: string }) =>
    r.dir === "R" ? [...r.text].reverse().join("") : r.text;
  if (para === "R") return merged.reverse().map(visual).join("");
  return merged.map(visual).join("");
}
/** Display-transform every line of a (possibly multi-line) string. */
export const displayText = (s: string) => s.split("\n").map(displayLine).join("\n");

// ---------- mouse ----------
export function mouseEnabled(env: Record<string, string | undefined>, columns: number): boolean {
  if (env.EASYDEV_MOUSE === "1") return true;
  if (env.EASYDEV_MOUSE === "0") return false;
  const termux = !!env.TERMUX_VERSION || (env.PREFIX ?? "").includes("com.termux");
  if (termux) return false; // taps must scroll/select natively, not inject escapes
  if (columns > 0 && columns < 80) return false;
  return true;
}

// ---------- input tokenizer ----------
const KNOWN_CSI = new Set(["A", "B", "C", "D", "H", "F", "Z"]); // arrows/home/end/shift-tab
const KNOWN_CSI_TILDE = new Set(["1", "2", "3", "4", "5", "6", "7", "8", "11", "13", "15", "17", "19", "20", "21", "23", "24"]);
/**
 * Stateful tokenizer: buffers incomplete escape sequences across chunks,
 * drops mouse (SGR + X10), focus, OSC and unknown CSI sequences entirely,
 * unwraps bracketed paste, and emits plain keys/text.
 */
export class InputTokenizer {
  constructor(private opts: { mouseWheel?: boolean } = {}) {}
  private buf = "";
  private pasting = false;
  push(chunk: string): string[] {
    this.buf += chunk;
    const tokens: string[] = [];
    for (;;) {
      if (!this.buf) break;
      if (this.pasting) {
        const end = this.buf.indexOf("\x1b[201~");
        if (end < 0) {
          // keep a tail that could be a split end-marker
          const keep = Math.min(this.buf.length, 5);
          const text = this.buf.slice(0, this.buf.length - keep);
          if (text) tokens.push(text);
          this.buf = this.buf.slice(this.buf.length - keep);
          break;
        }
        if (end > 0) tokens.push(this.buf.slice(0, end));
        this.buf = this.buf.slice(end + 6);
        this.pasting = false;
        continue;
      }
      const s = this.buf;
      if (s[0] !== "\x1b") {
        const ch = [...s][0];
        tokens.push(ch);
        this.buf = s.slice(ch.length);
        continue;
      }
      if (s.length === 1) break; // wait: could be Esc key or start of sequence
      const c1 = s[1];
      if (c1 === "[") {
        const m = s.match(/^\x1b\[([<>=?]*)([0-9;]*)([@-~])/);
        if (!m) {
          if (/^\x1b\[[<>=?0-9;]*$/.test(s)) break; // incomplete, wait for more
          this.buf = s.slice(2); continue; // malformed, drop ESC[
        }
        const [, priv, params, final] = m;
        this.buf = s.slice(m[0].length);
        if (priv.includes("<")) {
          // SGR mouse: drop clicks/releases always; pass wheel only if enabled
          const btn = Number(params.split(";")[0]);
          if (this.opts.mouseWheel && final === "M" && (btn === 64 || btn === 65)) tokens.push(m[0]);
          continue;
        }
        if (priv) continue; // private modes / device attributes: drop
        if (final === "~" && params === "200") { this.pasting = true; continue; }
        if (final === "~" && params === "201") continue;
        if (final === "I" || final === "O") continue; // focus in/out
        if (KNOWN_CSI.has(final) || (final === "~" && KNOWN_CSI_TILDE.has(params.split(";")[0]))) {
          tokens.push(m[0]);
        }
        continue; // anything else (mouse X10 remnants, reports): drop
      }
      if (c1 === "]") { // OSC ... BEL or ST
        const end = s.search(/\x07|\x1b\\/);
        if (end < 0) { if (s.length < 4096) break; this.buf = ""; continue; }
        this.buf = s.slice(end + (s[end] === "\x07" ? 1 : 2));
        continue;
      }
      if (c1 === "O") { // SS3 arrows/F-keys
        if (s.length < 3) break;
        const map: Record<string, string> = { A: "\x1b[A", B: "\x1b[B", C: "\x1b[C", D: "\x1b[D", H: "\x1b[H", F: "\x1b[F" };
        if (map[s[2]]) tokens.push(map[s[2]]);
        this.buf = s.slice(3);
        continue;
      }
      // Alt+key (incl. Alt+Enter) or Esc followed by a char
      const ch = [...s.slice(1)][0];
      tokens.push("\x1b" + ch);
      this.buf = s.slice(1 + ch.length);
    }
    return tokens;
  }
  /** Flush a lone trailing Esc as the Escape key. */
  flush(): string[] {
    if (this.buf === "\x1b") { this.buf = ""; return ["\x1b"]; }
    this.buf = "";
    return [];
  }
}

// ---------- color / layout policy ----------
/** NO_COLOR (any value, per no-color.org) and TERM=dumb disable color. */
export function colorEnabled(env: Record<string, string | undefined>, isTTY = true): boolean {
  if (!isTTY) return false;
  if ("NO_COLOR" in env) return false;
  if (env.TERM === "dumb") return false;
  return true;
}
/** Effective frame width: never wider than the terminal, sane at 80 cols. */
export function frameWidth(columns: number | undefined): number {
  return Math.max(40, columns || 80);
}
/** One status line: model, tokens, cost (plus dir/agent when they fit). */
export function statusLine(parts: { dir: string; branch?: string; agent: string; model: string;
    tokens: number; cost: number }, width: number): string {
  const tail = `${parts.model} · ${parts.tokens.toLocaleString()} tok · $${parts.cost.toFixed(4)}`;
  const full = `easy_dev ${parts.dir}${parts.branch ? " ⎇ " + parts.branch : ""} · ${parts.agent} · ${tail}`;
  if (textWidth(full) <= width) return full;
  const short = `${parts.agent} · ${tail}`;
  if (textWidth(short) <= width) return short;
  return tail.length <= width ? tail : tail.slice(0, Math.max(0, width - 1)) + "…";
}
/** Collapsed one-line tool summary; details expand with /details or Ctrl+O. */
export function collapsedToolLine(done: boolean, title: string, arg: string, output?: string): string {
  const lines = output ? output.split("\n").filter((l) => l.trim()).length : 0;
  const suffix = done && lines > 1 ? ` (${lines} lines, /details to expand)` : "";
  return `${done ? "✓" : "◐"} ${title} ${arg}${suffix}`.trimEnd();
}
/** Subsequence fuzzy match (for the / and @ pickers), case-insensitive. */
export function fuzzyMatch(query: string, candidate: string): boolean {
  const q = query.toLowerCase(), c = candidate.toLowerCase();
  if (!q) return true;
  if (c.includes(q)) return true;
  let i = 0;
  for (const ch of c) if (ch === q[i]) { i++; if (i === q.length) return true; }
  return false;
}
