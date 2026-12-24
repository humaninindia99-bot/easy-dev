import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { join, relative, resolve, sep } from "node:path";
import { evaluate, BUILD_PERMISSIONS } from "../../core/src/permissions.ts";
import { Engine } from "../../core/src/engine.ts";
import { loadProviders } from "../../core/src/providers.ts";
import { loadCommands } from "../../core/src/extensions.ts";
import { setCredential } from "../../core/src/auth.ts";
import { redactConfig } from "../../core/src/doctor.ts";
import { shellArgv } from "../../core/src/tools.ts";

export interface ServerOptions { port?: number; hostname?: string; password?: string; directory: string; web?: boolean }
type Listener = (event: string) => void;

export function openApiSpec(): Record<string, unknown> {
  const paths: Record<string, unknown> = {};
  for (const [path, methods] of Object.entries({
    "/global/health": ["get"], "/health": ["get"],
    "/git/status": ["get"], "/git/diff": ["get"], "/git/branches": ["get"], "/git/commit": ["post"], "/git/push": ["post"],
    "/file/tree": ["get"], "/file/read": ["get"], "/find/grep": ["get"], "/find/glob": ["get"], "/terminal/exec": ["post"], "/session": ["get", "post"], "/session/{id}": ["get", "delete", "patch"], "/session/{id}/abort": ["post"], "/config/provider": ["post"],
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
  const hostname = opts.hostname ?? engine.config.server?.hostname ?? "127.0.0.1";
  // This server can run shell commands and edit files: never expose it on a
  // non-loopback interface without a password (explicit opt-out only).
  if (!password && !["127.0.0.1", "localhost", "::1"].includes(hostname) &&
      process.env.EASYDEV_ALLOW_INSECURE !== "1")
    throw new Error(`Refusing to bind ${hostname} without a password: set EASYDEV_SERVER_PASSWORD (or EASYDEV_ALLOW_INSECURE=1 if you really mean it).`);
  // CORS: the Android app (Capacitor, https://localhost origin) and web clients
  // call this server cross-origin; auth is still enforced below when set.
  const cors = { "access-control-allow-origin": "*", "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
    "access-control-allow-headers": "content-type,authorization" };
  const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", ...cors } });
  type Reply = "once" | "always" | "reject";
  const pendingPermissions = new Map<string, { id: string; sessionID: string; tool: string; target: string; detail?: string; created: number;
    resolve: (r: Reply) => void }>();
  // In-flight prompts per session, so POST /session/:id/abort (and Esc in a
  // client) really cancels the engine/provider/tool, not just broadcasts.
  const activeRuns = new Map<string, AbortController>();
  const abortSession = (sessionID: string): boolean => {
    const controller = activeRuns.get(sessionID);
    // Reject any approval card still open for this session.
    for (const entry of [...pendingPermissions.values()])
      if (entry.sessionID === sessionID) { pendingPermissions.delete(entry.id); entry.resolve("reject"); }
    if (!controller) return false;
    controller.abort();
    broadcast("session.abort", sessionID, {});
    return true;
  };
  const askPermission = (sessionID: string) => (tool: string, target: string, detail?: string): Promise<Reply> => new Promise((resolve) => {
    const id = "perm_" + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);
    const entry = { id, sessionID, tool, target, detail, created: Date.now(), resolve };
    pendingPermissions.set(id, entry);
    broadcast("permission.request", sessionID, { id, tool, target, detail });
    setTimeout(() => { if (pendingPermissions.delete(id)) { broadcast("permission.resolved", sessionID, { id, reply: "reject", timeout: true }); resolve("reject"); } }, 5 * 60_000);
  });
  const webHtml = () => {
    const path = join(import.meta.dir, "../../web/src/index.html");
    return existsSync(path) ? readFileSync(path, "utf8") : "<h1>Easy Dev</h1>";
  };

  const VERSION = "0.1.0";
  // Permission check for direct (non-agent) endpoints: config rules win over
  // build defaults; "ask" prompts connected clients, "deny" always blocks,
  // `auto:true` in the request body skips the prompt (never a deny).
  const checkPerm = async (tool: string, target: string, auto = false): Promise<boolean> => {
    const decision = evaluate({ ...BUILD_PERMISSIONS, ...(engine.config.permission ?? {}) }, tool, target);
    if (decision === "deny") return false;
    if (decision === "allow" || auto) return true;
    return (await askPermission("server")(tool, target)) !== "reject";
  };
  const safePath = (rel: string): string | null => {
    const root = resolve(opts.directory); const abs = resolve(root, rel || ".");
    return abs === root || abs.startsWith(root + sep) ? abs : null;
  };
  const run = async (argv: string[], timeoutMs = 120_000) => {
    const proc = Bun.spawn(argv, { cwd: opts.directory, stdout: "pipe", stderr: "pipe" });
    const timer = setTimeout(() => proc.kill(), timeoutMs);
    const [stdout, stderr, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
    clearTimeout(timer);
    return { stdout, stderr, code };
  };
  const git = (args: string[]) => run(["git", ...args]);

  const server = Bun.serve({
    port: opts.port ?? engine.config.server?.port ?? 4096,
    hostname,
    idleTimeout: 120,
    async fetch(req) {
      const url = new URL(req.url);
      const path = url.pathname;
      if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
      if (password && path !== "/global/health" && path !== "/health") {
        const auth = req.headers.get("authorization") ?? "";
        const ok = auth === `Bearer ${password}` || auth === `Basic ${btoa(`easydev:${password}`)}`;
        if (!ok) return json({ error: "unauthorized" }, 401);
      }
      try {
        if (path === "/" && opts.web) return new Response(webHtml(), { headers: { "content-type": "text/html", ...cors } });
        if (path === "/health") return json({ ok: true, healthy: true, version: VERSION });
        if (path === "/global/health") return json({ ok: true, healthy: true, version: VERSION });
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
        if (path === "/config") return json(redactConfig(engine.config)); // never leak api keys
        if (path === "/config/provider" && req.method === "POST") { const b = await req.json().catch(() => ({})) as { provider?: string; apiKey?: string; key?: string }; const k = b.apiKey ?? b.key; if (!b.provider || !k) return json({ error: "provider and apiKey required" }, 400); setCredential(b.provider, { type: "api", key: k }); return json({ ok: true, provider: b.provider }); }
        if (path === "/command") return json(loadCommands(opts.directory, engine.config));
        if (path === "/stats") return json(engine.store.stats());
        if (path === "/file" || path === "/find/file") {
          const { walk } = await import("../../core/src/tools.ts");
          const query = url.searchParams.get("query") ?? "";
          return json(walk(opts.directory).filter((f) => f.includes(query)).slice(0, 200));
        }

        // ---- files (mobile) ----
        if (path === "/file/tree" && req.method === "GET") {
          const rel = url.searchParams.get("path") ?? ".";
          const abs = safePath(rel); if (!abs) return json({ error: "path outside project root" }, 403);
          if (!existsSync(abs) || !statSync(abs).isDirectory()) return json({ error: `not a directory: ${rel}` }, 404);
          const maxDepth = Math.min(6, Math.max(1, Number(url.searchParams.get("depth") ?? 2) || 2));
          type Node = { name: string; path: string; type: "file" | "directory"; size?: number; children?: Node[] };
          const { isIgnored, gitignorePatterns } = await import("../../core/src/tools.ts");
          const patterns = gitignorePatterns(opts.directory);
          const build = (dir: string, depth: number): Node[] => {
            let names: string[] = []; try { names = readdirSync(dir).sort(); } catch { return []; }
            const out: Node[] = [];
            for (const name of names) {
              const full = join(dir, name); const r = relative(resolve(opts.directory), full).split(sep).join("/");
              if (isIgnored(r, patterns)) continue;
              try {
                const st = statSync(full);
                if (st.isDirectory()) out.push({ name, path: r, type: "directory", ...(depth < maxDepth ? { children: build(full, depth + 1) } : {}) });
                else out.push({ name, path: r, type: "file", size: st.size });
              } catch { /* skip */ }
              if (out.length >= 1000) break;
            }
            return out.sort((a, b) => a.type === b.type ? a.name.localeCompare(b.name) : a.type === "directory" ? -1 : 1);
          };
          return json({ path: rel, entries: build(abs, 1) });
        }
        if (path === "/file/read" && req.method === "GET") {
          const rel = url.searchParams.get("path") ?? "";
          if (!rel) return json({ error: "path required" }, 400);
          const abs = safePath(rel); if (!abs) return json({ error: "path outside project root" }, 403);
          if (!(await checkPerm("read", rel, true))) return json({ error: `permission denied: read ${rel}` }, 403);
          if (!existsSync(abs) || !statSync(abs).isFile()) return json({ error: `file not found: ${rel}` }, 404);
          const size = statSync(abs).size;
          if (size > 1024 * 1024) return json({ error: `file too large (${size} bytes): ${rel}` }, 413);
          const buf = readFileSync(abs);
          if (buf.includes(0)) return json({ error: `binary file: ${rel}` }, 415);
          const lines = buf.toString("utf8").split("\n");
          const offset = Math.max(1, Number(url.searchParams.get("offset") ?? 1) || 1);
          const limit = Math.min(5000, Number(url.searchParams.get("limit") ?? 2000) || 2000);
          return json({ path: rel, size, totalLines: lines.length, offset,
            content: lines.slice(offset - 1, offset - 1 + limit).join("\n") });
        }
        if (path === "/find/glob" && req.method === "GET") {
          const pattern = url.searchParams.get("pattern") ?? "";
          if (!pattern) return json({ error: "pattern required" }, 400);
          const { walk } = await import("../../core/src/tools.ts");
          const re = new RegExp("^" + pattern.split("**/").map((part) =>
            part.split("*").map((x) => x.replace(/[.+^${}()|[\]\\]/g, "\\$&")).join("[^/]*")).join("(?:.*/)?") + "$");
          return json({ pattern, files: walk(opts.directory).filter((f) => re.test(f)).slice(0, 500) });
        }
        if (path === "/find/grep" && req.method === "GET") {
          const pattern = url.searchParams.get("pattern") ?? "";
          if (!pattern) return json({ error: "pattern required" }, 400);
          let re: RegExp; try { re = new RegExp(pattern); } catch (e) { return json({ error: `invalid regex: ${(e as Error).message}` }, 400); }
          const sub = url.searchParams.get("path") ?? ".";
          if (!safePath(sub)) return json({ error: "path outside project root" }, 403);
          const include = url.searchParams.get("include");
          const { walk } = await import("../../core/src/tools.ts");
          const hits: { file: string; line: number; text: string }[] = [];
          for (const f of walk(opts.directory)) {
            if (hits.length >= 200) break;
            if (sub !== "." && f !== sub && !f.startsWith(sub.replace(/\/$/, "") + "/")) continue;
            if (include && !f.endsWith(include.replace(/^\*/, ""))) continue;
            try {
              const text = readFileSync(join(opts.directory, f), "utf8");
              if (text.includes("\0")) continue;
              text.split("\n").forEach((l, i) => { if (hits.length < 200 && re.test(l)) hits.push({ file: f, line: i + 1, text: l.trim().slice(0, 300) }); });
            } catch { /* binary/unreadable */ }
          }
          return json({ pattern, matches: hits });
        }
        // ---- git (mobile) ----
        if (path === "/git/status" && req.method === "GET") {
          const r = await git(["status", "--porcelain=v1", "-b"]);
          if (r.code !== 0) return json({ error: r.stderr.trim() || "not a git repository" }, 400);
          const lines = r.stdout.split("\n").filter(Boolean);
          const head = lines[0]?.startsWith("## ") ? lines.shift()!.slice(3) : "";
          const [branchPart, tracking] = head.split("...");
          const files = lines.map((l) => ({ status: l.slice(0, 2).trim() || "?", index: l[0], worktree: l[1],
            path: l.slice(3).includes(" -> ") ? l.slice(3).split(" -> ")[1] : l.slice(3) }));
          return json({ branch: branchPart?.split(" ")[0] ?? null, upstream: tracking?.split(" ")[0] ?? null,
            clean: files.length === 0, files });
        }
        if (path === "/git/diff" && req.method === "GET") {
          const args = ["diff"]; if (url.searchParams.get("staged") === "1") args.push("--cached");
          const p = url.searchParams.get("path");
          if (p) { if (!safePath(p)) return json({ error: "path outside project root" }, 403); args.push("--", p); }
          const r = await git(args);
          if (r.code !== 0) return json({ error: r.stderr.trim() || "git diff failed" }, 400);
          return json({ diff: r.stdout.slice(0, 200_000), truncated: r.stdout.length > 200_000 });
        }
        if (path === "/git/branches" && req.method === "GET") {
          const r = await git(["branch", "--format=%(refname:short)%09%(HEAD)%09%(upstream:short)"]);
          if (r.code !== 0) return json({ error: r.stderr.trim() || "not a git repository" }, 400);
          const branches = r.stdout.split("\n").filter(Boolean).map((l) => {
            const [name, head, upstream] = l.split("\t");
            return { name, current: head === "*", upstream: upstream || null }; });
          return json({ branches, current: branches.find((b) => b.current)?.name ?? null });
        }
        if (path === "/git/commit" && req.method === "POST") {
          const body = await req.json().catch(() => ({})) as { message?: string; all?: boolean; auto?: boolean };
          if (!body.message?.trim()) return json({ error: "message required" }, 400);
          if (!(await checkPerm("bash", `git commit -m ${body.message}`, body.auto)))
            return json({ error: "permission denied: git commit" }, 403);
          if (body.all) { const add = await git(["add", "-A"]); if (add.code !== 0) return json({ error: add.stderr.trim() }, 400); }
          const r = await git(["commit", "-m", body.message]);
          if (r.code !== 0) return json({ error: (r.stdout + r.stderr).trim() || "git commit failed" }, 400);
          const hash = (await git(["rev-parse", "--short", "HEAD"])).stdout.trim();
          return json({ ok: true, hash, output: r.stdout.trim() });
        }
        if (path === "/git/push" && req.method === "POST") {
          const body = await req.json().catch(() => ({})) as { remote?: string; branch?: string; auto?: boolean };
          const remote = body.remote ?? "origin";
          if (!/^[\w][\w./-]*$/.test(remote) || (body.branch && !/^[\w][\w./-]*$/.test(body.branch)))
            return json({ error: "invalid remote/branch" }, 400);
          if (!(await checkPerm("bash", `git push ${remote}${body.branch ? " " + body.branch : ""}`, body.auto)))
            return json({ error: "permission denied: git push" }, 403);
          // No branch given: push the current branch and set upstream, so a
          // first push from mobile does not die with "no upstream branch".
          const branch = body.branch ?? (await git(["branch", "--show-current"])).stdout.trim();
          if (!branch) return json({ error: "no current branch (detached HEAD); pass branch" }, 400);
          const r = await run(["git", "push", "-u", remote, branch], 300_000);
          if (r.code !== 0) return json({ error: (r.stderr + r.stdout).trim() || "git push failed" }, 400);
          return json({ ok: true, output: (r.stderr + r.stdout).trim() });
        }
        // ---- terminal (mobile): SSE stream by default, ?stream=0 for JSON ----
        if (path === "/terminal/exec" && req.method === "POST") {
          const body = await req.json().catch(() => ({})) as { command?: string; timeout?: number; auto?: boolean };
          if (!body.command?.trim()) return json({ error: "command required" }, 400);
          if (!(await checkPerm("bash", body.command, body.auto)))
            return json({ error: `permission denied: ${body.command}` }, 403);
          const timeoutMs = Math.min(600_000, Math.max(1000, body.timeout ?? 120_000));
          if (url.searchParams.get("stream") === "0") {
            const r = await run(shellArgv(body.command), timeoutMs);
            return json({ code: r.code, stdout: r.stdout.slice(0, 200_000), stderr: r.stderr.slice(0, 200_000) });
          }
          const proc = Bun.spawn(shellArgv(body.command), { cwd: opts.directory, stdout: "pipe", stderr: "pipe" });
          const timer = setTimeout(() => proc.kill(), timeoutMs);
          const enc = new TextEncoder();
          const stream = new ReadableStream({
            async start(controller) {
              const send = (event: string, data: unknown) => { try { controller.enqueue(enc.encode(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`)); } catch { /* closed */ } };
              const pump = async (src: ReadableStream<Uint8Array>, event: string) => {
                const reader = src.getReader(); const dec = new TextDecoder();
                for (;;) { const { done, value } = await reader.read(); if (done) break;
                  send(event, { text: dec.decode(value, { stream: true }) }); }
              };
              try {
                await Promise.all([pump(proc.stdout, "stdout"), pump(proc.stderr, "stderr")]);
                send("exit", { code: await proc.exited });
              } catch (e) { send("error", { message: (e as Error).message }); }
              clearTimeout(timer); try { controller.close(); } catch { /* closed */ }
            },
            cancel() { clearTimeout(timer); proc.kill(); },
          });
          return new Response(stream, { headers: { "content-type": "text/event-stream", "cache-control": "no-cache", ...cors } });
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
          if (!sub && (req.method === "PATCH" || req.method === "PUT")) { const b = await req.json().catch(() => ({})) as { title?: string }; if (b.title) engine.store.updateSession(id, { title: b.title }); return json(engine.store.getSession(id)); }
          if (sub === "abort") { const aborted = abortSession(id); return json({ ok: true, aborted }); }
          if (sub === "message" && req.method === "GET") return json(engine.store.messages(id));
          if (sub === "message" && req.method === "POST") {
            const body = await req.json() as { text?: string; parts?: { type: string; text?: string }[]; agent?: string; model?: string; auto?: boolean };
            const text = body.text ?? (body.parts ?? []).filter((p) => p.type === "text").map((p) => p.text).join("\n");
            if (!text) return json({ error: "text required" }, 400);
            const controller = new AbortController();
            activeRuns.set(id, controller);
            try {
              const result = await engine.prompt(id, text, { agent: body.agent, model: body.model, auto: body.auto ?? true,
                ask: askPermission(id), signal: controller.signal,
                onEvent: (e) => broadcast(e.type, e.sessionID, e.data) });
              return json({ content: result.content, session: result.session });
            } catch (e) {
              if (controller.signal.aborted) return json({ content: "", aborted: true, session: engine.store.getSession(id) });
              throw e;
            } finally { if (activeRuns.get(id) === controller) activeRuns.delete(id); }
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
          if (rpc.method === "session/cancel") return reply({ cancelled: abortSession(String(rpc.params?.sessionId)) });
          if (rpc.method === "session/prompt") {
            const parts = (rpc.params?.prompt as { type: string; text?: string }[]) ?? [];
            const sid = String(rpc.params?.sessionId);
            const controller = new AbortController();
            activeRuns.set(sid, controller);
            try {
              const result = await engine.prompt(sid, parts.map((p) => p.text ?? "").join("\n"), { auto: true, signal: controller.signal });
              return reply({ stopReason: "end_turn", content: result.content });
            } catch (e) {
              if (controller.signal.aborted) return reply({ stopReason: "cancelled", content: "" });
              throw e;
            } finally { if (activeRuns.get(sid) === controller) activeRuns.delete(sid); }
          }
          return json({ jsonrpc: "2.0", id: rpc.id, error: { code: -32601, message: `method not found: ${rpc.method}` } });
        }
        return json({ error: `not found: ${path}` }, 404);
      } catch (e) { return json({ error: (e as Error).message }, 500); }
    },
  });
  return { url: `http://${server.hostname}:${server.port}`, stop: () => { server.stop(); engine.close(); }, engine };
}
