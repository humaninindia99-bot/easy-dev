import { describe, expect, test } from "bun:test";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { loadAgents, parsePermissionPairs, parseToolToggles } from "./agents.ts";
import { findSlashCommand, SLASH_COMMANDS_CATALOG } from "./catalog.ts";
import { collectDoctorReport, effectivePermissions, redactConfig } from "./doctor.ts";
import { discoverSkills, loadCommands } from "./extensions.ts";
import { Store } from "./session.ts";

const root = mkdtempSync(join(tmpdir(), "easydev-catalog-"));
const project = join(root, "proj");
mkdirSync(project, { recursive: true });
const env = { ...process.env, XDG_DATA_HOME: join(root, "data"), XDG_CONFIG_HOME: join(root, "config") };

async function cli(args: string[], cwd = project): Promise<{ code: number; out: string }> {
  const proc = Bun.spawn(["bun", join(import.meta.dir, "cli.ts"), ...args], { cwd, env, stdout: "pipe", stderr: "pipe" });
  const out = await new Response(proc.stdout).text() + await new Response(proc.stderr).text();
  return { code: await proc.exited, out };
}

describe("slash catalog", () => {
  test("unique names/aliases, honest statuses, cli equivalents for cli-only", () => {
    const seen = new Set<string>();
    for (const c of SLASH_COMMANDS_CATALOG) {
      for (const n of [c.name, ...(c.aliases ?? [])]) {
        expect(seen.has(n)).toBe(false);
        seen.add(n);
      }
      if (c.status === "cli-only") expect(c.cli).toStartWith("easydev ");
    }
    // TUI-implemented set (keep in sync with packages/tui SLASH_COMMANDS)
    for (const n of ["help", "init", "models", "agents", "sessions", "resume", "new", "clear", "undo", "redo", "compact",
      "share", "unshare", "export", "themes", "editor", "details", "thinking", "connect", "exit", "quit",
      "diff", "doctor", "status", "cost", "tools", "skills", "mcp", "permissions", "config", "commands"])
      expect(findSlashCommand(n)?.status).toBe("implemented");
    expect(findSlashCommand("memory")?.status).toBe("planned");
  });
  test("built-in prompt commands exist and user commands override them", () => {
    expect(loadCommands(project, { telemetry: false }).map((c) => c.name)).toContain("review");
    mkdirSync(join(project, ".easydev", "command"), { recursive: true });
    writeFileSync(join(project, ".easydev", "command", "review.md"), "---\ndescription: mine\n---\nMy review $ARGUMENTS");
    const review = loadCommands(project, { telemetry: false }).find((c) => c.name === "review")!;
    expect(review.description).toBe("mine");
    expect(loadCommands(project, { telemetry: false }).filter((c) => c.name === "review").length).toBe(1);
  });
});

describe("doctor/config/permissions helpers", () => {
  test("redactConfig hides secrets at any depth, keeps the rest", () => {
    const redacted = redactConfig({
      model: "mock/mock-1",
      provider: { x: { apiKey: "sk-secret", baseURL: "https://x" } },
      mcp: { s: { headers: { Authorization: "Bearer abc" } } },
      server: { password: "hunter2", port: 4096 },
    });
    expect(JSON.stringify(redacted)).not.toContain("sk-secret");
    expect(JSON.stringify(redacted)).not.toContain("hunter2");
    expect(redacted.model).toBe("mock/mock-1");
    expect(redacted.server.port).toBe(4096);
  });
  test("doctor report is structured and config failure is a fail check", async () => {
    const report = await collectDoctorReport(project);
    expect(report.checks.map((c) => c.name)).toContain("agents");
    expect(report.ok).toBe(true);
    const bad = join(root, "bad"); mkdirSync(bad, { recursive: true });
    writeFileSync(join(bad, "easydev.json"), "{ not json");
    const badReport = await collectDoctorReport(bad);
    expect(badReport.ok).toBe(false);
    expect(badReport.checks.find((c) => c.name === "config")?.status).toBe("fail");
  });
  test("effective permissions merge agent + config", () => {
    const { rules } = effectivePermissions(project, "plan", { telemetry: false, permission: { edit: "deny" } });
    expect(rules.edit).toBe("deny");
    expect(() => effectivePermissions(project, "nope", { telemetry: false })).toThrow("Unknown agent");
  });
});

