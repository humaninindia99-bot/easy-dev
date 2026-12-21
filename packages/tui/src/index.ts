// Easy Dev TUI: raw-mode ANSI terminal UI. Streaming tokens, inline tool
// output, slash commands, Tab agent switch, themes, status bar with
// context/cost/LSP/MCP, @file references, !shell, $EDITOR, command palette.
import { readFileSync, existsSync } from "node:fs";
import { join } from "node:path";
import { Engine } from "../../core/src/engine.ts";
import { loadCommands, expandCommand } from "../../core/src/extensions.ts";
import { loadProviders } from "../../core/src/providers.ts";
import { walk } from "../../core/src/tools.ts";

export const THEMES: Record<string, { accent: string; muted: string; bg: string }> = {
  dark: { accent: "\x1b[36m", muted: "\x1b[90m", bg: "" },
  light: { accent: "\x1b[34m", muted: "\x1b[37m", bg: "" },
  matrix: { accent: "\x1b[32m", muted: "\x1b[90m", bg: "" },
  sunset: { accent: "\x1b[35m", muted: "\x1b[90m", bg: "" },
};
export const SLASH_COMMANDS = ["/help", "/init", "/models", "/agents", "/sessions", "/new", "/undo", "/redo",
  "/compact", "/share", "/unshare", "/export", "/themes", "/editor", "/details", "/thinking", "/connect", "/exit"];
