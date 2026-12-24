import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";
import { z } from "zod";
import type { PermissionGate } from "./permissions.ts";

export interface ToolDef {
  name: string; description: string; schema: z.ZodType;
  execute: (args: Record<string, unknown>, ctx: ToolContext) => Promise<string>;
}
export interface ToolContext {
  root: string; gate: PermissionGate; sessionID: string;
  askQuestion?: (q: string, options: string[]) => Promise<string>;
  runTask?: (agent: string, prompt: string) => Promise<string>;
  loadSkill?: (name: string) => Promise<string>;
  lsp?: (op: string, args: Record<string, unknown>) => Promise<string>;
  todos: { content: string; status: string; priority: string }[];
  onEvent?: (type: string, data: unknown) => void;
  signal?: AbortSignal;
}
export const MAX_OUTPUT = 30000;
export function truncate(text: string, max = MAX_OUTPUT): string {
  return text.length <= max ? text : text.slice(0, max) + `\n… [truncated ${text.length - max} chars]`;
}
export function gitignorePatterns(root: string): string[] {
  const out = ["node_modules", ".git", "dist", ".easydev"];
  try { out.push(...readFileSync(join(root, ".gitignore"), "utf8").split("\n").map((l) => l.trim()).filter((l) => l && !l.startsWith("#") && !l.startsWith("!"))); } catch { /* none */ }
  return out;
}
export function isIgnored(rel: string, patterns: string[]): boolean {
  return patterns.some((p) => {
    const clean = p.replace(/^\//, "").replace(/\/$/, "");
    return rel === clean || rel.startsWith(clean + "/") || rel.split("/").includes(clean) ||
      (clean.includes("*") && new RegExp("^" + clean.split("*").join(".*") + "$").test(rel));
  });
}
export function walk(root: string, dir = root, depth = 0, out: string[] = []): string[] {
  if (depth > 12 || out.length > 20000) return out;
  const patterns = gitignorePatterns(root);
  let entries: string[] = [];
  try { entries = readdirSync(dir); } catch { return out; }
  for (const name of entries) {
    const full = join(dir, name); const rel = relative(root, full).split(sep).join("/");
    if (isIgnored(rel, patterns)) continue;
    try {
      if (statSync(full).isDirectory()) walk(root, full, depth + 1, out);
      else out.push(rel);
    } catch { /* skip */ }
  }
  return out;
}
function globToRegExp(glob: string): RegExp {
  let re = "";
  for (let i = 0; i < glob.length; i++) {
    if (glob.startsWith("**/", i)) { re += "(?:.*/)?"; i += 2; }
    else if (glob.startsWith("**", i)) { re += ".*"; i += 1; }
    else if (glob[i] === "*") re += "[^/]*";
    else if (glob[i] === "?") re += "[^/]";
    else re += glob[i].replace(/[.+^${}()|[\]\\]/g, "\\$&");
  }
  return new RegExp("^" + re + "$");
}
async function guard(ctx: ToolContext, tool: string, target: string, pathArg?: string, detail?: string): Promise<void> {
  if (ctx.signal?.aborted) throw new Error("Interrupted");
  const res = await ctx.gate.check(tool, target, pathArg, detail);
  if (!res.ok) throw new Error(res.reason);
}
/** Shell argv for a command string: bash on POSIX, cmd.exe on Windows. */
export function shellArgv(command: string, platform: string = process.platform): string[] {
  return platform === "win32" ? ["cmd", "/c", command] : ["bash", "-lc", command];
}
const MAX_DIFF_LINES = 60;
/** Unified-diff-ish preview shown on the approval card before an edit runs. */
export function diffPreview(path: string, before: string | null, after: string): string {
  const oldLines = before === null ? [] : before.split("\n");
  const newLines = after.split("\n");
  const out = [`--- ${before === null ? "/dev/null" : "a/" + path}`, `+++ b/${path}`];
  // Common prefix/suffix trim keeps the preview to the changed hunk.
  let start = 0;
  while (start < oldLines.length && start < newLines.length && oldLines[start] === newLines[start]) start++;
  let endOld = oldLines.length, endNew = newLines.length;
  while (endOld > start && endNew > start && oldLines[endOld - 1] === newLines[endNew - 1]) { endOld--; endNew--; }
  const ctxFrom = Math.max(0, start - 2);
  for (let i = ctxFrom; i < start; i++) out.push(" " + oldLines[i]);
  for (let i = start; i < endOld; i++) out.push("-" + oldLines[i]);
  for (let i = start; i < endNew; i++) out.push("+" + newLines[i]);
  for (let i = endOld; i < Math.min(oldLines.length, endOld + 2); i++) out.push(" " + oldLines[i]);
  if (out.length > MAX_DIFF_LINES + 2) return [...out.slice(0, MAX_DIFF_LINES + 2), `… diff truncated (${out.length - MAX_DIFF_LINES - 2} more lines)`].join("\n");
  return out.join("\n");
}
const s = z.string();

export function builtinTools(): ToolDef[] {
  return [
    { name: "bash", description: "Run a shell command in the project root. Supports timeout (ms).", schema: z.object({ command: s, timeout: z.number().optional(), workdir: s.optional() }),
      async execute(args, ctx) {
        const command = String(args.command);
        await guard(ctx, "bash", command);
        const proc = Bun.spawn(shellArgv(command), { cwd: args.workdir ? resolve(ctx.root, String(args.workdir)) : ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        const timeout = Number(args.timeout ?? 120000);
        const timer = setTimeout(() => proc.kill(), timeout);
        const [out, err, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
        clearTimeout(timer);
        return truncate(`exit ${code}\n${out}${err ? "\n[stderr]\n" + err : ""}`);
      } },
    { name: "read", description: "Read a file (optional offset/limit lines). Binary and >1MB files are rejected safely.", schema: z.object({ filePath: s, offset: z.number().optional(), limit: z.number().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath); await guard(ctx, "read", path, path);
        const full = resolve(ctx.root, path);
        if (!existsSync(full)) throw new Error(`File not found: ${path}. Use glob/list to find files.`);
        const st = statSync(full);
        if (st.isDirectory()) return readdirSync(full).join("\n");
        if (st.size > 1024 * 1024) throw new Error(`File too large (${st.size} bytes): ${path}. Read a range with offset/limit via bash sed, or grep it.`);
        const buf = readFileSync(full);
        if (buf.includes(0)) throw new Error(`Binary file: ${path}`);
        const lines = buf.toString("utf8").split("\n");
        const offset = Number(args.offset ?? 1) - 1, limit = Number(args.limit ?? 2000);
        return truncate(lines.slice(offset, offset + limit).map((l, i) => `${offset + i + 1}: ${l}`).join("\n"));
      } },
    { name: "write", description: "Write a whole file (creates parent dirs).", schema: z.object({ filePath: s, content: s }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve(ctx.root, path);
        const before = existsSync(full) && statSync(full).isFile() ? readFileSync(full, "utf8") : null;
        await guard(ctx, "edit", path, path, diffPreview(path, before, String(args.content)));
        mkdirSync(dirname(full), { recursive: true });
        writeFileSync(full, String(args.content));
        ctx.onEvent?.("file.edited", { path });
        return `Wrote ${path} (${String(args.content).length} chars)`;
      } },
    { name: "edit", description: "Exact string replacement in a file. oldString must be unique unless replaceAll.", schema: z.object({ filePath: s, oldString: s, newString: s, replaceAll: z.boolean().optional() }),
      async execute(args, ctx) {
        const path = String(args.filePath);
        const full = resolve(ctx.root, path);
        const text = readFileSync(full, "utf8");
        const oldS = String(args.oldString), newS = String(args.newString);
        const count = text.split(oldS).length - 1;
        if (count === 0) throw new Error(`oldString not found in ${path}. Read the file first and copy exact text.`);
        if (count > 1 && !args.replaceAll) throw new Error(`oldString occurs ${count} times in ${path}; add context or set replaceAll.`);
        const next = args.replaceAll ? text.split(oldS).join(newS) : text.replace(oldS, newS);
        await guard(ctx, "edit", path, path, diffPreview(path, text, next));
        writeFileSync(full, next);
        ctx.onEvent?.("file.edited", { path });
        return `Edited ${path}\n--- diff ---\n-${oldS.slice(0, 500)}\n+${newS.slice(0, 500)}`;
      } },
    { name: "multiedit", description: "Apply several exact edits across files atomically-ish.", schema: z.object({ edits: z.array(z.object({ filePath: s, oldString: s, newString: s })) }),
      async execute(args, ctx) {
        const edits = args.edits as { filePath: string; oldString: string; newString: string }[];
        const results: string[] = [];
        for (const e of edits) results.push(await builtinTools().find((t) => t.name === "edit")!.execute(e as unknown as Record<string, unknown>, ctx));
        return results.join("\n");
      } },
    { name: "patch", description: "Apply a unified diff patch via git apply.", schema: z.object({ patchText: s }),
      async execute(args, ctx) {
        await guard(ctx, "edit", "patch", undefined, String(args.patchText).slice(0, 4000));
        const proc = Bun.spawn(["git", "apply", "--whitespace=nowarn", "-"], { cwd: ctx.root, stdin: "pipe", stdout: "pipe", stderr: "pipe", signal: ctx.signal });
        proc.stdin.write(String(args.patchText)); await proc.stdin.end();
        const err = await new Response(proc.stderr).text(); const code = await proc.exited;
        if (code !== 0) throw new Error(`git apply failed: ${err}`);
        return "Patch applied";
      } },
    { name: "glob", description: "Find files by glob pattern, respecting .gitignore.", schema: z.object({ pattern: s, path: s.optional() }),
      async execute(args, ctx) {
        const re = globToRegExp(String(args.pattern));
        const files = walk(ctx.root).filter((f) => re.test(f));
        return truncate(files.slice(0, 500).join("\n") || "No matches");
      } },
    { name: "grep", description: "Search file contents by regex (ripgrep if available).", schema: z.object({ pattern: s, path: s.optional(), include: s.optional() }),
      async execute(args, ctx) {
        const pattern = String(args.pattern);
        const rg = Bun.which("rg");
        if (rg) {
          const proc = Bun.spawn([rg, "-n", "--max-count", "5", pattern, args.path ? String(args.path) : "."], { cwd: ctx.root, stdout: "pipe", stderr: "pipe", signal: ctx.signal });
          const out = await new Response(proc.stdout).text(); await proc.exited;
          return truncate(out || "No matches");
        }
        const re = new RegExp(pattern); const hits: string[] = [];
        for (const f of walk(ctx.root)) {
          if (hits.length > 200) break;
          try { readFileSync(join(ctx.root, f), "utf8").split("\n").forEach((l, i) => { if (re.test(l)) hits.push(`${f}:${i + 1}: ${l.trim()}`); }); } catch { /* binary */ }
        }
        return truncate(hits.join("\n") || "No matches");
      } },
    { name: "list", description: "List a directory tree (gitignore-aware).", schema: z.object({ path: s.optional() }),
      async execute(args, ctx) {
        const dir = resolve(ctx.root, String(args.path ?? "."));
        return truncate(walk(ctx.root, dir).slice(0, 500).join("\n") || "(empty)");
      } },
    { name: "webfetch", description: "Fetch a URL as text/markdown.", schema: z.object({ url: s, format: z.enum(["text", "markdown", "html"]).optional() }),
      async execute(args, ctx) {
        const url = String(args.url); await guard(ctx, "webfetch", url);
        const res = await fetch(url, { headers: { "user-agent": "easydev/0.1" }, signal: ctx.signal });
        if (!res.ok) throw new Error(`HTTP ${res.status} fetching ${url}`);
        let text = await res.text();
        if (args.format !== "html") text = text.replace(/<script[\s\S]*?<\/script>/gi, "").replace(/<style[\s\S]*?<\/style>/gi, "").replace(/<[^>]+>/g, " ").replace(/\s+/g, " ");
        return truncate(text);
      } },
    { name: "websearch", description: "Search the web (DuckDuckGo HTML endpoint, no key needed).", schema: z.object({ query: s }),
      async execute(args, ctx) {
        await guard(ctx, "websearch", String(args.query));
        const res = await fetch(`https://html.duckduckgo.com/html/?q=${encodeURIComponent(String(args.query))}`, { headers: { "user-agent": "Mozilla/5.0" }, signal: ctx.signal });
        const html = await res.text();
        const results = [...html.matchAll(/class="result__a" href="([^"]+)"[^>]*>([^<]+)</g)].slice(0, 8)
          .map((mm) => `- ${mm[2]}\n  ${decodeURIComponent(mm[1].split("uddg=")[1] ?? mm[1])}`);
        return results.join("\n") || "No results";
      } },
    { name: "todowrite", description: "Replace the session todo list.", schema: z.object({ todos: z.array(z.object({ content: s, status: z.enum(["pending", "in_progress", "completed", "cancelled"]), priority: z.enum(["high", "medium", "low"]).optional() })) }),
      async execute(args, ctx) {
        ctx.todos.length = 0;
        for (const t of args.todos as { content: string; status: string; priority?: string }[]) ctx.todos.push({ content: t.content, status: t.status, priority: t.priority ?? "medium" });
        ctx.onEvent?.("todo.updated", ctx.todos);
        return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join("\n");
      } },
    { name: "todoread", description: "Read the session todo list.", schema: z.object({}),
      async execute(_a, ctx) { return ctx.todos.map((t) => `[${t.status}] ${t.content}`).join("\n") || "(no todos)"; } },
    { name: "task", description: "Delegate to a subagent (general/explore/custom) in a child session.", schema: z.object({ description: s, prompt: s, subagent_type: s.optional() }),
      async execute(args, ctx) {
        if (!ctx.runTask) throw new Error("Subagents unavailable in this context");
        return truncate(await ctx.runTask(String(args.subagent_type ?? "general"), String(args.prompt)));
      } },
    { name: "lsp", description: "Language server: diagnostics|definition|references|hover|symbols.", schema: z.object({ operation: s, filePath: s.optional(), line: z.number().optional(), character: z.number().optional(), query: s.optional() }),
      async execute(args, ctx) {
        if (!ctx.lsp) throw new Error("No LSP server available for this project (install typescript-language-server / pyright / gopls / rust-analyzer)");
        return truncate(await ctx.lsp(String(args.operation), args));
      } },
    { name: "skill", description: "Load a SKILL.md skill by name.", schema: z.object({ name: s }),
      async execute(args, ctx) {
        if (!ctx.loadSkill) throw new Error("Skills unavailable");
        return truncate(await ctx.loadSkill(String(args.name)));
      } },
    { name: "question", description: "Ask the user a multiple-choice question.", schema: z.object({ question: s, options: z.array(s) }),
      async execute(args, ctx) {
        if (!ctx.askQuestion) return `Question (no interactive user): ${args.question} Options: ${(args.options as string[]).join(", ")}`;
        return ctx.askQuestion(String(args.question), args.options as string[]);
      } },
  ];
}
export function toolJsonSchema(t: ToolDef): Record<string, unknown> {
  // minimal JSON-schema rendering from zod for provider tool definitions
  const shape = (t.schema as unknown as { shape?: Record<string, z.ZodType> }).shape ?? {};
  const properties: Record<string, unknown> = {}; const required: string[] = [];
  for (const [k, v] of Object.entries(shape)) {
    const def = (v as unknown as { def?: { type?: string; innerType?: { def?: { type?: string } } } }).def;
    const type = def?.type === "optional" ? def?.innerType?.def?.type : def?.type;
    properties[k] = { type: type === "array" ? "array" : type === "number" ? "number" : type === "boolean" ? "boolean" : type === "object" ? "object" : "string" };
    if (def?.type !== "optional") required.push(k);
  }
  return { type: "object", properties, required };
}
