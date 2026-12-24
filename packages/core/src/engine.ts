import { loadAgents, loadContextFiles, repoMap, type AgentDef } from "./agents.ts";
import { loadConfig, type Config } from "./config.ts";
import { discoverSkills, loadPlugins, type Plugin } from "./extensions.ts";
import { LLM, type ChatMessage } from "./llm.ts";
import { formatFile, LspManager } from "./lsp.ts";
import { loadMcpTools, type McpClient } from "./mcp.ts";
import { PermissionGate } from "./permissions.ts";
import { costOf, findModel, loadProviders } from "./providers.ts";
import { Store, type Session } from "./session.ts";
import { Snapshots } from "./snapshot.ts";
import { builtinTools, walk, type ToolContext, type ToolDef } from "./tools.ts";

export interface EngineEvent { type: string; sessionID: string; data: unknown }
export interface RunOptions {
  model?: string; agent?: string; auto?: boolean;
  ask?: (tool: string, target: string, detail?: string) => Promise<"once" | "always" | "reject">;
  askQuestion?: (q: string, options: string[]) => Promise<string>;
  onEvent?: (e: EngineEvent) => void; signal?: AbortSignal; images?: string[];
}
export class Engine {
  config: Config; store = new Store(); agents: AgentDef[]; plugins: Plugin[] = [];
  private mcpClients: McpClient[] = []; private mcpTools: ToolDef[] = [];
  lsp: LspManager; snapshots: Snapshots;
  todos = new Map<string, ToolContext["todos"]>();
  constructor(public root: string, config?: Config) {
    this.config = config ?? loadConfig(root);
    this.agents = loadAgents(root, this.config);
    this.lsp = new LspManager(root, this.config);
    this.snapshots = new Snapshots(root);
  }
  async init(): Promise<void> {
    this.plugins = await loadPlugins(this.root, this.config);
    for (const p of this.plugins) if (p.hooks.config) this.config = p.hooks.config(this.config);
    const mcp = await loadMcpTools(this.config);
    this.mcpTools = mcp.tools; this.mcpClients = mcp.clients;
  }
  close(): void { for (const c of this.mcpClients) c.close(); this.lsp.close(); }
  agent(name = "build"): AgentDef {
    const found = this.agents.find((a) => a.name === name);
    if (!found) throw new Error(`Unknown agent "${name}". Available: ${this.agents.map((a) => a.name).join(", ")}`);
    return found;
  }
  toolsFor(agent: AgentDef): ToolDef[] {
    const all = [...builtinTools(), ...this.mcpTools, ...this.plugins.flatMap((p) => p.tools ?? [])];
    return all.filter((t) => {
      if (this.config.tools?.[t.name] === false) return false;
      if (agent.tools?.[t.name] === false) return false;
      return true;
    });
  }
  defaultModel(agent: AgentDef, session?: Session): string {
    return session?.model ?? agent.model ?? this.config.model ?? "easydev/easydev-free-code";
  }
  async prompt(sessionID: string, text: string, opts: RunOptions = {}): Promise<{ content: string; session: Session }> {
    const session = this.store.getSession(sessionID);
    if (!session) throw new Error(`Session not found: ${sessionID}`);
    const agent = this.agent(opts.agent ?? session.agent);
    const modelRef = opts.model ?? this.defaultModel(agent, session);
    const emit = (type: string, data: unknown) => {
      opts.onEvent?.({ type, sessionID, data });
      for (const p of this.plugins) void p.hooks.event?.({ type, data });
    };
    for (const p of this.plugins) if (p.hooks["chat.message"]) text = await p.hooks["chat.message"](text);
    await this.snapshots.track();
    this.store.addMessage(sessionID, "user", text);
    if (session.title === "New session") this.store.updateSession(sessionID, { title: await this.makeTitle(text) });
    await this.maybeCompact(sessionID, modelRef, emit);

    const skills = discoverSkills(this.root);
    const system = [agent.prompt, loadContextFiles(this.root, this.config), repoMap(this.root, walk(this.root)),
      skills.length ? `Available skills (load with skill tool): ${skills.map((s) => `${s.name} — ${s.description}`).join("; ")}` : ""]
      .filter(Boolean).join("\n\n");
    const history: ChatMessage[] = [{ role: "system", content: system },
      ...this.store.messages(sessionID).map((m) => ({
        role: m.role as ChatMessage["role"], content: m.content,
        toolCalls: (m.toolCalls as { calls?: ChatMessage["toolCalls"] } | undefined)?.calls,
        toolCallID: (m.toolCalls as { id?: string } | undefined)?.id,
        name: (m.toolCalls as { name?: string } | undefined)?.name,
      }))];
    if (opts.images?.length) history[history.length - 1].images = opts.images;

    const rules = { ...agent.permission, ...(this.config.permission ?? {}) };
    const gate = new PermissionGate(rules, this.root, opts.auto ? async () => "always" : async (tool, target, detail) => {
      for (const p of this.plugins) {
        const verdict = await p.hooks["permission.ask"]?.(tool, target);
        if (verdict === "allow") return "once";
        if (verdict === "deny") return "reject";
      }
      emit("permission.asked", { tool, target, detail });
      return opts.ask ? opts.ask(tool, target, detail) : "reject";
    }, opts.signal);
    if (!this.todos.has(sessionID)) this.todos.set(sessionID, this.store.getTodos(sessionID));
    const tools = this.toolsFor(agent);
    const ctx: ToolContext = {
      root: this.root, gate, sessionID, todos: this.todos.get(sessionID)!, signal: opts.signal,
      askQuestion: opts.askQuestion,
      onEvent: (type, data) => {
        if (type === "todo.updated") this.store.setTodos(sessionID, data as ToolContext["todos"]);
        emit(type, data);
      },
      loadSkill: async (name) => {
        const skill = skills.find((s) => s.name === name);
        if (!skill) throw new Error(`Skill not found: ${name}. Available: ${skills.map((s) => s.name).join(", ")}`);
        return skill.content;
      },
      lsp: (op, args) => this.lsp.request(op, args),
      runTask: async (subagent, promptText) => {
        const child = this.store.createSession(this.root, subagent, modelRef, sessionID);
        emit("session.child", { childID: child.id, agent: subagent });
        const result = await this.prompt(child.id, promptText, { ...opts, agent: subagent });
        return result.content;
      },
    };
    const llm = new LLM(modelRef, this.config);
    const modelInfo = findModel(loadProviders(), modelRef)?.model;
    let finalContent = "";
    for (let step = 0; step < 50; step++) {
      if (opts.signal?.aborted) throw new Error("Interrupted");
      const result = await llm.chat(history, tools, (token) => emit("message.token", { token }),
        { temperature: agent.temperature, signal: opts.signal });
      const cost = modelInfo ? costOf(modelInfo, result.inputTokens, result.outputTokens) : 0;
      const fresh = this.store.getSession(sessionID)!;
      this.store.updateSession(sessionID, { cost: fresh.cost + cost,
        inputTokens: fresh.inputTokens + result.inputTokens, outputTokens: fresh.outputTokens + result.outputTokens });
      history.push({ role: "assistant", content: result.content, toolCalls: result.toolCalls });
      this.store.addMessage(sessionID, "assistant", result.content, result.toolCalls.length ? { calls: result.toolCalls } : undefined);
      if (!result.toolCalls.length) { finalContent = result.content; break; }
      for (const call of result.toolCalls) {
        if (opts.signal?.aborted) throw new Error("Interrupted");
        emit("tool.called", call);
        const tool = tools.find((t) => t.name === call.name);
        let output: string;
        try {
          if (!tool) throw new Error(`Unknown tool: ${call.name}`);
          const parsed = tool.schema.safeParse(call.args);
          if (!parsed.success) throw new Error(`Invalid args for ${call.name}: ${parsed.error.issues.map((i) => i.message).join("; ")}`);
          for (const p of this.plugins) await p.hooks["tool.execute.before"]?.(call.name, call.args);
          output = await tool.execute(call.args, ctx);
          for (const p of this.plugins) await p.hooks["tool.execute.after"]?.(call.name, output);
          if (["write", "edit", "multiedit"].includes(call.name) && typeof call.args.filePath === "string")
            await formatFile(this.root, call.args.filePath, this.config);
        } catch (e) { output = `Error: ${(e as Error).message}`; }
        emit("tool.result", { id: call.id, name: call.name, output: output.slice(0, 2000) });
        history.push({ role: "tool", content: output, toolCallID: call.id, name: call.name });
        this.store.addMessage(sessionID, "tool", output, { id: call.id, name: call.name });
      }
    }
    await this.snapshots.track();
    emit("session.idle", {});
    return { content: finalContent, session: this.store.getSession(sessionID)! };
  }
  private async makeTitle(text: string): Promise<string> {
    const fallback = text.split("\n")[0].slice(0, 60);
    if (!this.config.small_model) return fallback;
    try {
      const llm = new LLM(this.config.small_model, this.config);
      const r = await llm.chat([{ role: "user", content: `Title (max 6 words) for: ${text.slice(0, 500)}` }], []);
      return r.content.trim().slice(0, 60) || fallback;
    } catch { return fallback; }
  }
  async compact(sessionID: string, modelRef?: string): Promise<string> {
    const msgs = this.store.messages(sessionID);
    if (msgs.length < 4) return "Nothing to compact";
    const transcript = msgs.map((m) => `${m.role}: ${m.content}`).join("\n").slice(0, 60000);
    let summary: string;
    try {
      const llm = new LLM(modelRef ?? this.config.small_model ?? this.config.model ?? "easydev/easydev-free-code", this.config);
      summary = (await llm.chat([{ role: "user", content: `Summarize this coding session, keeping decisions, files changed and open tasks:\n${transcript}` }], [])).content;
    } catch { summary = transcript.slice(0, 2000); }
    const session = this.store.getSession(sessionID)!;
    const fresh = this.store.createSession(session.directory, session.agent, session.model, session.parentID);
    this.store.updateSession(fresh.id, { title: session.title });
    this.store.addMessage(fresh.id, "system", `Compacted summary of previous session:\n${summary}`);
    return fresh.id;
  }
  private async maybeCompact(sessionID: string, modelRef: string, emit: (t: string, d: unknown) => void): Promise<void> {
    if (this.config.compaction?.auto === false) return;
    const context = findModel(loadProviders(), modelRef)?.model.context ?? 128000;
    const chars = this.store.messages(sessionID).reduce((n, m) => n + m.content.length, 0);
    if (chars / 4 > context * (this.config.compaction?.threshold ?? 0.85)) {
      const newID = await this.compact(sessionID, modelRef);
      emit("session.compacted", { newSessionID: newID });
    }
  }
}
