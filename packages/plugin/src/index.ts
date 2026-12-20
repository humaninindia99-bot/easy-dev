/** Easy Dev plugin API. A plugin is a default-exported factory returning hooks + optional tools. */
import { z } from "zod";
export { z };
export interface PluginContext { cwd: string; config: Record<string, unknown> }
export interface PluginHooks {
  event?: (e: { type: string; data: unknown }) => void | Promise<void>;
  "tool.execute.before"?: (tool: string, args: Record<string, unknown>) => void | Promise<void>;
  "tool.execute.after"?: (tool: string, result: string) => void | Promise<void>;
  "chat.message"?: (text: string) => string | Promise<string>;
  "permission.ask"?: (tool: string, target: string) => "allow" | "deny" | undefined;
  "shell.env"?: (env: Record<string, string>) => Record<string, string>;
  config?: (cfg: Record<string, unknown>) => Record<string, unknown>;
  auth?: (provider: string) => Promise<string | undefined>;
}
export interface PluginTool {
  name: string; description: string; schema: z.ZodType;
  execute: (args: Record<string, unknown>, ctx: { root: string }) => Promise<string>;
}
export interface Plugin { name: string; hooks: PluginHooks; tools?: PluginTool[] }
export function definePlugin(factory: (ctx: PluginContext) => Plugin | Promise<Plugin>): typeof factory { return factory; }
export function defineTool(tool: PluginTool): PluginTool { return tool; }
