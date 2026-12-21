// Skills (SKILL.md), plugins (hooks), custom tools, custom commands.
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { z } from "zod";
import { parseFrontmatter } from "./agents.ts";
import { configDir, type Config } from "./config.ts";
import type { ToolDef } from "./tools.ts";

export interface Skill { name: string; description: string; path: string; content: string }
export function discoverSkills(cwd: string): Skill[] {
  const skills: Skill[] = [];
  for (const dir of [join(configDir(), "skill"), join(cwd, ".easydev", "skill")]) {
    if (!existsSync(dir)) continue;
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const path = entry.isDirectory() ? join(dir, entry.name, "SKILL.md") : join(dir, entry.name);
      if (!existsSync(path) || !path.endsWith(".md")) continue;
      const { meta, body } = parseFrontmatter(readFileSync(path, "utf8"));
      skills.push({ name: meta.name ?? entry.name.replace(/\.md$/, ""), description: meta.description ?? "", path, content: body });
    }
  }
  return skills;
}

export interface PluginHooks {
  event?: (e: { type: string; data: unknown }) => void | Promise<void>;
  "tool.execute.before"?: (tool: string, args: Record<string, unknown>) => void | Promise<void>;
  "tool.execute.after"?: (tool: string, result: string) => void | Promise<void>;
  "chat.message"?: (text: string) => string | Promise<string>;
  "permission.ask"?: (tool: string, target: string) => "allow" | "deny" | undefined | Promise<"allow" | "deny" | undefined>;
  "shell.env"?: (env: Record<string, string>) => Record<string, string>;
  config?: (cfg: Config) => Config;
  auth?: (provider: string) => Promise<string | undefined>;
}
export interface Plugin { name: string; hooks: PluginHooks; tools?: ToolDef[] }
export async function loadPlugins(cwd: string, config: Config): Promise<Plugin[]> {
  const plugins: Plugin[] = [];
  const sources = [...(config.plugin ?? [])];
  for (const dir of [join(configDir(), "plugin"), join(cwd, ".easydev", "plugin")])
    if (existsSync(dir)) for (const f of readdirSync(dir)) if (/\.(ts|js)$/.test(f)) sources.push(join(dir, f));
  for (const src of sources) {
    try {
      const mod = await import(src.startsWith("/") ? src : src);
      const factory = mod.default ?? mod.plugin;
      const plugin = typeof factory === "function" ? await factory({ cwd, config }) : factory;
      if (plugin) plugins.push({ name: plugin.name ?? src, hooks: plugin.hooks ?? plugin, tools: plugin.tools });
    } catch (e) { console.error(`Plugin failed to load (${src}): ${(e as Error).message}`); }
  }
  // custom tools in .easydev/tool/*.ts exporting {description, args, execute}
  for (const dir of [join(configDir(), "tool"), join(cwd, ".easydev", "tool")]) {
    if (!existsSync(dir)) continue;
    for (const f of readdirSync(dir).filter((x) => /\.(ts|js)$/.test(x))) {
      try {
        const mod = await import(join(dir, f));
        const def = mod.default;
        if (def?.execute) plugins.push({ name: `tool:${f}`, hooks: {}, tools: [{
          name: f.replace(/\.(ts|js)$/, ""), description: def.description ?? "Custom tool",
          schema: def.args ?? z.record(z.string(), z.unknown()),
          execute: (args, ctx) => def.execute(args, ctx),
        }] });
      } catch (e) { console.error(`Custom tool failed (${f}): ${(e as Error).message}`); }
    }
  }
  return plugins;
}

export interface CustomCommand { name: string; description: string; agent?: string; model?: string; template: string }
export function loadCommands(cwd: string, config: Config): CustomCommand[] {
  const commands: CustomCommand[] = [];
  for (const dir of [join(configDir(), "command"), join(cwd, ".easydev", "command")]) {
    if (!existsSync(dir)) continue;
    for (const f of readdirSync(dir).filter((x) => x.endsWith(".md"))) {
      const { meta, body } = parseFrontmatter(readFileSync(join(dir, f), "utf8"));
      commands.push({ name: f.replace(/\.md$/, ""), description: meta.description ?? "", agent: meta.agent, model: meta.model, template: body });
    }
  }
  for (const [name, c] of Object.entries(config.command ?? {}))
    commands.push({ name, description: c.description ?? "", agent: c.agent, model: c.model, template: c.template });
  return commands;
}
export async function expandCommand(cmd: CustomCommand, argsText: string, cwd: string): Promise<string> {
  const args = argsText.split(/\s+/).filter(Boolean);
  let out = cmd.template.replace(/\$ARGUMENTS/g, argsText).replace(/\$(\d+)/g, (_, n) => args[Number(n) - 1] ?? "");
  out = out.replace(/@([\w./-]+)/g, (whole, path) => {
    const full = join(cwd, path);
    return existsSync(full) ? `\n<file path="${path}">\n${readFileSync(full, "utf8")}\n</file>\n` : whole;
  });
  for (const match of [...out.matchAll(/!`([^`]+)`/g)]) {
    const proc = Bun.spawn(["bash", "-lc", match[1]], { cwd, stdout: "pipe", stderr: "pipe" });
    const text = await new Response(proc.stdout).text(); await proc.exited;
    out = out.replace(match[0], text.trim());
  }
  return out;
}
