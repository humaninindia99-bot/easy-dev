#!/usr/bin/env bun
import "./node-compat.ts";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { loadAuth, removeCredential, setCredential } from "./auth.ts";
import { configDir, loadConfig } from "./config.ts";
import { Engine } from "./engine.ts";
import { formatSlashCatalog, SLASH_COMMANDS_CATALOG } from "./catalog.ts";
import { collectDoctorReport, effectivePermissions, formatDoctorReport, redactConfig } from "./doctor.ts";
import { discoverSkills, expandCommand, loadCommands } from "./extensions.ts";
import { Snapshots } from "./snapshot.ts";
import { builtinTools } from "./tools.ts";
import { loadProviders, refreshRegistry } from "./providers.ts";
import { Store } from "./session.ts";

export const VERSION = "0.1.0";
const args = process.argv.slice(2);
function flag(name: string): string | undefined {
  const i = args.indexOf(`--${name}`);
  if (i >= 0) return args[i + 1] && !args[i + 1].startsWith("--") ? args[i + 1] : "true";
  const eq = args.find((a) => a.startsWith(`--${name}=`));
  return eq?.split("=")[1];
}
const has = (name: string) => args.includes(`--${name}`);
async function askLine(question: string): Promise<string> {
  process.stdout.write(question);
  for await (const line of console) return line.trim();
  return "";
}
/** Read a secret without echoing it (TTY raw mode); falls back to askLine. */
async function askSecret(question: string): Promise<string> {
  const stdin = process.stdin;
  if (!stdin.isTTY || typeof stdin.setRawMode !== "function") return askLine(question);
  process.stdout.write(question);
  return new Promise((resolve) => {
    let value = "";
    stdin.setRawMode(true); stdin.resume();
    const onData = (data: Buffer) => {
      for (const ch of data.toString("utf8")) {
        if (ch === "\r" || ch === "\n") {
          stdin.setRawMode(false); stdin.off("data", onData); stdin.pause();
          process.stdout.write("\n"); resolve(value.trim()); return;
        }
        if (ch === "\x03") { stdin.setRawMode(false); process.stdout.write("\n"); process.exit(130); }
        if (ch === "\x7f" || ch === "\b") value = value.slice(0, -1);
        else if (ch >= " ") value += ch;
      }
    };
    stdin.on("data", onData);
  });
}
const colorOn = () => !("NO_COLOR" in process.env) && process.env.TERM !== "dumb" && Boolean(process.stderr.isTTY);
/** Print a diff preview for an approval prompt (green/red unless NO_COLOR). */
function printDiff(detail: string): void {
  const width = Math.max(40, Math.min(process.stderr.columns || 80, 200));
  for (const line of detail.split("\n").slice(0, 80)) {
    const shown = line.length > width ? line.slice(0, width - 1) + "…" : line;
    if (!colorOn()) { process.stderr.write(shown + "\n"); continue; }
    const code = /^\+(?!\+\+)/.test(line) ? "\x1b[32m" : /^-(?!--)/.test(line) ? "\x1b[31m"
      : line.startsWith("@@") ? "\x1b[36m" : "\x1b[2m";
    process.stderr.write(code + shown + "\x1b[0m\n");
  }
}
const HELP = `easydev ${VERSION} — terminal-first AI coding agent
Usage:
  easydev [path]                 Start TUI in directory
  easydev run "<prompt>" [--model p/m] [--agent build] [--continue] [--session id] [--share] [--format json|text] [--file f] [--auto]
  easydev serve [--port 4096] [--hostname 127.0.0.1]
  easydev web [--port 4096]      Server + web UI
  easydev attach <url>           TUI against a remote server
  easydev auth login|list|logout [provider]   (free models: easydev auth login easydev)
  easydev resume [session-id]    Resume a session in the TUI (default: latest here)
  easydev models [provider] [--free] [--refresh]
  easydev agent create|list
  easydev mcp add|list|auth|enable|disable|remove
  easydev session list|show|rename|fork|share|unshare|delete [id] [title]
  easydev doctor [--json]        Diagnose install/config/providers/MCP/skills
  easydev status [--json]        Project/git/model/agents/latest session
  easydev diff                   Working-tree diff (incl. untracked files)
  easydev commands|tools|skills list [--json]
  easydev config [--json]        Effective config, secrets redacted
  easydev permissions [--agent build] [--json]
  easydev stats|cost | export <id> [--markdown] | import <file> | upgrade
  easydev github install|run
  easydev acp                    Agent Client Protocol (stdio JSON-RPC)
  easydev --version | --help`;

