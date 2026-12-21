import { describe, expect, test, beforeAll } from "bun:test";
import { mkdtempSync, readFileSync, writeFileSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { deepMerge, loadConfig, parseJSONC, substitute } from "../packages/core/src/config.ts";
import { evaluate, globMatch, PermissionGate } from "../packages/core/src/permissions.ts";
import { builtinTools, type ToolContext } from "../packages/core/src/tools.ts";
import { BUILTIN_PROVIDERS, costOf, findModel, parseModelRef } from "../packages/core/src/providers.ts";
import { Store } from "../packages/core/src/session.ts";
import { Engine } from "../packages/core/src/engine.ts";
import { expandCommand, discoverSkills } from "../packages/core/src/extensions.ts";
import { mkdirSync } from "node:fs";

const root = mkdtempSync(join(tmpdir(), "easydev-test-"));
process.env.XDG_DATA_HOME = join(root, "data");
process.env.XDG_CONFIG_HOME = join(root, "config");
const project = join(root, "proj"); mkdirSync(project, { recursive: true });
writeFileSync(join(project, ".gitignore"), "ignored.txt\n");
writeFileSync(join(project, "hello.ts"), "export const x = 1;\n// TODO fix\n");
writeFileSync(join(project, "ignored.txt"), "secret\n");

function ctx(rules: Record<string, never> = {}): ToolContext {
  return { root: project, gate: new PermissionGate({ "*": "allow", ...rules }, project, async () => "once"),
    sessionID: "test", todos: [] };
}
const tool = (name: string) => builtinTools().find((t) => t.name === name)!;

describe("config", () => {
  test("jsonc + substitution + merge precedence", () => {
    expect(parseJSONC('{"a":1,} // comment')).toEqual({ a: 1 });
    process.env.MY_KEY = "abc";
    expect(substitute({ k: "{env:MY_KEY}" }, project)).toEqual({ k: "abc" });
    expect(deepMerge({ a: { b: 1, c: 2 } }, { a: { b: 9 } })).toEqual({ a: { b: 9, c: 2 } });
  });
  test("project config loads and validates", () => {
    writeFileSync(join(project, "easydev.json"), JSON.stringify({ model: "mock/mock-1", permission: { bash: { "git *": "allow", "rm *": "ask" } } }));
    const cfg = loadConfig(project);
    expect(cfg.model).toBe("mock/mock-1");
  });
});
describe("permissions", () => {
  test("pattern rules last-match wins", () => {
    expect(evaluate({ bash: { "git *": "allow", "rm *": "ask", "*": "deny" } }, "bash", "git status")).toBe("allow");
    expect(evaluate({ bash: { "*": "deny", "rm *": "ask" } }, "bash", "rm x")).toBe("ask");
    expect(globMatch("git *", "git push origin")).toBe(true);
  });
  test("outside root asks", async () => {
    const gate = new PermissionGate({ "*": "allow", external_directory: "ask" }, project, async () => "reject");
    expect((await gate.check("read", "/etc/passwd", "/etc/passwd")).ok).toBe(false);
  });
});
describe("tools", () => {
  test("read/write/edit/glob/grep/list respect gitignore", async () => {
    expect(await tool("read").execute({ filePath: "hello.ts" }, ctx())).toContain("export const x");
    await tool("write").execute({ filePath: "out.txt", content: "hi" }, ctx());
    expect(readFileSync(join(project, "out.txt"), "utf8")).toBe("hi");
    await tool("edit").execute({ filePath: "out.txt", oldString: "hi", newString: "hello" }, ctx());
    expect(readFileSync(join(project, "out.txt"), "utf8")).toBe("hello");
    expect(await tool("glob").execute({ pattern: "**/*.ts" }, ctx())).toContain("hello.ts");
    expect(await tool("grep").execute({ pattern: "TODO" }, ctx())).toContain("hello.ts");
    expect(await tool("list").execute({}, ctx())).not.toContain("ignored.txt");
  });
  test("bash runs with exit code", async () => {
    expect(await tool("bash").execute({ command: "echo easydev" }, ctx())).toContain("easydev");
  });
  test("edit rejects ambiguous oldString", async () => {
    writeFileSync(join(project, "dup.txt"), "a a a");
    await expect(tool("edit").execute({ filePath: "dup.txt", oldString: "a", newString: "b" }, ctx())).rejects.toThrow("3 times");
  });
  test("todo write/read", async () => {
    const c = ctx();
    await tool("todowrite").execute({ todos: [{ content: "ship", status: "in_progress" }] }, c);
    expect(await tool("todoread").execute({}, c)).toContain("ship");
  });
});
describe("providers", () => {
  test("75+ providers, model refs, cost", () => {
    expect(BUILTIN_PROVIDERS.length).toBeGreaterThanOrEqual(75);
    expect(parseModelRef("anthropic/claude-sonnet-4-5")).toEqual({ provider: "anthropic", model: "claude-sonnet-4-5" });
    const found = findModel(BUILTIN_PROVIDERS, "openai/gpt-5")!;
    expect(costOf(found.model, 1_000_000, 0)).toBeCloseTo(1.25);
  });
});
describe("sessions", () => {
  test("create/message/fork/share/export/import/revert", () => {
    const store = new Store(join(root, "test.db"));
    const s = store.createSession(project);
    store.addMessage(s.id, "user", "hello");
    const m2 = store.addMessage(s.id, "assistant", "hi");
    store.addMessage(s.id, "user", "later");
    const fork = store.fork(s.id, m2.id)!;
    expect(store.messages(fork.id).length).toBe(2);
    const shareID = store.share(s.id);
    expect(store.sharedSession(shareID)?.id).toBe(s.id);
    store.unshare(s.id);
    expect(store.sharedSession(shareID)).toBeUndefined();
    const exported = store.exportSession(s.id);
    const imported = store.importSession(exported, project);
    expect(store.messages(imported.id).length).toBe(3);
    store.deleteMessagesAfter(s.id, m2.id);
    expect(store.messages(s.id).length).toBe(2);
  });
});
describe("extensions", () => {
  test("custom command expansion $ARGUMENTS $1 shell file", async () => {
    const out = await expandCommand({ name: "x", description: "", template: "Fix $1 in $ARGUMENTS !`echo shellout`" }, "bug now", project);
    expect(out).toContain("Fix bug in bug now shellout");
  });
  test("skills discovered", () => {
    mkdirSync(join(project, ".easydev", "skill", "demo"), { recursive: true });
    writeFileSync(join(project, ".easydev", "skill", "demo", "SKILL.md"), "---\nname: demo\ndescription: demo skill\n---\nDo demo things.");
    expect(discoverSkills(project).some((s) => s.name === "demo")).toBe(true);
  });
});
describe("engine with mock provider", () => {
  test("agent creates file via tool loop and persists session", async () => {
    const engine = new Engine(project);
    await engine.init();
    const session = engine.store.createSession(project, "build", "mock/mock-1");
    const result = await engine.prompt(session.id, "create file made.txt with content from-mock", { auto: true });
    expect(existsSync(join(project, "made.txt"))).toBe(true);
    expect(readFileSync(join(project, "made.txt"), "utf8")).toBe("from-mock");
    expect(result.content).toContain("Done");
    expect(engine.store.messages(session.id).length).toBeGreaterThanOrEqual(3);
    engine.close();
  });
  test("plan agent exists, explore is read-only", () => {
    const engine = new Engine(project);
    expect(engine.agent("plan").mode).toBe("primary");
    expect(evaluate(engine.agent("explore").permission, "edit", "x")).toBe("deny");
  });
});
