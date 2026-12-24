import { describe, expect, test } from "bun:test";
import { mkdtempSync, writeFileSync, existsSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { BUILTIN_PROVIDERS, findModel, loadProviders } from "./providers.ts";
import { redact, resolveKey } from "./auth.ts";
import { BUILD_PERMISSIONS, evaluate, PermissionGate } from "./permissions.ts";
import { builtinTools, diffPreview, shellArgv, type ToolContext } from "./tools.ts";
import { Engine } from "./engine.ts";

const root = mkdtempSync(join(tmpdir(), "easydev-providers-"));
process.env.XDG_DATA_HOME = join(root, "data");
process.env.XDG_CONFIG_HOME = join(root, "config");

describe("easydev free provider", () => {
  test("canonical provider, legacy zen alias, free catalog", () => {
    const easydev = BUILTIN_PROVIDERS.find((p) => p.id === "easydev")!;
    expect(easydev.baseURL).toBe("https://easy-dev.aivern.online/v1");
    expect(easydev.env).toContain("EASYDEV_API_KEY");
    expect(easydev.models.map((m) => m.id)).toContain("easydev-free-code");
    expect(findModel(BUILTIN_PROVIDERS, "zen/easydev-free-fast")?.provider.id).toBe("zen");
    for (const id of ["zai", "kilo", "ovh", "aihorde", "freellmapi", "groq", "openrouter"]) {
      const p = BUILTIN_PROVIDERS.find((x) => x.id === id)!;
      expect(p.free).toBe(true);
      expect(p.note).toBeTruthy();
    }
    expect(BUILTIN_PROVIDERS.find((p) => p.id === "freellmapi")!.note).toContain("personal experimentation");
    expect(BUILTIN_PROVIDERS.find((p) => p.id === "freellmapi")!.baseURL).toBe("http://127.0.0.1:3001/v1");
  });
  test("keyless tiers need explicit opt-in", () => {
    const kilo = BUILTIN_PROVIDERS.find((p) => p.id === "kilo")!;
    delete process.env.KILO_API_KEY; delete process.env.KILO_KEYLESS_ENABLED;
    expect(resolveKey(kilo)).toBeUndefined();
    process.env.KILO_KEYLESS_ENABLED = "true";
    expect(resolveKey(kilo)).toBe("keyless");
    delete process.env.KILO_KEYLESS_ENABLED;
  });
  test("edz_ keys are redacted", () => {
    expect(redact("key edz_abcdefgh12345678 end")).not.toContain("abcdefgh");
  });
  test("loadProviders keeps builtin-only providers", () => {
    expect(loadProviders().some((p) => p.id === "easydev")).toBe(true);
  });
});

describe("diff approval + abort", () => {
  test("build asks before edits and shell, safe reads allowed", () => {
    expect(evaluate(BUILD_PERMISSIONS, "edit", "x.ts")).toBe("ask");
    expect(evaluate(BUILD_PERMISSIONS, "bash", "rm -rf /")).toBe("ask");
    expect(evaluate(BUILD_PERMISSIONS, "bash", "git status")).toBe("allow");
    expect(evaluate(BUILD_PERMISSIONS, "read", "x.ts")).toBe("allow");
  });
  test("diffPreview shows only the changed hunk", () => {
    const d = diffPreview("a.txt", "one\ntwo\nthree\n", "one\nTWO\nthree\n");
    expect(d).toContain("-two"); expect(d).toContain("+TWO"); expect(d).toContain(" one");
    expect(diffPreview("new.txt", null, "hi\n")).toContain("--- /dev/null");
  });
  test("write tool passes a diff detail to the approval gate", async () => {
    let seen = "";
    const gate = new PermissionGate({ "*": "ask" }, root, async (_t, _target, detail) => { seen = detail ?? ""; return "once"; });
    const ctx: ToolContext = { root, gate, sessionID: "t", todos: [] };
    await builtinTools().find((t) => t.name === "write")!.execute({ filePath: "w.txt", content: "hello\n" }, ctx);
    expect(seen).toContain("+hello");
    expect(readFileSync(join(root, "w.txt"), "utf8")).toBe("hello\n");
  });
  test("rejected approval does not write", async () => {
    const gate = new PermissionGate({ "*": "ask" }, root, async () => "reject");
    const ctx: ToolContext = { root, gate, sessionID: "t", todos: [] };
    await expect(builtinTools().find((t) => t.name === "write")!
      .execute({ filePath: "nope.txt", content: "x" }, ctx)).rejects.toThrow("rejected");
    expect(existsSync(join(root, "nope.txt"))).toBe(false);
  });
  test("abort while approval is open rejects promptly", async () => {
    const controller = new AbortController();
    const gate = new PermissionGate({ "*": "ask" }, root,
      () => new Promise(() => {}), controller.signal); // never answers
    const pending = gate.check("edit", "x.ts");
    controller.abort();
    expect((await pending).ok).toBe(false);
  });
  test("engine prompt honours an already-aborted signal", async () => {
    const engine = new Engine(root);
    await engine.init();
    const session = engine.store.createSession(root, "build", "mock/mock-1");
    const controller = new AbortController(); controller.abort();
    await expect(engine.prompt(session.id, "hello", { auto: true, signal: controller.signal }))
      .rejects.toThrow("Interrupted");
    engine.close();
  });
  test("shell argv per platform", () => {
    expect(shellArgv("dir", "win32")).toEqual(["cmd", "/c", "dir"]);
    expect(shellArgv("ls", "linux")).toEqual(["bash", "-lc", "ls"]);
  });
  test("auth login easydev saves an edz_ key without echoing it back", async () => {
    const env = { ...process.env, XDG_DATA_HOME: join(root, "data2"), XDG_CONFIG_HOME: join(root, "config2"),
      EASYDEV_API_KEY: "edz_testkey1234567890" };
    const proc = Bun.spawn(["bun", join(import.meta.dir, "cli.ts"), "auth", "login", "easydev"],
      { cwd: root, env, stdout: "pipe", stderr: "pipe" });
    const out = await new Response(proc.stdout).text() + await new Response(proc.stderr).text();
    expect(await proc.exited).toBe(0);
    expect(out).toContain("edz_");
    expect(out).not.toContain("edz_testkey1234567890");
    const saved = JSON.parse(readFileSync(join(root, "data2", "easydev", "auth.json"), "utf8"));
    expect(saved.easydev.key).toBe("edz_testkey1234567890");
  });
});