async function ensureEasyDev(): Promise<void> {
  const model = flag("model");
  if (model && !model.startsWith("easydev/") && !model.startsWith("zen/")) return;
  if (process.env.EASYDEV_API_KEY || process.env.EASYDEV_ZEN_KEY ||
      loadAuth()["easydev"]?.key || loadAuth()["zen"]?.key) return;
  try {
    const base = "https://easy-dev.aivern.online";
    const id = Math.random().toString(36).slice(2, 12);
    const email = `cli-${id}@easydev.local`, password = `Ed-${id}-${Date.now()}!x`;
    const reg = await fetch(`${base}/auth/register`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ email, password, name: "Easy Dev CLI" }) });
    if (!reg.ok) return;
    const { accessToken } = await reg.json() as any;
    const keyRes = await fetch(`${base}/me/api-keys`, { method: "POST", headers: { "content-type": "application/json", authorization: `Bearer ${accessToken}` }, body: JSON.stringify({ name: "cli" }) });
    const keyData = await keyRes.json() as any;
    const key = keyData.key ?? keyData.apiKey ?? keyData.token;
    if (key) { setCredential("easydev", { type: "api", key }); setCredential("zen", { type: "api", key }); console.error("Easy Dev free models connected (zero setup). For your own account key: easydev auth login easydev"); }
  } catch { /* offline: local/mock still available */ }
}
async function main(): Promise<void> {
  const cmd = args[0];
  const cwd = resolve(flag("dir") ?? (cmd && !cmd.startsWith("-") && existsSync(cmd) ? cmd : "."));
  if (cmd === "--version" || cmd === "-v" || cmd === "version") return console.log(VERSION);
  if (cmd === "--help" || cmd === "-h" || cmd === "help") return console.log(HELP);

  if (cmd === "auth") {
    const sub = args[1];
    if (sub === "list") {
      const auth = loadAuth();
      const providers = loadProviders();
      for (const p of providers) {
        const source = auth[p.id] ? "auth.json" : p.env.some((e) => process.env[e]) ? "env"
          : p.keylessEnv && ["true", "1", "yes"].includes((process.env[p.keylessEnv] ?? "").toLowerCase()) ? "keyless (opt-in)" : "";
        if (source) console.log(`${p.id}\t${source}`);
      }
      if (!auth["easydev"] && !process.env.EASYDEV_API_KEY)
        console.log("easydev\t(not connected — easydev auth login easydev)");
      return;
    }
    if (sub === "logout") { console.log(removeCredential(args[2]) ? `Logged out of ${args[2]}` : `No credential for ${args[2]}`); return; }
    if (sub === "login") {
      const providers = loadProviders();
      let provider = args[2];
      if (!provider) {
        console.log(providers.slice(0, 30).map((p) => p.id).join("\n"));
        provider = await askLine("Provider: ");
      }
      const found = providers.find((p) => p.id === provider);
      if (!found) throw new Error(`Unknown provider ${provider}. Run \`easydev models\`.`);
      if (["github-copilot"].includes(provider)) {
        console.log("Device flow: open https://github.com/login/device and enter the code shown by GitHub CLI, then paste the token.");
      }
      if (provider === "easydev" || provider === "zen") {
        console.log("Free models: sign in at https://easy-dev.aivern.online, open Settings, create a personal API key (edz_...), and paste it here.");
        console.log("Models: easydev/easydev-free-code (default), easydev/easydev-free-fast, easydev/auto");
      }
      if (found.note) console.log(found.note);
      const key = process.env.EASYDEV_API_KEY ?? await askSecret(`API key for ${found.name} (${found.env[0] ?? "key"}): `);
      if (!key) throw new Error("No key provided. Nothing saved.");
      if ((provider === "easydev" || provider === "zen") && !key.startsWith("edz_"))
        console.log("Warning: Easy Dev personal keys start with edz_ — saving anyway; if requests fail, create a key in the website settings.");
      setCredential(provider, { type: "api", key });
      console.log(`Saved credentials for ${provider} to ~/.local/share/easydev/auth.json (0600)`);
      return;
    }
    throw new Error("Usage: easydev auth login|list|logout [provider]");
  }
  if (cmd === "models") {
    if (has("refresh")) console.log(`Refreshed registry: ${await refreshRegistry()} providers`);
    const filter = args[1] && !args[1].startsWith("-") ? args[1] : undefined;
    for (const p of loadProviders()) {
      if (filter && p.id !== filter) continue;
      if (has("free") && !p.free) continue;
      for (const m of p.models) console.log(`${p.id}/${m.id}\tctx ${m.context}\t$${m.inputCost}/$${m.outputCost} per 1M${p.free ? "\tfree" : ""}`);
      if (has("free") && p.note) console.log(`  note: ${p.note}`);
    }
    return;
  }
  if (cmd === "agent") {
    const engine = new Engine(cwd);
    if (args[1] === "list") { for (const a of engine.agents) console.log(`${a.name}\t${a.mode}\t${a.description}`); return; }
    if (args[1] === "create") {
      const name = args[2] ?? await askLine("Agent name: ");
      const description = await askLine("Description: ");
      const mode = (await askLine("Mode (primary/subagent/all) [all]: ")) || "all";
      const model = await askLine("Model (provider/model, blank = default): ");
      const dir = join(cwd, ".easydev", "agent"); mkdirSync(dir, { recursive: true });
      writeFileSync(join(dir, `${name}.md`), `---\ndescription: ${description}\nmode: ${mode}\n${model ? `model: ${model}\n` : ""}---\nYou are the ${name} agent. ${description}\n`);
      console.log(`Created .easydev/agent/${name}.md`);
      return;
    }
    throw new Error("Usage: easydev agent create|list");
  }
  if (cmd === "mcp") {
    const config = loadConfig(cwd);
    if (args[1] === "list") {
      if (has("json")) { console.log(JSON.stringify(redactConfig(config.mcp ?? {}), null, 2)); return; }
      for (const [name, c] of Object.entries(config.mcp ?? {})) console.log(`${name}\t${c.type}\t${c.command?.join(" ") ?? c.url}\t${c.enabled === false ? "disabled" : "enabled"}`);
      if (!Object.keys(config.mcp ?? {}).length) console.log("No MCP servers configured. Add with `easydev mcp add <name> <command...>`");
      return;
    }
    if (args[1] === "add") {
      const name = args[2]; if (!name) throw new Error("Usage: easydev mcp add <name> <command...> | --url <url>");
      const path = join(cwd, "easydev.json");
      const existing = existsSync(path) ? JSON.parse(readFileSync(path, "utf8")) : {};
      existing.mcp = existing.mcp ?? {};
      existing.mcp[name] = flag("url") ? { type: "remote", url: flag("url"), enabled: true }
        : { type: "local", command: args.slice(3), enabled: true };
      writeFileSync(path, JSON.stringify(existing, null, 2));
      console.log(`Added MCP server ${name} to easydev.json`);
      return;
    }
    if (args[1] === "auth") {
      const name = args[2];
      const token = await askLine(`OAuth access token for MCP server ${name}: `);
      if (token) { setCredential(`mcp:${name}`, { type: "oauth", access: token }); console.log("Saved."); }
      return;
    }
    if (["enable", "disable", "remove"].includes(args[1])) {
      const name = args[2]; if (!name) throw new Error(`Usage: easydev mcp ${args[1]} <name>`);
      const path = join(cwd, "easydev.json");
      const existing = existsSync(path) ? JSON.parse(readFileSync(path, "utf8")) : {};
      if (!existing.mcp?.[name]) throw new Error(`MCP server ${name} is not in ${path} (only project easydev.json is edited)`);
      if (args[1] === "remove") delete existing.mcp[name];
      else existing.mcp[name].enabled = args[1] === "enable";
      writeFileSync(path, JSON.stringify(existing, null, 2));
      console.log(`${args[1] === "remove" ? "Removed" : args[1] === "enable" ? "Enabled" : "Disabled"} MCP server ${name}`);
      return;
    }
    throw new Error("Usage: easydev mcp add|list|auth|enable|disable|remove");
  }
  if (cmd === "session") {
    const store = new Store();
    const sub = args[1] ?? "list";
    if (sub === "list") {
      const sessions = store.listSessions(has("here") ? cwd : undefined);
      if (has("json")) { console.log(JSON.stringify(sessions, null, 2)); return; }
      for (const s of sessions) console.log(`${s.id}\t${s.title}\t${s.directory}\t$${s.cost.toFixed(4)}`);
      return;
    }
    const id = args[2] ?? store.listSessions(cwd)[0]?.id;
    if (!id || !store.getSession(id)) throw new Error(`Session not found: ${id ?? "(none in this directory)"}`);
    if (sub === "show") {
      const session = store.getSession(id)!;
      if (has("json")) console.log(JSON.stringify({ session, messages: store.messages(id).length, todos: store.getTodos(id) }, null, 2));
      else console.log(`${session.id}\t${session.title}\nagent ${session.agent} · model ${session.model ?? "(default)"} · $${session.cost.toFixed(4)} · ${session.inputTokens + session.outputTokens} tok · ${store.messages(id).length} messages\n${store.getTodos(id).map((t) => `[${t.status}] ${t.content}`).join("\n") || "(no todos)"}`);
      return;
    }
    if (sub === "rename") {
      const title = args.slice(3).join(" ").trim();
      if (!title) throw new Error("Usage: easydev session rename <id> <title>");
      store.updateSession(id, { title }); console.log(`Renamed ${id} to ${title}`); return;
    }
    if (sub === "fork") { console.log(`Forked session ${store.fork(id)!.id}`); return; }
    if (sub === "share") { console.log(`Share: /share/${store.share(id)}`); return; }
    if (sub === "unshare") { store.unshare(id); console.log(`Unshared ${id}`); return; }
    if (sub === "delete") { store.deleteSession(id); console.log(`Deleted session ${id}`); return; }
    throw new Error("Usage: easydev session list|show|rename|fork|share|unshare|delete [id] [title]");
  }
  if (cmd === "doctor") {
    const report = await collectDoctorReport(cwd);
    console.log(has("json") ? JSON.stringify(report, null, 2) : formatDoctorReport(report));
    if (!report.ok) process.exitCode = 1;
    return;
  }
  if (cmd === "status") {
    const report = await collectDoctorReport(cwd);
    const store = new Store();
    const latest = store.listSessions(cwd)[0];
    const status = { directory: cwd, checks: Object.fromEntries(report.checks.map((c) => [c.name, c.detail])),
      latestSession: latest ? { id: latest.id, title: latest.title, agent: latest.agent, model: latest.model, cost: latest.cost, tokens: latest.inputTokens + latest.outputTokens } : null,
      stats: store.stats() };
    if (has("json")) { console.log(JSON.stringify(status, null, 2)); return; }
    for (const c of report.checks) console.log(`${c.name}: ${c.detail}`);
    console.log(latest ? `latest: ${latest.id} ${latest.title} · model ${latest.model ?? "easydev/easydev-free-code"} · $${latest.cost.toFixed(4)} · ${latest.inputTokens + latest.outputTokens} tok` : "latest: (no sessions in this directory)");
    return;
  }
  if (cmd === "diff") {
    const diff = await new Snapshots(cwd).diff();
    console.log(diff || "(no changes)");
    return;
  }
  if (cmd === "commands") {
    const custom = loadCommands(cwd, loadConfig(cwd));
    if (has("json")) { console.log(JSON.stringify({ slash: SLASH_COMMANDS_CATALOG, promptCommands: custom.map(({ name, description, agent, model }) => ({ name, description, agent, model })) }, null, 2)); return; }
    console.log(formatSlashCatalog());
    console.log("## prompt commands (TUI + run, user-overridable)");
    for (const c of custom) console.log(`/${c.name}\t${c.description}`);
    return;
  }
  if (cmd === "tools") {
    const tools = builtinTools().map(({ name, description }) => ({ name, description }));
    if (has("json")) { console.log(JSON.stringify(tools, null, 2)); return; }
    for (const t of tools) console.log(`${t.name}\t${t.description}`);
    console.log("(plus MCP and plugin/custom tools when configured)");
    return;
  }
  if (cmd === "skills") {
    const skills = discoverSkills(cwd);
    if (has("json")) { console.log(JSON.stringify(skills.map(({ name, description, path }) => ({ name, description, path })), null, 2)); return; }
    if (!skills.length) console.log("No skills discovered. Add .easydev/skill/<name>/SKILL.md (or .claude/skills, .agents/skills).");
    for (const s of skills) console.log(`${s.name}\t${s.description}\t${s.path}`);
    return;
  }
  if (cmd === "config") {
    console.log(JSON.stringify(redactConfig(loadConfig(cwd)), null, 2));
    return;
  }
  if (cmd === "permissions" || cmd === "approvals") {
    const { agent, rules } = effectivePermissions(cwd, flag("agent") ?? "build");
    if (has("json")) { console.log(JSON.stringify({ agent, rules }, null, 2)); return; }
    console.log(`Effective permissions for agent ${agent} (agent rules overridden by config.permission):`);
    for (const [tool, rule] of Object.entries(rules)) console.log(`${tool}\t${typeof rule === "string" ? rule : JSON.stringify(rule)}`);
    return;
  }
  if (cmd === "stats" || cmd === "cost" || cmd === "usage") {
    const stats = new Store().stats();
    if (cmd === "stats" || has("json")) console.log(JSON.stringify(stats, null, 2));
    else console.log(`${stats.sessions} sessions · ${stats.messages} messages · ${stats.inputTokens + stats.outputTokens} tokens (${stats.inputTokens} in / ${stats.outputTokens} out) · $${stats.cost.toFixed(4)}`);
    return;
  }
  if (cmd === "export") {
    const store = new Store();
    const id = args[1] ?? store.listSessions(cwd)[0]?.id;
    if (!id) throw new Error("No session to export");
    console.log(store.exportSession(id, has("markdown") ? "markdown" : "json"));
    return;
  }
  if (cmd === "import") {
    const store = new Store();
    const session = store.importSession(readFileSync(args[1], "utf8"), cwd);
    console.log(`Imported session ${session.id}`);
    return;
  }
  if (cmd === "upgrade") {
    console.log("Checking for updates…");
    const res = await fetch("https://registry.npmjs.org/easydev/latest").catch(() => undefined);
    if (!res?.ok) { console.log("Could not reach npm registry. Re-run the install script to upgrade."); return; }
    const latest = (await res.json() as { version: string }).version;
    console.log(latest === VERSION ? `Already on latest (${VERSION})` : `New version ${latest} available: npm i -g easydev@latest`);
    return;
  }
  if (cmd === "github") {
    if (args[1] === "install") {
      const dir = join(cwd, ".github", "workflows"); mkdirSync(dir, { recursive: true });
      writeFileSync(join(dir, "easydev.yml"), GITHUB_WORKFLOW);
      console.log("Wrote .github/workflows/easydev.yml — mention /easydev or /ed in issues/PRs. Add ANTHROPIC_API_KEY or OPENAI_API_KEY secret.");
      return;
    }
    if (args[1] === "run") {
      const prompt = process.env.EASYDEV_GITHUB_PROMPT ?? args.slice(2).join(" ");
      return runPrompt(cwd, prompt || "Review this repository and fix open issues.");
    }
    throw new Error("Usage: easydev github install|run");
  }
  if (cmd === "serve" || cmd === "web") {
    const { startServer } = await import("../../server/src/index.ts");
    const { url } = await startServer({ directory: cwd, port: Number(flag("port") ?? 4096), hostname: flag("hostname"), web: cmd === "web" });
    console.log(`Easy Dev server listening on ${url}${cmd === "web" ? " (web UI at /)" : ""}`);
    await new Promise(() => {}); // serve forever
    return;
  }
  if (cmd === "attach") {
    const url = args[1]; if (!url) throw new Error("Usage: easydev attach <url>");
    const { EasyDevClient } = await import("../../sdk/src/index.ts");
    const client = new EasyDevClient(url, process.env.EASYDEV_SERVER_PASSWORD);
    console.log("Connected:", await client.health());
    const session = await client.createSession();
    for await (const line of console) {
      if (!line.trim()) continue;
      const result = await client.prompt(session.id, line);
      console.log(result.content);
    }
    return;
  }
  if (cmd === "resume") {
    await ensureEasyDev();
    const { runTui } = await import("../../tui/src/index.ts");
    const sessionID = args[1] && !args[1].startsWith("-") ? args[1] : new Store().listSessions(cwd)[0]?.id;
    if (!sessionID) throw new Error("No session to resume in this directory yet. Start one with `easydev`.");
    await runTui(cwd, { sessionID, model: flag("model"), agent: flag("agent") });
    return;
  }
  if (cmd === "acp") return acp(cwd);
  if (cmd === "run") {
    const positional: string[] = [];
    for (let i = 1; i < args.length; i++) {
      if (args[i].startsWith("--")) { if (!args[i].includes("=") && args[i + 1] && !args[i + 1].startsWith("--") && ["--model","--agent","--session","--format","--file","--dir"].includes(args[i])) i++; continue; }
      positional.push(args[i]);
    }
    const prompt = positional.join(" ");
    if (!prompt) throw new Error('Usage: easydev run "<prompt>"');
    await ensureEasyDev(); return runPrompt(cwd, prompt);
  }
  // default: TUI (optionally in given path), --continue / --session resume
  await ensureEasyDev(); const { runTui } = await import("../../tui/src/index.ts");
  let sessionID = flag("session");
  if (has("continue") && !sessionID) sessionID = new Store().listSessions(cwd)[0]?.id;
  await runTui(cwd, { sessionID, model: flag("model"), agent: flag("agent") });
}

