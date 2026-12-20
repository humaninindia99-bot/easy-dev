import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { Engine } from "../../core/src/engine.ts";
import { loadProviders } from "../../core/src/providers.ts";
import { loadCommands } from "../../core/src/extensions.ts";

export interface ServerOptions { port?: number; hostname?: string; password?: string; directory: string; web?: boolean }
type Listener = (event: string) => void;

export function openApiSpec(): Record<string, unknown> {
  const paths: Record<string, unknown> = {};
  for (const [path, methods] of Object.entries({
    "/global/health": ["get"], "/session": ["get", "post"], "/session/{id}": ["get", "delete"],
    "/session/{id}/message": ["get", "post"], "/session/{id}/fork": ["post"], "/session/{id}/share": ["post", "delete"],
    "/session/{id}/compact": ["post"], "/session/{id}/export": ["get"],
    "/agent": ["get"], "/provider": ["get"], "/config": ["get"], "/command": ["get"],
    "/file": ["get"], "/find/file": ["get"], "/permission": ["get"], "/permission/{id}": ["post"], "/session/{id}/diff": ["get"], "/event": ["get"], "/stats": ["get"],
  })) paths[path] = Object.fromEntries(methods.map((m) => [m.replace("/", ""), { summary: `${m.toUpperCase()} ${path}`, responses: { 200: { description: "OK" } } }]));
  return { openapi: "3.1.0", info: { title: "Easy Dev Server", version: "0.1.0" }, paths };
}

