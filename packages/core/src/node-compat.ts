// Node compatibility shim: lets the bundled CLI run on Node (Termux/Android,
// where the Bun binary cannot execute: "unexpected e_type: 2").
// No-op under Bun itself.
import { spawn as nodeSpawn } from "node:child_process";
import { createServer } from "node:http";
import { readFile, writeFile } from "node:fs/promises";
import { accessSync, constants } from "node:fs";
import { delimiter, join } from "node:path";
import { Readable } from "node:stream";

const g = globalThis as Record<string, unknown>;
if (!g.Bun) {
  const toWeb = (s: NodeJS.ReadableStream | null) =>
    s ? (Readable.toWeb(s as Readable) as unknown as ReadableStream<Uint8Array>) : new ReadableStream<Uint8Array>({ start: (c) => c.close() });
  g.Bun = {
    spawn(argv: string[], opts: Record<string, unknown> = {}) {
      const child = nodeSpawn(argv[0], argv.slice(1), {
        cwd: opts.cwd as string | undefined,
        env: (opts.env as NodeJS.ProcessEnv) ?? process.env,
        stdio: [opts.stdin === "inherit" ? "inherit" : "pipe",
                opts.stdout === "inherit" ? "inherit" : opts.stdout === "ignore" ? "ignore" : "pipe",
                opts.stderr === "inherit" ? "inherit" : opts.stderr === "ignore" ? "ignore" : "pipe"],
      });
      const exited = new Promise<number>((res) => {
        child.on("error", () => res(127));
        child.on("close", (code) => res(code ?? 1));
      });
      const signal = opts.signal as AbortSignal | undefined;
      if (signal) signal.addEventListener("abort", () => child.kill(), { once: true });
      return {
        pid: child.pid, exited, kill: () => child.kill(),
        stdout: toWeb(child.stdout), stderr: toWeb(child.stderr),
        stdin: { write: (s: string) => { child.stdin?.write(s); }, end: async () => { child.stdin?.end(); } },
      };
    },
    which(cmd: string): string | null {
      if (cmd.includes("/")) { try { accessSync(cmd, constants.X_OK); return cmd; } catch { return null; } }
      for (const dir of (process.env.PATH ?? "").split(delimiter)) {
        const p = join(dir, cmd);
        try { accessSync(p, constants.X_OK); return p; } catch { /* next */ }
      }
      return null;
    },
    file: (path: string) => ({ text: () => readFile(path, "utf8") }),
    write: (path: string, data: string) => writeFile(path, data),
    serve(opts: { port?: number; hostname?: string; fetch: (req: Request) => Promise<Response> }) {
      const srv = createServer(async (req, res) => {
        try {
          const chunks: Buffer[] = [];
          for await (const c of req) chunks.push(c as Buffer);
          const body = Buffer.concat(chunks);
          const request = new Request(`http://${req.headers.host ?? "127.0.0.1"}${req.url}`, {
            method: req.method, headers: req.headers as HeadersInit,
            body: ["GET", "HEAD"].includes(req.method ?? "GET") || !body.length ? undefined : body,
          });
          const response = await opts.fetch(request);
          res.writeHead(response.status, Object.fromEntries(response.headers.entries()));
          if (response.body) for await (const c of response.body as AsyncIterable<Uint8Array>) res.write(c);
          res.end();
        } catch (e) { res.writeHead(500); res.end(String(e)); }
      });
      srv.listen(opts.port ?? 4096, opts.hostname ?? "127.0.0.1");
      return { port: opts.port ?? 4096, hostname: opts.hostname ?? "127.0.0.1", stop: () => srv.close() };
    },
  };
}
export {};