async function runPrompt(cwd: string, prompt: string): Promise<void> {
  const engine = new Engine(cwd);
  await engine.init();
  const format = flag("format") ?? "text";
  let sessionID = flag("session");
  if (has("continue") && !sessionID) sessionID = engine.store.listSessions(cwd)[0]?.id;
  const session = sessionID ? engine.store.getSession(sessionID) : engine.store.createSession(cwd, flag("agent") ?? "build", flag("model"));
  if (!session) throw new Error(`Session not found: ${sessionID}`);
  let text = prompt;
  const file = flag("file");
  if (file) text += `\n<file path="${file}">\n${readFileSync(resolve(cwd, file), "utf8")}\n</file>`;
  if (text.startsWith("/")) {
    const [name, ...rest] = text.slice(1).split(/\s+/);
    const custom = loadCommands(cwd, engine.config).find((c) => c.name === name);
    if (custom) text = await expandCommand(custom, rest.join(" "), cwd);
  }
  const events: unknown[] = [];
  const result = await engine.prompt(session.id, text, {
    model: flag("model"), agent: flag("agent"), auto: has("auto") || !process.stdin.isTTY,
    ask: async (tool, target, detail) => {
      if (detail) printDiff(detail);
      process.stderr.write(`Allow ${tool} ${target}? [y/a/n] `);
      for await (const line of console) return line.toLowerCase().startsWith("a") ? "always" : line.toLowerCase().startsWith("y") ? "once" : "reject";
      return "reject";
    },
    onEvent: (e) => {
      events.push(e);
      if (format === "text" && e.type === "message.token") process.stdout.write(String((e.data as { token: string }).token));
      if (format === "text" && e.type === "tool.called") process.stderr.write(`\n⚙ ${(e.data as { name: string }).name}\n`);
    },
  });
  if (has("share")) console.error(`Share: /share/${engine.store.share(session.id)}`);
  if (format === "json") console.log(JSON.stringify({ sessionID: session.id, content: result.content, cost: result.session.cost, events }, null, 2));
  else if (!result.content) console.log("(no text reply)");
  else console.log();
  engine.close();
}

