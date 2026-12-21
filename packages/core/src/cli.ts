#!/usr/bin/env bun
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { loadAuth, removeCredential, setCredential } from "./auth.ts";
import { configDir, loadConfig } from "./config.ts";
import { Engine } from "./engine.ts";
import { expandCommand, loadCommands } from "./extensions.ts";
import { loadProviders, refreshRegistry } from "./providers.ts";
import { Store } from "./session.ts";
import { fetchZenModels, normalizeZenUrl, saveZenCredential, zenBaseURL, zenHealth, zenLogin, ZEN_DEFAULT_URL } from "./zen.ts";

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
const HELP = `easydev ${VERSION} — terminal-first AI coding agent
Usage:
  easydev [path]                 Start TUI in directory
  easydev run "<prompt>" [--model p/m] [--agent build] [--continue] [--session id] [--share] [--format json|text] [--file f] [--auto]
  easydev serve [--port 4096] [--hostname 127.0.0.1]
  easydev web [--port 4096]      Server + web UI
  easydev attach <url>           TUI against a remote server
  easydev auth login|list|logout [provider]
  easydev auth login zen [--url <companion>] [--register] [--key edz_...]   free models, no provider key
  easydev models [provider] [--refresh]
  easydev agent create|list
  easydev mcp add|list|auth
  easydev session list
  easydev stats | export <id> | import <file> | upgrade
  easydev github install|run
  easydev acp                    Agent Client Protocol (stdio JSON-RPC)
  easydev --version | --help`;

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
        const source = auth[p.id] ? "auth.json" : p.env.some((e) => process.env[e]) ? "env" : "";
        if (source) console.log(`${p.id}\t${source}`);
      }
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
      if (provider === "zen") {
        // Free models via the Easy Dev companion gateway (like OpenCode Zen).
        // Usage: easydev auth login zen [--url http://host:8080] [--register] [--key edz_...]
        const url = normalizeZenUrl(flag("url") ?? process.env.EASYDEV_ZEN_URL ?? (await askLine(`Companion URL [${ZEN_DEFAULT_URL}]: `) || ZEN_DEFAULT_URL));
        const given = flag("key");
        if (given && given !== "true") {
          await zenHealth(url);
          saveZenCredential(given, url);
          console.log(`Saved Zen key for ${url}. Try: easydev run "hello" --model zen/auto`);
          return;
        }
        const email = process.env.EASYDEV_ZEN_EMAIL ?? await askLine("Email: ");
        const password = process.env.EASYDEV_ZEN_PASSWORD ?? await askLine("Password (input is visible; set EASYDEV_ZEN_PASSWORD to avoid typing it): ");
        const result = await zenLogin(url, email, password, { register: has("register") });
        saveZenCredential(result.key, result.url);
        console.log(`Signed in as ${result.email}. Key saved to ~/.local/share/easydev/auth.json (0600).`);
        try { console.log(`Free models: ${(await fetchZenModels(result.url, result.key)).slice(0, 8).map((m) => m.id).join(", ")}`); } catch { /* optional */ }
        console.log("Default model is now zen/auto. Try: easydev run \"hello\"");
        return;
      }
      if (["github-copilot"].includes(provider)) {
        console.log("Device flow: open https://github.com/login/device and enter the code shown by GitHub CLI, then paste the token.");
      }
      const key = process.env.EASYDEV_API_KEY ?? await askLine(`API key for ${found.name} (${found.env[0] ?? "key"}): `);
      if (!key) throw new Error("No key provided. Nothing saved.");
      setCredential(provider, { type: "api", key });
      console.log(`Saved credentials for ${provider} to ~/.local/share/easydev/auth.json (0600)`);
      return;
    }
    throw new Error("Usage: easydev auth login|list|logout [provider]");
  }
  if (cmd === "models") {
    if (has("refresh")) console.log(`Refreshed registry: ${await refreshRegistry()} providers`);
    const filter = args[1] && !args[1].startsWith("-") ? args[1] : undefined;
    // Live Zen catalog (aliases + real free models) when signed in to the companion.
    const zenKey = loadAuth().zen?.key ?? process.env.EASYDEV_ZEN_API_KEY;
    let zenLive: Awaited<ReturnType<typeof fetchZenModels>> | undefined;
    if (zenKey && (!filter || filter === "zen")) {
      try { zenLive = await fetchZenModels(zenBaseURL(), zenKey); } catch (e) { console.error(`zen: could not fetch live models (${(e as Error).message}); showing built-in list`); }
    }
    for (const p of loadProviders()) {
      if (filter && p.id !== filter) continue;
      if (p.id === "zen" && zenLive) { for (const m of zenLive) console.log(`zen/${m.id}\tfree`); continue; }
      for (const m of p.models) console.log(`${p.id}/${m.id}\tctx ${m.context}\t$${m.inputCost}/$${m.outputCost} per 1M`);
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
    throw new Error("Usage: easydev mcp add|list|auth");
  }
  if (cmd === "session") {
    const store = new Store();
    for (const s of store.listSessions()) console.log(`${s.id}\t${s.title}\t${s.directory}\t$${s.cost.toFixed(4)}`);
    return;
  }
  if (cmd === "stats") { console.log(JSON.stringify(new Store().stats(), null, 2)); return; }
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
  if (cmd === "acp") return acp(cwd);
  if (cmd === "run") {
    const positional: string[] = [];
    for (let i = 1; i < args.length; i++) {
      if (args[i].startsWith("--")) { if (!args[i].includes("=") && args[i + 1] && !args[i + 1].startsWith("--") && ["--model","--agent","--session","--format","--file","--dir"].includes(args[i])) i++; continue; }
      positional.push(args[i]);
    }
    const prompt = positional.join(" ");
    if (!prompt) throw new Error('Usage: easydev run "<prompt>"');
    return runPrompt(cwd, prompt);
  }
  // default: TUI (optionally in given path), --continue / --session resume
  const { runTui } = await import("../../tui/src/index.ts");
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
    ask: async (tool, target) => {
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

if (import.meta.main) {
  main().catch((e) => { console.error(`Error: ${(e as Error).message}`); process.exit(1); });
}
export { configDir };
