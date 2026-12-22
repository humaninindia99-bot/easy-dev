import { createRequire } from "node:module";
// bun:sqlite under Bun; node:sqlite (Node >=22.5, e.g. Termux) otherwise.
const Database: any = (() => {
  const req = createRequire(import.meta.url);
  try { return req("bun:sqlite").Database; } catch { /* node */ }
  const { DatabaseSync } = req("node:sqlite");
  return class extends DatabaseSync {
    query(sql: string) { return this.prepare(sql); }
  };
})();
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { dataDir } from "./config.ts";

export interface Session { id: string; title: string; directory: string; agent: string; model?: string; parentID?: string; shareID?: string; created: number; updated: number; cost: number; inputTokens: number; outputTokens: number }
export interface Todo { content: string; status: string; priority: string }
export interface Message { id: string; sessionID: string; role: "user" | "assistant" | "system" | "tool"; content: string; toolCalls?: unknown; created: number }
export const uid = (p = "") => p + Math.random().toString(36).slice(2, 10) + Date.now().toString(36);

export class Store {
  db: Database;
  constructor(path = join(dataDir(), "easydev.db")) {
    mkdirSync(join(path, ".."), { recursive: true });
    this.db = new Database(path);
    this.db.exec(`CREATE TABLE IF NOT EXISTS sessions(id TEXT PRIMARY KEY,title TEXT,directory TEXT,agent TEXT,model TEXT,parent_id TEXT,share_id TEXT,created INTEGER,updated INTEGER,cost REAL DEFAULT 0,input_tokens INTEGER DEFAULT 0,output_tokens INTEGER DEFAULT 0);
      CREATE TABLE IF NOT EXISTS messages(id TEXT PRIMARY KEY,session_id TEXT,role TEXT,content TEXT,tool_calls TEXT,created INTEGER);
      CREATE TABLE IF NOT EXISTS todos(session_id TEXT,content TEXT,status TEXT,priority TEXT);
      CREATE TABLE IF NOT EXISTS shares(id TEXT PRIMARY KEY,session_id TEXT,created INTEGER);`);
  }
  createSession(directory: string, agent = "build", model?: string, parentID?: string): Session {
    const s: Session = { id: uid("ses_"), title: "New session", directory, agent, model, parentID, created: Date.now(), updated: Date.now(), cost: 0, inputTokens: 0, outputTokens: 0 };
    this.db.query("INSERT INTO sessions VALUES (?,?,?,?,?,?,NULL,?,?,0,0,0)").run(s.id, s.title, directory, agent, model ?? null, parentID ?? null, s.created, s.updated);
    return s;
  }
  getSession(id: string): Session | undefined {
    const r = this.db.query("SELECT * FROM sessions WHERE id=?").get(id) as Record<string, unknown> | null;
    return r ? this.map(r) : undefined;
  }
  listSessions(directory?: string): Session[] {
    const rows = (directory ? this.db.query("SELECT * FROM sessions WHERE directory=? ORDER BY updated DESC").all(directory)
      : this.db.query("SELECT * FROM sessions ORDER BY updated DESC LIMIT 100").all()) as Record<string, unknown>[];
    return rows.map((r) => this.map(r));
  }
  private map(r: Record<string, unknown>): Session {
    return { id: r.id as string, title: r.title as string, directory: r.directory as string, agent: r.agent as string,
      model: (r.model as string) ?? undefined, parentID: (r.parent_id as string) ?? undefined, shareID: (r.share_id as string) ?? undefined,
      created: r.created as number, updated: r.updated as number, cost: r.cost as number, inputTokens: r.input_tokens as number, outputTokens: r.output_tokens as number };
  }
  updateSession(id: string, patch: Partial<Session>): void {
    const cols: Record<string, string> = { title: "title", agent: "agent", model: "model", shareID: "share_id", cost: "cost", inputTokens: "input_tokens", outputTokens: "output_tokens" };
    for (const [k, v] of Object.entries(patch)) if (cols[k]) this.db.query(`UPDATE sessions SET ${cols[k]}=?, updated=? WHERE id=?`).run(v as string, Date.now(), id);
  }
  deleteSession(id: string): void {
    this.db.query("DELETE FROM messages WHERE session_id=?").run(id);
    this.db.query("DELETE FROM todos WHERE session_id=?").run(id);
    this.db.query("DELETE FROM shares WHERE session_id=?").run(id);
    this.db.query("DELETE FROM sessions WHERE id=?").run(id);
  }
  getTodos(sessionID: string): Todo[] {
    return (this.db.query("SELECT content,status,priority FROM todos WHERE session_id=? ORDER BY rowid").all(sessionID) as Record<string, string>[])
      .map((r) => ({ content: r.content, status: r.status, priority: r.priority ?? "medium" }));
  }
  setTodos(sessionID: string, todos: Todo[]): void {
    this.db.query("DELETE FROM todos WHERE session_id=?").run(sessionID);
    for (const t of todos) this.db.query("INSERT INTO todos VALUES (?,?,?,?)").run(sessionID, t.content, t.status, t.priority ?? "medium");
  }
  addMessage(sessionID: string, role: Message["role"], content: string, toolCalls?: unknown): Message {
    const msg: Message = { id: uid("msg_"), sessionID, role, content, toolCalls, created: Date.now() };
    this.db.query("INSERT INTO messages VALUES (?,?,?,?,?,?)").run(msg.id, sessionID, role, content, toolCalls ? JSON.stringify(toolCalls) : null, msg.created);
    this.db.query("UPDATE sessions SET updated=? WHERE id=?").run(Date.now(), sessionID);
    return msg;
  }
  messages(sessionID: string): Message[] {
    return (this.db.query("SELECT * FROM messages WHERE session_id=? ORDER BY rowid").all(sessionID) as Record<string, unknown>[])
      .map((r) => ({ id: r.id as string, sessionID, role: r.role as Message["role"], content: r.content as string,
        toolCalls: r.tool_calls ? JSON.parse(r.tool_calls as string) : undefined, created: r.created as number }));
  }
  deleteMessagesAfter(sessionID: string, messageID: string): void {
    const m = this.db.query("SELECT rowid FROM messages WHERE id=?").get(messageID) as { rowid: number } | null;
    if (m) this.db.query("DELETE FROM messages WHERE session_id=? AND rowid>?").run(sessionID, m.rowid);
  }
  fork(sessionID: string, messageID?: string): Session | undefined {
    const src = this.getSession(sessionID); if (!src) return undefined;
    const copy = this.createSession(src.directory, src.agent, src.model, src.id);
    this.updateSession(copy.id, { title: src.title + " (fork)" });
    for (const m of this.messages(sessionID)) { this.addMessage(copy.id, m.role, m.content, m.toolCalls); if (m.id === messageID) break; }
    this.setTodos(copy.id, this.getTodos(sessionID));
    return copy;
  }
  share(sessionID: string): string {
    const id = uid("shr_");
    this.db.query("INSERT INTO shares VALUES (?,?,?)").run(id, sessionID, Date.now());
    this.updateSession(sessionID, { shareID: id });
    return id;
  }
  unshare(sessionID: string): void { this.db.query("DELETE FROM shares WHERE session_id=?").run(sessionID); this.updateSession(sessionID, { shareID: undefined }); }
  sharedSession(shareID: string): Session | undefined {
    const r = this.db.query("SELECT session_id FROM shares WHERE id=?").get(shareID) as { session_id: string } | null;
    return r ? this.getSession(r.session_id) : undefined;
  }
  stats(): { sessions: number; messages: number; cost: number; inputTokens: number; outputTokens: number } {
    const r = this.db.query("SELECT COUNT(*) s, COALESCE(SUM(cost),0) c, COALESCE(SUM(input_tokens),0) i, COALESCE(SUM(output_tokens),0) o FROM sessions").get() as Record<string, number>;
    const m = this.db.query("SELECT COUNT(*) c FROM messages").get() as { c: number };
    return { sessions: r.s, messages: m.c, cost: r.c, inputTokens: r.i, outputTokens: r.o };
  }
  exportSession(id: string, format: "json" | "markdown" = "json"): string {
    const s = this.getSession(id); if (!s) throw new Error(`Session not found: ${id}`);
    const msgs = this.messages(id);
    if (format === "markdown") {
      const todos = this.getTodos(id);
      return `# ${s.title}\n\n` + msgs.map((m) => `## ${m.role}\n\n${m.content}`).join("\n\n")
        + (todos.length ? `\n\n## todos\n\n${todos.map((t) => `- [${t.status}] ${t.content}`).join("\n")}` : "");
    }
    return JSON.stringify({ session: s, messages: msgs, todos: this.getTodos(id) }, null, 2);
  }
  importSession(json: string, directory: string): Session {
    const data = JSON.parse(json) as { session: Session; messages: Message[]; todos?: Todo[] };
    const s = this.createSession(directory, data.session.agent, data.session.model);
    this.updateSession(s.id, { title: data.session.title });
    for (const m of data.messages) this.addMessage(s.id, m.role, m.content, m.toolCalls);
    if (data.todos?.length) this.setTodos(s.id, data.todos);
    return s;
  }
}
