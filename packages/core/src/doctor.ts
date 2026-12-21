// `easydev doctor` / `easydev status` / `easydev config` helpers.
// Read-only: never prints secret values, never starts MCP/LSP servers.
import { existsSync } from "node:fs";
import { join } from "node:path";
import { loadAgents } from "./agents.ts";
import { loadAuth } from "./auth.ts";
import { configDir, dataDir, loadConfig, type Config } from "./config.ts";
import { discoverSkills, loadCommands } from "./extensions.ts";
import type { RuleSet } from "./permissions.ts";
import { loadProviders } from "./providers.ts";
import { isGitRepo } from "./snapshot.ts";

export interface DoctorCheck { name: string; status: "ok" | "warn" | "fail"; detail: string }
export interface DoctorReport { directory: string; ok: boolean; checks: DoctorCheck[] }

const SECRET_KEY = /(api[_-]?key|token|secret|password|authorization|credential)/i;
/** Deep-copy a config with every secret-looking value replaced by "***". */
export function redactConfig<T>(value: T, key = ""): T {
  if (typeof value === "string") return (SECRET_KEY.test(key) && value ? "***" : value) as T;
  if (Array.isArray(value)) return value.map((v) => redactConfig(v, key)) as T;
  if (value && typeof value === "object")
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, redactConfig(v, k)])) as T;
  return value;
}

/** Effective permission rules for an agent: agent rules overridden by config. */
export function effectivePermissions(cwd: string, agentName = "build", config?: Config): { agent: string; rules: RuleSet } {
  const cfg = config ?? loadConfig(cwd);
  const agent = loadAgents(cwd, cfg).find((a) => a.name === agentName);
  if (!agent) throw new Error(`Unknown agent "${agentName}". Run \`easydev agent list\`.`);
  return { agent: agent.name, rules: { ...agent.permission, ...(cfg.permission ?? {}) } };
}

export async function collectDoctorReport(cwd: string): Promise<DoctorReport> {
  const checks: DoctorCheck[] = [];
  const add = (name: string, status: DoctorCheck["status"], detail: string) => checks.push({ name, status, detail });

  add("bun", "ok", `Bun ${process.versions.bun ?? "(not running under Bun)"} on ${process.platform}/${process.arch}`);
  add("git", Bun.which("git") ? "ok" : "warn", Bun.which("git") ? "git found (snapshots/diff available)" : "git not found — snapshots, undo/redo and /diff need it");
  add("ripgrep", Bun.which("rg") ? "ok" : "warn", Bun.which("rg") ? "rg found (fast grep)" : "rg not found — grep tool falls back to a slower scan");
  const inGit = await isGitRepo(cwd);
  add("project", inGit ? "ok" : "warn", `${cwd}${inGit ? " (git repo)" : " (not a git repo)"}`);
  add("instructions", existsSync(join(cwd, "AGENTS.md")) || existsSync(join(cwd, "CLAUDE.md")) ? "ok" : "warn",
    existsSync(join(cwd, "AGENTS.md")) ? "AGENTS.md present" : existsSync(join(cwd, "CLAUDE.md")) ? "CLAUDE.md present" : "no AGENTS.md — run /init in the TUI");

  let config: Config | undefined;
  try {
    config = loadConfig(cwd);
    add("config", "ok", `config loads (global ${configDir()}, project easydev.json/.easydev/)`);
  } catch (e) {
    add("config", "fail", (e as Error).message);
  }
  if (config) {
    const providers = loadProviders();
    const auth = loadAuth();
    const connected = providers.filter((p) => auth[p.id] || p.env.some((e) => process.env[e])).map((p) => p.id);
    const model = config.model ?? "mock/mock-1 (default)";
    add("model", config.model ? "ok" : "warn", `model: ${model}${config.small_model ? `, small_model: ${config.small_model}` : ""}`);
    add("providers", connected.length ? "ok" : "warn",
      connected.length ? `${connected.length} provider(s) with credentials: ${connected.slice(0, 8).join(", ")}` : "no provider credentials — `easydev auth login <provider>` or set an API-key env var (mock/local providers still work)");
    const agents = loadAgents(cwd, config);
    add("agents", "ok", agents.map((a) => `${a.name} (${a.mode})`).join(", "));
    const skills = discoverSkills(cwd);
    add("skills", "ok", skills.length ? skills.map((s) => s.name).join(", ") : "none discovered (.easydev/skill, .claude/skills, .agents/skills)");
    const commands = loadCommands(cwd, config);
    add("commands", "ok", commands.map((c) => `/${c.name}`).join(" ") || "none");
    const mcp = Object.entries(config.mcp ?? {});
    add("mcp", "ok", mcp.length ? mcp.map(([n, c]) => `${n} (${c.type}${c.enabled === false ? ", disabled" : ""})`).join(", ") : "no MCP servers configured");
    add("lsp", config.lsp === false ? "warn" : "ok", config.lsp === false ? "disabled in config" : "enabled (servers must be installed by you; no auto-download)");
    add("permissions", "ok", `build agent rules: ${JSON.stringify(effectivePermissions(cwd, "build", config).rules)}`);
  }
  add("data", "ok", `sessions/credentials under ${dataDir()}`);
  return { directory: cwd, ok: !checks.some((c) => c.status === "fail"), checks };
}

export function formatDoctorReport(report: DoctorReport): string {
  const icon = { ok: "✓", warn: "!", fail: "✗" } as const;
  return [`Easy Dev doctor — ${report.directory}`,
    ...report.checks.map((c) => `${icon[c.status]} ${c.name}: ${c.detail}`),
    report.ok ? "No blocking problems found." : "Blocking problems found (✗ above)."].join("\n");
}
