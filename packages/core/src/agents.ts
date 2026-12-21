import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { configDir, type Config } from "./config.ts";
import { BUILD_PERMISSIONS, PLAN_PERMISSIONS, type RuleSet } from "./permissions.ts";

export interface AgentDef {
  name: string; description: string; mode: "primary" | "subagent" | "all";
  model?: string; temperature?: number; prompt: string;
  tools?: Record<string, boolean>; permission: RuleSet; disable?: boolean;
}
export const BUILTIN_AGENTS: AgentDef[] = [
  { name: "build", description: "Default agent with full access", mode: "primary", permission: BUILD_PERMISSIONS,
    prompt: "You are Easy Dev, an expert coding agent. Use tools to inspect, edit and test code. Be concise. Verify changes by running tests." },
  { name: "plan", description: "Read-only analysis and planning; asks before edits/bash", mode: "primary", permission: PLAN_PERMISSIONS,
    prompt: "You are Easy Dev in plan mode. Analyze and propose a plan. Do not edit files without approval. Read and search freely." },
  { name: "general", description: "Multi-step research and search subagent", mode: "subagent", permission: BUILD_PERMISSIONS,
    prompt: "You are a general subagent. Complete the delegated multi-step task and return a concise result." },
  { name: "explore", description: "Fast read-only codebase exploration", mode: "subagent", permission: { "*": "deny", read: "allow", glob: "allow", grep: "allow", list: "allow" },
    prompt: "You are an explore subagent. Search the codebase read-only and report findings with file paths." },
];
export function parseFrontmatter(text: string): { meta: Record<string, string>; body: string } {
  if (!text.startsWith("---")) return { meta: {}, body: text };
  const end = text.indexOf("\n---", 3);
  if (end < 0) return { meta: {}, body: text };
  const meta: Record<string, string> = {};
  for (const line of text.slice(3, end).split("\n")) {
    const i = line.indexOf(":");
    if (i > 0) meta[line.slice(0, i).trim()] = line.slice(i + 1).trim();
  }
  return { meta, body: text.slice(end + 4).trim() };
}
export function loadAgents(cwd: string, config: Config): AgentDef[] {
  const byName = new Map(BUILTIN_AGENTS.map((a) => [a.name, { ...a }]));
  for (const dir of [join(configDir(), "agent"), join(cwd, ".easydev", "agent")]) {
    if (!existsSync(dir)) continue;
    for (const file of readdirSync(dir).filter((f) => f.endsWith(".md"))) {
      const { meta, body } = parseFrontmatter(readFileSync(join(dir, file), "utf8"));
      const name = file.replace(/\.md$/, "");
      byName.set(name, { name, description: meta.description ?? "", mode: (meta.mode as AgentDef["mode"]) ?? "all",
        model: meta.model, temperature: meta.temperature ? Number(meta.temperature) : undefined,
        prompt: body, tools: parseToolToggles(meta.tools),
        permission: { ...BUILD_PERMISSIONS, ...parsePermissionPairs(meta.permission) },
        disable: meta.disable === "true" || undefined });
    }
  }
  for (const [name, over] of Object.entries(config.agent ?? {})) {
    const base = byName.get(name) ?? { name, description: "", mode: "all" as const, prompt: "", permission: BUILD_PERMISSIONS };
    byName.set(name, { ...base, ...over, name, prompt: over.prompt ?? base.prompt,
      permission: { ...base.permission, ...(over.permission ?? {}) } as RuleSet });
  }
  return [...byName.values()].filter((a) => !a.disable);
}
export function loadContextFiles(cwd: string, config: Config): string {
  const parts: string[] = [];
  for (const p of [join(configDir(), "AGENTS.md"), join(cwd, "AGENTS.md"), join(cwd, "CLAUDE.md")])
    if (existsSync(p)) parts.push(`# ${p}\n${readFileSync(p, "utf8")}`);
  for (const glob of config.instructions ?? []) {
    const path = join(cwd, glob);
    if (existsSync(path)) parts.push(readFileSync(path, "utf8"));
  }
  return parts.join("\n\n");
}
export function repoMap(cwd: string, files: string[]): string {
  return `Project: ${cwd}\nFiles (${files.length}):\n${files.slice(0, 200).join("\n")}`;
}

/** Frontmatter `tools: bash=false, edit=false` (also accepts `bash: false` pairs). */
export function parseToolToggles(text?: string): Record<string, boolean> | undefined {
  if (!text) return undefined;
  const out: Record<string, boolean> = {};
  for (const pair of text.split(",")) {
    const m = pair.trim().match(/^([\w-]+)\s*[:=]\s*(true|false)$/);
    if (m) out[m[1]] = m[2] === "true";
  }
  return Object.keys(out).length ? out : undefined;
}
/** Frontmatter `permission: edit=ask, bash=deny, webfetch=allow`. */
export function parsePermissionPairs(text?: string): RuleSet {
  const out: RuleSet = {};
  if (!text) return out;
  for (const pair of text.split(",")) {
    const m = pair.trim().match(/^([\w-]+)\s*[:=]\s*(allow|ask|deny)$/);
    if (m) out[m[1]] = m[2] as RuleSet[string];
  }
  return out;
}