export function renderMarkdown(text: string, accent = "\x1b[36m"): string {
  return text
    .replace(/```(\w*)\n([\s\S]*?)```/g, (_, _lang, code) => `\x1b[90m${code}\x1b[0m`)
    .replace(/^# (.*)$/gm, `${accent}\x1b[1m$1\x1b[0m`)
    .replace(/\*\*([^*]+)\*\*/g, "\x1b[1m$1\x1b[0m")
    .replace(/`([^`]+)`/g, "\x1b[33m$1\x1b[0m");
}
export function fuzzyFiles(files: string[], query: string): string[] {
  const q = query.toLowerCase();
  return files.filter((f) => f.toLowerCase().includes(q)).slice(0, 10);
}

export async function runTui(directory: string, opts: { sessionID?: string; model?: string; agent?: string } = {}): Promise<void> {
  const engine = new Engine(directory);
  await engine.init();
  let agentName = opts.agent ?? "build";
  let themeName = engine.config.theme ?? "dark";
  let details = true, thinking = false;
  let session = opts.sessionID ? engine.store.getSession(opts.sessionID) : undefined;
  if (!session) session = engine.store.createSession(directory, agentName, opts.model);
  const out = (s: string) => process.stdout.write(s);
  const theme = () => THEMES[themeName] ?? THEMES.dark;
  const statusBar = () => {
    const s = engine.store.getSession(session!.id)!;
    const lsp = engine.lsp.status().filter((l) => l.running).map((l) => l.name).join(",") || "off";
    return `${theme().muted}[${agentName}] ${s.model ?? engine.config.model ?? "mock/mock-1"} · $${s.cost.toFixed(4)} · ${s.inputTokens + s.outputTokens} tok · LSP ${lsp} · ${directory}\x1b[0m`;
  };
  out(`\x1b[2J\x1b[H${theme().accent}\x1b[1mEasy Dev\x1b[0m — terminal AI coding agent. /help for commands, Tab switches agent, Ctrl+C exits.\n${statusBar()}\n\n`);
  for (const m of engine.store.messages(session.id)) out(`${m.role === "user" ? "›" : "◆"} ${renderMarkdown(m.content, theme().accent)}\n`);

  const readline = await import("node:readline");
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout, prompt: `${theme().accent}›\x1b[0m `, terminal: true });
  const primaries = engine.agents.filter((a) => a.mode !== "subagent").map((a) => a.name);
  process.stdin.on("keypress", (_str, key) => {
    if (key?.name === "tab") {
      const i = primaries.indexOf(agentName);
      agentName = primaries[(i + 1) % primaries.length];
      out(`\n${theme().muted}agent: ${agentName}\x1b[0m\n`);
      rl.prompt();
    }
    if (key?.ctrl && key?.name === "p") { out(`\nCommands: ${[...SLASH_COMMANDS, ...loadCommands(directory, engine.config).map((c) => "/" + c.name)].join(" ")}\n`); rl.prompt(); }
  });

  const askPermission = (tool: string, target: string) => new Promise<"once" | "always" | "reject">((resolve) => {
    rl.question(`\x1b[33mAllow ${tool} ${target}? [y]es once / [a]lways / [n]o: \x1b[0m`, (answer) => {
      resolve(answer.toLowerCase().startsWith("a") ? "always" : answer.toLowerCase().startsWith("y") ? "once" : "reject");
    });
  });

  rl.prompt();
  for await (const rawLine of rl) {
    let line = rawLine.trim();
    if (!line) { rl.prompt(); continue; }
    try {
      if (line === "/exit" || line === "/quit") break;
      if (line === "/help") { out(`${SLASH_COMMANDS.join(" ")}\nTab: switch agent · @path: attach file · !cmd: shell · Ctrl+P: palette\n`); }
      else if (line === "/themes") { const names = Object.keys(THEMES); themeName = names[(names.indexOf(themeName) + 1) % names.length]; out(`theme: ${themeName}\n`); }
      else if (line === "/details") { details = !details; out(`details ${details ? "on" : "off"}\n`); }
      else if (line === "/thinking") { thinking = !thinking; out(`thinking ${thinking ? "on" : "off"}\n`); }
      else if (line === "/models") out(loadProviders().flatMap((p) => p.models.map((m) => `${p.id}/${m.id}`)).slice(0, 60).join("\n") + "\n");
      else if (line === "/agents") out(engine.agents.map((a) => `${a.name} (${a.mode}) — ${a.description}`).join("\n") + "\n");
      else if (line === "/sessions") out(engine.store.listSessions(directory).map((s) => `${s.id} ${s.title}`).join("\n") + "\n");
      else if (line === "/new") { session = engine.store.createSession(directory, agentName, opts.model); out(`new session ${session.id}\n`); }
      else if (line === "/undo") out((await engine.snapshots.undo()) ? "undone\n" : "nothing to undo\n");
      else if (line === "/redo") out((await engine.snapshots.redo()) ? "redone\n" : "nothing to redo\n");
      else if (line === "/compact") out(`compacted → ${await engine.compact(session.id)}\n`);
      else if (line === "/share") out(`share link: /share/${engine.store.share(session.id)}\n`);
      else if (line === "/unshare") { engine.store.unshare(session.id); out("unshared\n"); }
      else if (line === "/export") out(engine.store.exportSession(session.id, "markdown") + "\n");
      else if (line === "/init") { const { initAgentsFile } = await import("../../core/src/snapshot.ts"); out(await initAgentsFile(directory) + "\n"); }
      else if (line === "/connect") out("Run `easydev auth login <provider>` in another terminal, or set the provider API key env var.\n");
      else if (line === "/editor") {
        const tmp = join(directory, ".easydev-prompt.txt");
        const editor = process.env.EDITOR ?? "vi";
        const proc = Bun.spawn([editor, tmp], { stdin: "inherit", stdout: "inherit", stderr: "inherit" });
        await proc.exited;
        line = existsSync(tmp) ? readFileSync(tmp, "utf8").trim() : "";
        if (!line) { rl.prompt(); continue; }
        await send(line);
      }
      else if (line.startsWith("!")) {
        const proc = Bun.spawn(["bash", "-lc", line.slice(1)], { cwd: directory, stdout: "pipe", stderr: "pipe" });
        out(await new Response(proc.stdout).text() + await new Response(proc.stderr).text());
        await proc.exited;
      }
      else if (line.startsWith("/")) {
        const [name, ...rest] = line.slice(1).split(/\s+/);
        const cmd = loadCommands(directory, engine.config).find((c) => c.name === name);
        if (cmd) await send(await expandCommand(cmd, rest.join(" "), directory), cmd.agent, cmd.model);
        else out(`Unknown command /${name}. Try /help\n`);
      }
      else await send(line);
    } catch (e) { out(`\x1b[31m${(e as Error).message}\x1b[0m\n`); }
    out(statusBar() + "\n");
    rl.prompt();
  }
  async function send(text: string, agent?: string, model?: string): Promise<void> {
    // @path file references + @agent mentions
    let prompt = text;
    for (const match of text.matchAll(/@([\w./-]+)/g)) {
      const path = join(directory, match[1]);
      if (existsSync(path)) prompt += `\n<file path="${match[1]}">\n${readFileSync(path, "utf8").slice(0, 20000)}\n</file>`;
    }
    out(`${theme().accent}◆\x1b[0m `);
    const result = await engine.prompt(session!.id, prompt, {
      agent: agent ?? agentName, model: model ?? opts.model, ask: askPermission,
      askQuestion: (q, options) => new Promise((resolve) => rl.question(`${q}\n${options.map((o, i) => `${i + 1}. ${o}`).join("\n")}\n› `, (a) => resolve(options[Number(a) - 1] ?? a))),
      onEvent: (e) => {
        if (e.type === "message.token") out(String((e.data as { token: string }).token));
        if (details && e.type === "tool.called") { const c = e.data as { name: string; args: unknown }; out(`\n${theme().muted}⚙ ${c.name} ${JSON.stringify(c.args).slice(0, 160)}\x1b[0m\n`); }
        if (details && e.type === "tool.result") out(`${theme().muted}${String((e.data as { output: string }).output).slice(0, 500)}\x1b[0m\n`);
        if (e.type === "todo.updated") out(`${theme().muted}todos: ${(e.data as { content: string; status: string }[]).map((t) => `[${t.status}] ${t.content}`).join(" · ")}\x1b[0m\n`);
      },
    });
    if (!result.content) out("(no text reply)");
    out("\n");
  }
  rl.close();
  engine.close();
}
export { walk };