describe("agents/skills compat", () => {
  test("frontmatter tools/permission/disable are parsed", () => {
    expect(parseToolToggles("bash=false, edit=true")).toEqual({ bash: false, edit: true });
    expect(parsePermissionPairs("edit=ask, bash=deny")).toEqual({ edit: "ask", bash: "deny" });
    mkdirSync(join(project, ".easydev", "agent"), { recursive: true });
    writeFileSync(join(project, ".easydev", "agent", "auditor.md"),
      "---\ndescription: audits\nmode: subagent\ntools: bash=false\npermission: edit=deny\n---\nAudit only.");
    writeFileSync(join(project, ".easydev", "agent", "off.md"), "---\ndescription: off\ndisable: true\n---\nOff.");
    const agents = loadAgents(project, { telemetry: false });
    const auditor = agents.find((a) => a.name === "auditor")!;
    expect(auditor.tools).toEqual({ bash: false });
    expect(auditor.permission.edit).toBe("deny");
    expect(agents.some((a) => a.name === "off")).toBe(false);
  });
  test("skills discovered from .claude/skills and .agents/skills, .easydev wins clashes", () => {
    mkdirSync(join(project, ".claude", "skills", "demo"), { recursive: true });
    writeFileSync(join(project, ".claude", "skills", "demo", "SKILL.md"), "---\nname: demo\ndescription: claude version\n---\nClaude.");
    mkdirSync(join(project, ".agents", "skills", "other"), { recursive: true });
    writeFileSync(join(project, ".agents", "skills", "other", "SKILL.md"), "---\nname: other\ndescription: agents version\n---\nAgents.");
    mkdirSync(join(project, ".easydev", "skill", "demo"), { recursive: true });
    writeFileSync(join(project, ".easydev", "skill", "demo", "SKILL.md"), "---\nname: demo\ndescription: easydev version\n---\nEasy.");
    const skills = discoverSkills(project);
    expect(skills.find((s) => s.name === "demo")?.description).toBe("easydev version");
    expect(skills.some((s) => s.name === "other")).toBe(true);
  });
});

describe("todos persistence", () => {
  test("todos survive store reopen, fork, export/import; delete cleans up", () => {
    const db = join(root, "todos.db");
    const store = new Store(db);
    const s = store.createSession(project);
    store.setTodos(s.id, [{ content: "ship it", status: "in_progress", priority: "high" }]);
    expect(new Store(db).getTodos(s.id)).toEqual([{ content: "ship it", status: "in_progress", priority: "high" }]);
    const fork = store.fork(s.id)!;
    expect(store.getTodos(fork.id).length).toBe(1);
    expect(store.exportSession(s.id, "markdown")).toContain("[in_progress] ship it");
    const imported = store.importSession(store.exportSession(s.id), project);
    expect(store.getTodos(imported.id).length).toBe(1);
    store.deleteSession(s.id);
    expect(store.getTodos(s.id)).toEqual([]);
  });
});

describe("new CLI commands", () => {
  test("doctor/tools/skills/config/permissions/commands/cost run", async () => {
    writeFileSync(join(project, "easydev.json"), JSON.stringify({
      model: "mock/mock-1",
      provider: { x: { apiKey: "sk-do-not-print" } },
      mcp: { fs: { type: "local", command: ["true"], enabled: true } },
    }));
    expect((await cli(["doctor"])).out).toContain("Easy Dev doctor");
    expect((await cli(["doctor", "--json"])).out).toContain('"checks"');
    expect((await cli(["tools"])).out).toContain("todowrite");
    expect((await cli(["skills", "list"])).out).toContain("demo");
    const config = await cli(["config"]);
    expect(config.out).toContain("mock/mock-1");
    expect(config.out).not.toContain("sk-do-not-print");
    expect((await cli(["permissions", "--agent", "plan"])).out).toContain("edit");
    expect((await cli(["commands"])).out).toContain("/doctor");
    expect((await cli(["cost"])).out).toContain("sessions");
    expect((await cli(["status"])).out).toContain("latest:");
  });
  test("mcp disable/enable/remove edits project easydev.json", async () => {
    expect((await cli(["mcp", "disable", "fs"])).out).toContain("Disabled");
    expect((await cli(["mcp", "list"])).out).toContain("disabled");
    expect((await cli(["mcp", "enable", "fs"])).out).toContain("Enabled");
    expect((await cli(["mcp", "remove", "fs"])).out).toContain("Removed");
    expect((await cli(["mcp", "remove", "fs"])).code).toBe(1);
  });
  test("session show/rename/fork/share/unshare/delete", async () => {
    const store = new Store(join(root, "data", "easydev", "easydev.db"));
    const s = store.createSession(project);
    store.setTodos(s.id, [{ content: "cli todo", status: "pending", priority: "low" }]);
    expect((await cli(["session", "show", s.id])).out).toContain("cli todo");
    expect((await cli(["session", "rename", s.id, "Renamed", "title"])).out).toContain("Renamed title");
    expect((await cli(["session", "fork", s.id])).out).toContain("Forked session");
    expect((await cli(["session", "share", s.id])).out).toContain("/share/");
    expect((await cli(["session", "unshare", s.id])).out).toContain("Unshared");
    expect((await cli(["session", "delete", s.id])).out).toContain("Deleted");
    expect((await cli(["session", "show", s.id])).code).toBe(1);
  });
  test("diff shows untracked files in a git repo", async () => {
    const repo = join(root, "repo"); mkdirSync(repo, { recursive: true });
    Bun.spawnSync(["git", "init", "-q"], { cwd: repo });
    writeFileSync(join(repo, "new.txt"), "hello diff\n");
    const { out } = await cli(["diff"], repo);
    expect(out).toContain("new.txt");
    expect(out).toContain("+hello diff");
  });
});