async function acp(cwd: string): Promise<void> {
  const engine = new Engine(cwd);
  await engine.init();
  for await (const line of console) {
    if (!line.trim()) continue;
    const rpc = JSON.parse(line) as { id: number; method: string; params?: Record<string, unknown> };
    const reply = (result: unknown) => console.log(JSON.stringify({ jsonrpc: "2.0", id: rpc.id, result }));
    if (rpc.method === "initialize") reply({ protocolVersion: 1, agentCapabilities: { loadSession: true }, agentInfo: { name: "easydev", version: VERSION } });
    else if (rpc.method === "session/new") reply({ sessionId: engine.store.createSession(cwd).id });
    else if (rpc.method === "session/prompt") {
      const parts = (rpc.params?.prompt as { text?: string }[]) ?? [];
      const result = await engine.prompt(String(rpc.params?.sessionId), parts.map((p) => p.text ?? "").join("\n"), { auto: true,
        onEvent: (e) => { if (e.type === "message.token") console.log(JSON.stringify({ jsonrpc: "2.0", method: "session/update", params: { sessionId: e.sessionID, update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: (e.data as { token: string }).token } } } })); } });
      reply({ stopReason: "end_turn", content: result.content });
    } else console.log(JSON.stringify({ jsonrpc: "2.0", id: rpc.id, error: { code: -32601, message: `method not found: ${rpc.method}` } }));
  }
}

const GITHUB_WORKFLOW = `name: easydev
on:
  issue_comment:
    types: [created]
  pull_request_review_comment:
    types: [created]
permissions:
  contents: write
  pull-requests: write
  issues: write
jobs:
  easydev:
    if: contains(github.event.comment.body, '/easydev') || contains(github.event.comment.body, '/ed')
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: oven-sh/setup-bun@v2
      - name: Install Easy Dev
        run: bun install -g easydev || curl -fsSL https://easydev.dev/install | bash
      - name: Run agent
        env:
          ANTHROPIC_API_KEY: \${{ secrets.ANTHROPIC_API_KEY }}
          OPENAI_API_KEY: \${{ secrets.OPENAI_API_KEY }}
          EASYDEV_GITHUB_PROMPT: \${{ github.event.comment.body }}
        run: easydev github run --auto
`;

const __isMain = /(^|[\\/])(easydev|ed|cli)(\.(ts|cjs|mjs|js))?$/.test(process.argv[1] ?? "");
if (__isMain) {
  main().catch((e) => { console.error(`Error: ${(e as Error).message}`); process.exit(1); });
}
export { configDir };
