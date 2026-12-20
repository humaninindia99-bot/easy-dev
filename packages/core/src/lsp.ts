// Minimal LSP client (stdio JSON-RPC with Content-Length framing) +
// auto-formatters. Servers are auto-detected per language.
import { extname, join } from "node:path";
import type { Config } from "./config.ts";

export const LSP_SERVERS: Record<string, { command: string[]; extensions: string[] }> = {
  typescript: { command: ["typescript-language-server", "--stdio"], extensions: [".ts", ".tsx", ".js", ".jsx"] },
  python: { command: ["pyright-langserver", "--stdio"], extensions: [".py"] },
  go: { command: ["gopls"], extensions: [".go"] },
  rust: { command: ["rust-analyzer"], extensions: [".rs"] },
  cpp: { command: ["clangd"], extensions: [".c", ".cpp", ".h", ".hpp"] },
  java: { command: ["jdtls"], extensions: [".java"] },
  php: { command: ["intelephense", "--stdio"], extensions: [".php"] },
  ruby: { command: ["solargraph", "stdio"], extensions: [".rb"] },
};
export const FORMATTERS: Record<string, { command: string[]; extensions: string[] }> = {
  prettier: { command: ["prettier", "--write"], extensions: [".ts", ".tsx", ".js", ".jsx", ".json", ".md", ".css", ".html"] },
  biome: { command: ["biome", "format", "--write"], extensions: [".ts", ".tsx", ".js", ".jsx", ".json"] },
  gofmt: { command: ["gofmt", "-w"], extensions: [".go"] },
  rustfmt: { command: ["rustfmt"], extensions: [".rs"] },
  ruff: { command: ["ruff", "format"], extensions: [".py"] },
  black: { command: ["black"], extensions: [".py"] },
};
export async function formatFile(root: string, path: string, config: Config): Promise<void> {
  if (config.formatter === false) return;
  const ext = extname(path);
  const table = typeof config.formatter === "object" ? config.formatter : FORMATTERS;
  for (const fmt of Object.values(table)) {
    if (!fmt.extensions.includes(ext)) continue;
    if (!Bun.which(fmt.command[0])) continue;
    const proc = Bun.spawn([...fmt.command, join(root, path)], { cwd: root, stdout: "ignore", stderr: "ignore" });
    await proc.exited; return;
  }
}
export class LspManager {
  private clients = new Map<string, LspClient>();
  constructor(private root: string, private config: Config) {}
  status(): { name: string; running: boolean; available: boolean }[] {
    return Object.entries(LSP_SERVERS).map(([name, s]) => ({ name, running: this.clients.has(name), available: Boolean(Bun.which(s.command[0])) }));
  }
  async request(op: string, args: Record<string, unknown>): Promise<string> {
    if (this.config.lsp === false) throw new Error("LSP disabled in config");
    const file = String(args.filePath ?? "");
    const ext = extname(file);
    const entry = Object.entries(typeof this.config.lsp === "object" ? this.config.lsp : LSP_SERVERS)
      .find(([, s]) => s.extensions.includes(ext));
    if (!entry) throw new Error(`No LSP server configured for ${ext || "this file"}`);
    const [name, server] = entry;
    if (!Bun.which(server.command[0])) throw new Error(`LSP server not installed: ${server.command[0]} (for ${name}). Install it and retry.`);
    let client = this.clients.get(name);
    if (!client) { client = new LspClient(this.root, server.command); await client.start(); this.clients.set(name, client); }
    return client.request(op, args);
  }
  close(): void { for (const c of this.clients.values()) c.close(); }
}
class LspClient {
  private proc?: ReturnType<typeof Bun.spawn>;
  private nextID = 1; private pending = new Map<number, (v: unknown) => void>();
  private diagnostics = new Map<string, unknown[]>();
  constructor(private root: string, private command: string[]) {}
  async start(): Promise<void> {
    this.proc = Bun.spawn(this.command, { cwd: this.root, stdin: "pipe", stdout: "pipe", stderr: "ignore" });
    const reader = (this.proc.stdout as ReadableStream<Uint8Array>).getReader();
    let buffer = Buffer.alloc(0);
    (async () => {
      for (;;) {
        const { done, value } = await reader.read(); if (done) break;
        buffer = Buffer.concat([buffer, Buffer.from(value)]);
        for (;;) {
          const headerEnd = buffer.indexOf("\r\n\r\n"); if (headerEnd < 0) break;
          const header = buffer.slice(0, headerEnd).toString();
          const len = Number(header.match(/Content-Length: (\d+)/)?.[1] ?? 0);
          if (buffer.length < headerEnd + 4 + len) break;
          const body = buffer.slice(headerEnd + 4, headerEnd + 4 + len).toString();
          buffer = buffer.slice(headerEnd + 4 + len);
          try {
            const msg = JSON.parse(body) as { id?: number; method?: string; params?: { uri: string; diagnostics: unknown[] }; result?: unknown };
            if (msg.method === "textDocument/publishDiagnostics" && msg.params) this.diagnostics.set(msg.params.uri, msg.params.diagnostics);
            if (msg.id !== undefined) { this.pending.get(msg.id)?.(msg.result); this.pending.delete(msg.id); }
          } catch { /* ignore */ }
        }
      }
    })();
    await this.rpc("initialize", { processId: process.pid, rootUri: `file://${this.root}`, capabilities: {} });
    this.notify("initialized", {});
  }
  private send(payload: unknown): void {
    const body = JSON.stringify(payload);
    (this.proc!.stdin as { write: (s: string) => void }).write(`Content-Length: ${Buffer.byteLength(body)}\r\n\r\n${body}`);
  }
  private notify(method: string, params: unknown): void { this.send({ jsonrpc: "2.0", method, params }); }
  private rpc(method: string, params: unknown): Promise<unknown> {
    const id = this.nextID++;
    return new Promise((resolve) => { this.pending.set(id, resolve); this.send({ jsonrpc: "2.0", id, method, params }); setTimeout(() => resolve(undefined), 10000); });
  }
  async request(op: string, args: Record<string, unknown>): Promise<string> {
    const uri = `file://${join(this.root, String(args.filePath ?? ""))}`;
    const position = { line: Number(args.line ?? 1) - 1, character: Number(args.character ?? 1) - 1 };
    const methods: Record<string, [string, unknown]> = {
      definition: ["textDocument/definition", { textDocument: { uri }, position }],
      references: ["textDocument/references", { textDocument: { uri }, position, context: { includeDeclaration: true } }],
      hover: ["textDocument/hover", { textDocument: { uri }, position }],
      symbols: ["workspace/symbol", { query: String(args.query ?? "") }],
    };
    if (op === "diagnostics") {
      this.notify("textDocument/didOpen", { textDocument: { uri, languageId: "plaintext", version: 1, text: await Bun.file(join(this.root, String(args.filePath))).text().catch(() => "") } });
      await new Promise((r) => setTimeout(r, 800));
      return JSON.stringify(this.diagnostics.get(uri) ?? [], null, 2);
    }
    const target = methods[op];
    if (!target) throw new Error(`Unknown LSP operation: ${op}`);
    return JSON.stringify(await this.rpc(target[0], target[1]) ?? null, null, 2);
  }
  close(): void { this.proc?.kill(); }
}
