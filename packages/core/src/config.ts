import { existsSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { z } from "zod";

export const PermissionRule = z.union([z.enum(["allow", "ask", "deny"]), z.record(z.string(), z.enum(["allow", "ask", "deny"]))]);
export const ConfigSchema = z.object({
  $schema: z.string().optional(),
  model: z.string().optional(),
  small_model: z.string().optional(),
  provider: z.record(z.string(), z.object({
    baseURL: z.string().optional(), apiKey: z.string().optional(),
    headers: z.record(z.string(), z.string()).optional(),
    options: z.record(z.string(), z.unknown()).optional(),
    models: z.record(z.string(), z.object({
      temperature: z.number().optional(), top_p: z.number().optional(),
      reasoningEffort: z.string().optional(), maxTokens: z.number().optional(),
    }).passthrough()).optional(),
  }).passthrough()).optional(),
  agent: z.record(z.string(), z.object({
    description: z.string().optional(), mode: z.enum(["primary", "subagent", "all"]).optional(),
    model: z.string().optional(), temperature: z.number().optional(),
    prompt: z.string().optional(), tools: z.record(z.string(), z.boolean()).optional(),
    permission: z.record(z.string(), PermissionRule).optional(), disable: z.boolean().optional(),
  }).passthrough()).optional(),
  command: z.record(z.string(), z.object({ template: z.string(), description: z.string().optional(), agent: z.string().optional(), model: z.string().optional() }).passthrough()).optional(),
  mcp: z.record(z.string(), z.object({
    type: z.enum(["local", "remote"]).default("local"), command: z.array(z.string()).optional(),
    url: z.string().optional(), headers: z.record(z.string(), z.string()).optional(),
    environment: z.record(z.string(), z.string()).optional(), enabled: z.boolean().default(true),
    timeout: z.number().optional(),
  }).passthrough()).optional(),
  permission: z.record(z.string(), PermissionRule).optional(),
  tools: z.record(z.string(), z.boolean()).optional(),
  formatter: z.union([z.boolean(), z.record(z.string(), z.object({ command: z.array(z.string()), extensions: z.array(z.string()) }))]).optional(),
  lsp: z.union([z.boolean(), z.record(z.string(), z.object({ command: z.array(z.string()), extensions: z.array(z.string()) }))]).optional(),
  instructions: z.array(z.string()).optional(),
  keybinds: z.record(z.string(), z.string()).optional(),
  theme: z.string().optional(),
  share: z.enum(["manual", "auto", "disabled"]).optional(),
  autoupdate: z.boolean().optional(),
  plugin: z.array(z.string()).optional(),
  disabled_providers: z.array(z.string()).optional(),
  server: z.object({ port: z.number().optional(), hostname: z.string().optional(), password: z.string().optional() }).optional(),
  compaction: z.object({ auto: z.boolean().default(true), threshold: z.number().default(0.85) }).optional(),
  telemetry: z.boolean().default(false),
}).passthrough();
export type Config = z.infer<typeof ConfigSchema>;

export function configDir(): string { return process.env.XDG_CONFIG_HOME ? join(process.env.XDG_CONFIG_HOME, "easydev") : join(homedir(), ".config", "easydev"); }
export function dataDir(): string { return process.env.XDG_DATA_HOME ? join(process.env.XDG_DATA_HOME, "easydev") : join(homedir(), ".local", "share", "easydev"); }

export function parseJSONC(text: string): unknown {
  const stripped = text.replace(/\/\/[^\n]*/g, "").replace(/\/\*[\s\S]*?\*\//g, "").replace(/,(\s*[}\]])/g, "$1");
  return JSON.parse(stripped);
}
export function substitute(value: unknown, baseDir: string): unknown {
  if (typeof value === "string") {
    return value
      .replace(/\{env:([A-Za-z_][A-Za-z0-9_]*)\}/g, (_, k) => process.env[k] ?? "")
      .replace(/\{file:([^}]+)\}/g, (_, p) => { try { return readFileSync(join(baseDir, p), "utf8").trim(); } catch { return ""; } });
  }
  if (Array.isArray(value)) return value.map((v) => substitute(v, baseDir));
  if (value && typeof value === "object") return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, substitute(v, baseDir)]));
  return value;
}
export function deepMerge(a: Record<string, unknown>, b: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = { ...a };
  for (const [k, v] of Object.entries(b)) {
    if (v && typeof v === "object" && !Array.isArray(v) && out[k] && typeof out[k] === "object" && !Array.isArray(out[k]))
      out[k] = deepMerge(out[k] as Record<string, unknown>, v as Record<string, unknown>);
    else out[k] = v;
  }
  return out;
}
function readConfigFile(path: string): Record<string, unknown> {
  if (!existsSync(path)) return {};
  try { return substitute(parseJSONC(readFileSync(path, "utf8")), join(path, "..")) as Record<string, unknown>; }
  catch (e) { throw new Error(`Invalid config ${path}: ${(e as Error).message}. Fix the JSON/JSONC syntax.`); }
}
/** Precedence: global < EASYDEV_CONFIG < project < inline env override. */
export function loadConfig(cwd: string): Config {
  let cfg: Record<string, unknown> = {};
  cfg = deepMerge(cfg, readConfigFile(join(configDir(), "easydev.json")));
  cfg = deepMerge(cfg, readConfigFile(join(configDir(), "easydev.jsonc")));
  if (process.env.EASYDEV_CONFIG) cfg = deepMerge(cfg, readConfigFile(process.env.EASYDEV_CONFIG));
  cfg = deepMerge(cfg, readConfigFile(join(cwd, "easydev.json")));
  cfg = deepMerge(cfg, readConfigFile(join(cwd, "easydev.jsonc")));
  cfg = deepMerge(cfg, readConfigFile(join(cwd, ".easydev", "easydev.json")));
  if (process.env.EASYDEV_CONFIG_CONTENT) cfg = deepMerge(cfg, JSON.parse(process.env.EASYDEV_CONFIG_CONTENT));
  const parsed = ConfigSchema.safeParse(cfg);
  if (!parsed.success) throw new Error(`Config validation failed: ${parsed.error.issues.map((i) => `${i.path.join(".")}: ${i.message}`).join("; ")}`);
  return parsed.data;
}
export const CONFIG_SCHEMA_JSON: Record<string, unknown> = {
  $schema: "http://json-schema.org/draft-07/schema#", title: "Easy Dev config", type: "object",
  properties: {
    model: { type: "string" }, small_model: { type: "string" }, theme: { type: "string" },
    provider: { type: "object" }, agent: { type: "object" }, command: { type: "object" },
    mcp: { type: "object" }, permission: { type: "object" }, tools: { type: "object" },
    keybinds: { type: "object" }, server: { type: "object" },
    instructions: { type: "array", items: { type: "string" } },
    plugin: { type: "array", items: { type: "string" } },
    disabled_providers: { type: "array", items: { type: "string" } },
    share: { enum: ["manual", "auto", "disabled"] }, autoupdate: { type: "boolean" },
    formatter: { type: ["boolean", "object"] }, lsp: { type: ["boolean", "object"] },
  },
};
