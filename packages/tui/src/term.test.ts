import { describe, expect, test } from "bun:test";
import { displayLine, shapeArabic, textWidth, mouseEnabled, InputTokenizer } from "./term.ts";

describe("Persian shaping + bidi", () => {
  test("shapes joined letters", () => {
    // سلام = seen-initial, lam-alef final ligature, meem isolated
    expect(shapeArabic("سلام")).toBe("\ufeb3\ufefc\ufee1");
  });
  test("visual order reverses RTL line", () => {
    const v = displayLine("سلام دنیا");
    // last logical word appears first in visual string
    expect(v.startsWith(shapeArabic("دنیا").split("").reverse().join(""))).toBe(true);
    expect(textWidth(v)).toBe(8); // lam-alef ligature is one cell
  });
  test("embedded English/path keeps LTR order", () => {
    const v = displayLine("مدل Android/TirexNet را نصب کن");
    expect(v).toContain("Android/TirexNet");
    expect(v.indexOf("Android")).toBeGreaterThan(0);
  });
  test("pure LTR untouched", () => {
    expect(displayLine("hello world 123")).toBe("hello world 123");
  });
  test("ZWNJ breaks joining and is invisible", () => {
    const v = displayLine("می‌خواهم");
    expect(v).not.toContain("\u200c");
    expect(textWidth(v)).toBe(7);
  });
  test("Arabic width is 1 per char", () => {
    expect(textWidth("سلام")).toBe(4);
  });
});

describe("mouse + input tokenizer", () => {
  test("mouse disabled on Termux and small screens", () => {
    expect(mouseEnabled({ TERMUX_VERSION: "0.118" }, 120)).toBe(false);
    expect(mouseEnabled({ PREFIX: "/data/data/com.termux/files/usr" }, 120)).toBe(false);
    expect(mouseEnabled({}, 60)).toBe(false);
    expect(mouseEnabled({}, 120)).toBe(true);
    expect(mouseEnabled({ EASYDEV_MOUSE: "1", TERMUX_VERSION: "x" }, 60)).toBe(true);
  });
  test("tap sequences never leak into input", () => {
    const t = new InputTokenizer();
    expect(t.push("\x1b[<0;10;5M\x1b[<0;10;5m")).toEqual([]);
    expect(t.push("a\x1b[<0;3;4Mb")).toEqual(["a", "b"]);
  });
  test("split mouse sequence across chunks is dropped", () => {
    const t = new InputTokenizer();
    expect(t.push("\x1b[<0;1")).toEqual([]);
    expect(t.push("0;5Mhi")).toEqual(["h", "i"]);
  });
  test("wheel passes only when enabled", () => {
    expect(new InputTokenizer().push("\x1b[<64;10;5M")).toEqual([]);
    expect(new InputTokenizer({ mouseWheel: true }).push("\x1b[<64;10;5M"))
      .toEqual(["\x1b[<64;10;5M"]);
    expect(new InputTokenizer({ mouseWheel: true }).push("\x1b[<0;10;5M")).toEqual([]);
  });
  test("focus/OSC/unknown CSI dropped, arrows kept", () => {
    const t = new InputTokenizer();
    expect(t.push("\x1b[I\x1b]0;title\x07\x1b[?25l\x1b[A\x1b[5~")).toEqual(["\x1b[A", "\x1b[5~"]);
  });
  test("bracketed paste unwrapped, Persian typing intact", () => {
    const t = new InputTokenizer();
    expect(t.push("\x1b[200~سلام\x1b[201~")).toEqual(["سلام"]);
    expect(new InputTokenizer().push("سلام")).toEqual(["س", "ل", "ا", "م"]);
  });
});

import { colorEnabled, frameWidth, statusLine, collapsedToolLine, fuzzyMatch } from "./term.ts";
describe("monochrome / 80-col policy", () => {
  test("NO_COLOR and TERM=dumb disable color", () => {
    expect(colorEnabled({ NO_COLOR: "" }, true)).toBe(false);
    expect(colorEnabled({ NO_COLOR: "1" }, true)).toBe(false);
    expect(colorEnabled({ TERM: "dumb" }, true)).toBe(false);
    expect(colorEnabled({}, false)).toBe(false);
    expect(colorEnabled({ TERM: "xterm-256color" }, true)).toBe(true);
  });
  test("frame width floors at 40 and respects 80", () => {
    expect(frameWidth(80)).toBe(80);
    expect(frameWidth(undefined)).toBe(80);
    expect(frameWidth(20)).toBe(40);
  });
  test("status line fits 80 cols with model/tokens/cost", () => {
    const s = statusLine({ dir: "a-very-long-project-directory-name", branch: "feature/long-branch",
      agent: "Build", model: "easydev/easydev-free-code", tokens: 12345, cost: 0.0123 }, 80);
    expect(textWidth(s)).toBeLessThanOrEqual(80);
    expect(s).toContain("easydev/easydev-free-code");
    expect(s).toContain("tok"); expect(s).toContain("$0.0123");
  });
  test("collapsed tool line is one line with a line count", () => {
    const s = collapsedToolLine(true, "bash", "bun test", "a\nb\nc");
    expect(s).not.toContain("\n");
    expect(s).toContain("3 lines");
  });
  test("fuzzy subsequence match for @ picker", () => {
    expect(fuzzyMatch("srcap", "src/app.ts")).toBe(true);
    expect(fuzzyMatch("xyz", "src/app.ts")).toBe(false);
    expect(fuzzyMatch("", "anything")).toBe(true);
  });
});