export async function startServer(opts: ServerOptions): Promise<{ url: string; stop: () => void; engine: Engine }> {
  const engine = new Engine(opts.directory);
  await engine.init();
  const listeners = new Set<Listener>();
  const broadcast = (type: string, sessionID: string, data: unknown) => {
    const line = `event: ${type}\ndata: ${JSON.stringify({ type, sessionID, data })}\n\n`;
    for (const l of listeners) l(line);
  };
  const password = opts.password ?? engine.config.server?.password ?? process.env.EASYDEV_SERVER_PASSWORD;
  // CORS: the Android app (Capacitor, https://localhost origin) and web clients
  // call this server cross-origin; auth is still enforced below when set.
  const cors = { "access-control-allow-origin": "*", "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
    "access-control-allow-headers": "content-type,authorization" };
  const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json", ...cors } });
  type Reply = "once" | "always" | "reject";
  const pendingPermissions = new Map<string, { id: string; sessionID: string; tool: string; target: string; created: number;
    resolve: (r: Reply) => void }>();
  const askPermission = (sessionID: string) => (tool: string, target: string): Promise<Reply> => new Promise((resolve) => {
    const id = "perm_" + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
    const entry = { id, sessionID, tool, target, created: Date.now(), resolve };
    pendingPermissions.set(id, entry);
    broadcast("permission.request", sessionID, { id, tool, target });
    setTimeout(() => { if (pendingPermissions.delete(id)) { broadcast("permission.resolved", sessionID, { id, reply: "reject", timeout: true }); resolve("reject"); } }, 5 * 60_000);
  });
  const webHtml = () => {
    const path = join(import.meta.dir, "../../web/src/index.html");
    return existsSync(path) ? readFileSync(path, "utf8") : "<h1>Easy Dev</h1>";
  };

  const server = Bun.serve({
    port: opts.port ?? engine.config.server?.port ?? 4096,
    hostname: opts.hostname ?? engine.config.server?.hostname ?? "127.0.0.1",
    idleTimeout: 120,
    async fetch(req) {
      const url = new URL(req.url);
      const path = url.pathname;
      if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
      if (password && path !== "/global/health") {
        const auth = req.headers.get("authorization") ?? "";
        const ok = auth === `Bearer ${password}` || auth === `Basic ${btoa(`easydev:${password}`)}`;
        if (!ok) return json({ error: "unauthorized" }, 401);
      }
      try {
        if (path === "/" && opts.web) return new Response(webHtml(), { headers: { "content-type": "text/html", ...cors } });
        if (path === "/global/health") return json({ healthy: true, version: "0.1.0" });
        if (path === "/doc") return json(openApiSpec());
        if (path === "/event") {
          let listener: Listener;
          const stream = new ReadableStream({
            start(controller) {
              listener = (line) => { try { controller.enqueue(new TextEncoder().encode(line)); } catch { /* closed */ } };
              listeners.add(listener);
              controller.enqueue(new TextEncoder().encode(`event: server.connected\ndata: {}\n\n`));
            },
            cancel() { listeners.delete(listener); },
          });
          return new Response(stream, { headers: { "content-type": "text/event-stream", "cache-control": "no-cache", ...cors } });
        }
        if (path === "/agent") return json(engine.agents);
        if (path === "/provider") return json(loadProviders().filter((p) => !(engine.config.disabled_providers ?? []).includes(p.id)));
        if (path === "/config") return json(engine.config);
        if (path === "/command") return json(loadCommands(opts.directory, engine.config));
        if (path === "/stats") return json(engine.store.stats());
        if (path === "/file" || path === "/find/file") {
          const { walk } = await import("../../core/src/tools.ts");
          const query = url.searchParams.get("query") ?? "";
          return json(walk(opts.directory).filter((f) => f.includes(query)).slice(0, 200));
        }
        if (path === "/session" && req.method === "GET") return json(engine.store.listSessions(opts.directory));
        if (path === "/session" && req.method === "POST") {
          const body = await req.json().catch(() => ({})) as { agent?: string; model?: string; title?: string };
          const session = engine.store.createSession(opts.directory, body.agent ?? "build", body.model);
          if (body.title) engine.store.updateSession(session.id, { title: body.title });
          return json(engine.store.getSession(session.id), 201);
        }
        const shareMatch = path.match(/^\/share\/([\w-]+)$/);
        if (shareMatch) {
          const session = engine.store.sharedSession(shareMatch[1]);
          if (!session) return json({ error: "share not found" }, 404);
          return json({ session, messages: engine.store.messages(session.id) });
        }
        const m = path.match(/^\/session\/([\w-]+)(\/(\w+))?$/);
        if (m) {
          const id = m[1], sub = m[3];
          const session = engine.store.getSession(id);
          if (!session) return json({ error: "session not found" }, 404);
          if (!sub && req.method === "GET") return json(session);
          if (!sub && req.method === "DELETE") { engine.store.deleteSession(id); return json({ deleted: true }); }
          if (sub === "message" && req.method === "GET") return json(engine.store.messages(id));
          if (sub === "message" && req.method === "POST") {
            const body = await req.json() as { text?: string; parts?: { type: string; text?: string }[]; agent?: string; model?: string; auto?: boolean };
            const text = body.text ?? (body.parts ?? []).filter((p) => p.type === "text").map((p) => p.text).join("\n");
            if (!text) return json({ error: "text required" }, 400);
            const result = await engine.prompt(id, text, { agent: body.agent, model: body.model, auto: body.auto ?? true,
              ask: askPermission(id),
              onEvent: (e) => broadcast(e.type, e.sessionID, e.data) });
            return json({ content: result.content, session: result.session });
          }
          if (sub === "fork") { const body = await req.json().catch(() => ({})) as { messageID?: string }; return json(engine.store.fork(id, body.messageID)); }
          if (sub === "share" && req.method === "POST") return json({ shareID: engine.store.share(id), url: `/share/${engine.store.getSession(id)?.shareID}` });
          if (sub === "share" && req.method === "DELETE") { engine.store.unshare(id); return json({ unshared: true }); }
          if (sub === "compact") return json({ sessionID: await engine.compact(id) });
          if (sub === "export") return new Response(engine.store.exportSession(id, url.searchParams.get("format") === "markdown" ? "markdown" : "json"), { headers: cors });
          if (sub === "undo") return json({ ok: await engine.snapshots.undo() });
          if (sub === "redo") return json({ ok: await engine.snapshots.redo() });
          if (sub === "diff") return json({ diff: await engine.snapshots.diff() });
        }
        if (path === "/permission" && req.method === "GET")
          return json([...pendingPermissions.values()].map(({ resolve: _r, ...rest }) => rest));
        const permMatch = path.match(/^\/permission\/([\w-]+)$/);
        if (permMatch && req.method === "POST") {
          const body = await req.json().catch(() => ({})) as { reply?: string };
          const reply: Reply = body.reply === "once" || body.reply === "always" ? body.reply : "reject";
          const entry = pendingPermissions.get(permMatch[1]);
          if (!entry) return json({ error: "permission request not found (already answered or timed out)" }, 404);
          pendingPermissions.delete(entry.id);
          broadcast("permission.resolved", entry.sessionID, { id: entry.id, reply });
          entry.resolve(reply);
          return json({ ok: true, id: entry.id, reply });
        }
        if (path === "/acp" && req.method === "POST") {
          // Agent Client Protocol (JSON-RPC subset): initialize, session/new, session/prompt
          const rpc = await req.json() as { id: number; method: string; params?: Record<string, unknown> };
          const reply = (result: unknown) => json({ jsonrpc: "2.0", id: rpc.id, result });
          if (rpc.method === "initialize") return reply({ protocolVersion: 1, agentCapabilities: { loadSession: true }, agentInfo: { name: "easydev", version: "0.1.0" } });
          if (rpc.method === "session/new") { const s = engine.store.createSession(opts.directory); return reply({ sessionId: s.id }); }
          if (rpc.method === "session/prompt") {
            const parts = (rpc.params?.prompt as { type: string; text?: string }[]) ?? [];
            const result = await engine.prompt(String(rpc.params?.sessionId), parts.map((p) => p.text ?? "").join("\n"), { auto: true });
            return reply({ stopReason: "end_turn", content: result.content });
          }
          return json({ jsonrpc: "2.0", id: rpc.id, error: { code: -32601, message: `method not found: ${rpc.method}` } });
        }
        return json({ error: `not found: ${path}` }, 404);
      } catch (e) { return json({ error: (e as Error).message }, 500); }
    },
  });
  return { url: `http://${server.hostname}:${server.port}`, stop: () => { server.stop(); engine.close(); }, engine };
}
