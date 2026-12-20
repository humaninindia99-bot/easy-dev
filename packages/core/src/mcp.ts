// MCP client: local stdio + remote HTTP (JSON-RPC). OAuth tokens for remote
// servers are stored in auth.json under `mcp:<name>` by `easydev mcp auth`.
import { z } from "zod";
import { loadAuth } from "./auth.ts";
import type { Config } from "./config.ts";
import type { ToolDef } from "./tools.ts";

interface RpcResponse { id: number; result?: { tools?: { name: string; description?: string; inputSchema?: unknown }[]; content?: { type: string; text?: string }[] }; error?: { message: string } }

export class McpClient {
  private proc?: ReturnType<typeof Bun.spawn>;
  private nextID = 1; private pending = new Map<number, (r: RpcResponse) => void>(); private buffer = "";
  constructor(private name: string, private cfg: NonNullable<Config["mcp"]>[string]) {}
  async connect(): Promise<void> {
    if (this.cfg.type === "remote") { await this.rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "easydev", version: "0.1.0" } }); return; }
    if (!this.cfg.command?.length) throw new Error(`MCP server ${this.name}: missing command`);
    this.proc = Bun.spawn(this.cfg.command, { stdin: "pipe", stdout: "pipe", stderr: "ignore",
      env: { ...process.env, ...(this.cfg.environment ?? {}) } });
    const reader = (this.proc.stdout as ReadableStream<Uint8Array>).getReader();
    const decoder = new TextDecoder();
    (async () => {
      for (;;) {
        const { done, value } = await reader.read(); if (done) break;
        this.buffer += decoder.decode(value, { stream: true });
        const lines = this.buffer.split("\n"); this.buffer = lines.pop() ?? "";
        for (const line of lines) {
          try { const msg = JSON.parse(line) as RpcResponse; this.pending.get(msg.id)?.(msg); this.pending.delete(msg.id); } catch { /* ignore */ }
        }
      }
    })();
    await this.rpc("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "easydev", version: "0.1.0" } });
    this.notify("notifications/initialized");
  }
  private notify(method: string): void {
    if (this.proc) (this.proc.stdin as { write: (s: string) => void }).write(JSON.stringify({ jsonrpc: "2.0", method }) + "\n");
  }
  private async rpc(method: string, params: unknown): Promise<RpcResponse> {
    const id = this.nextID++;
    const payload = { jsonrpc: "2.0", id, method, params };
    if (this.cfg.type === "remote") {
      const token = loadAuth()[`mcp:${this.name}`]?.access;
      const res = await fetch(this.cfg.url!, { method: "POST",
        headers: { "content-type": "application/json", accept: "application/json, text/event-stream", ...(this.cfg.headers ?? {}), ...(token ? { authorization: `Bearer ${token}` } : {}) },
        body: JSON.stringify(payload) });
      if (res.status === 401) throw new Error(`MCP ${this.name} needs auth: run \`easydev mcp auth ${this.name}\``);
      const text = await res.text();
      const line = text.split("\n").find((l) => l.startsWith("data: "))?.slice(6) ?? text;
      return JSON.parse(line) as RpcResponse;
    }
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`MCP ${this.name} timeout on ${method}`)), this.cfg.timeout ?? 30000);
      this.pending.set(id, (r) => { clearTimeout(timer); resolve(r); });
      (this.proc!.stdin as { write: (s: string) => void }).write(JSON.stringify(payload) + "\n");
    });
  }
  async tools(): Promise<ToolDef[]> {
    const res = await this.rpc("tools/list", {});
    if (res.error) throw new Error(`MCP ${this.name}: ${res.error.message}`);
    return (res.result?.tools ?? []).map((t) => ({
      name: `${this.name}_${t.name}`, description: t.description ?? `MCP tool ${t.name} from ${this.name}`,
      schema: z.record(z.string(), z.unknown()),
      execute: async (args) => {
        const call = await this.rpc("tools/call", { name: t.name, arguments: args });
        if (call.error) throw new Error(call.error.message);
        return (call.result?.content ?? []).map((c) => c.text ?? "").join("\n");
      },
    }));
  }
  close(): void { this.proc?.kill(); }
}
export async function loadMcpTools(config: Config, onStatus?: (name: string, ok: boolean, error?: string) => void): Promise<{ tools: ToolDef[]; clients: McpClient[] }> {
  const tools: ToolDef[] = []; const clients: McpClient[] = [];
  for (const [name, cfg] of Object.entries(config.mcp ?? {})) {
    if (cfg.enabled === false) continue;
    const client = new McpClient(name, cfg);
    try { await client.connect(); tools.push(...await client.tools()); clients.push(client); onStatus?.(name, true); }
    catch (e) { onStatus?.(name, false, (e as Error).message); }
  }
  return { tools, clients };
}
