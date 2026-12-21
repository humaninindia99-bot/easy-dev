/** Typed client for the Easy Dev server API. */
export interface Session { id: string; title: string; agent: string; model?: string; cost: number }
export const NOT_API_MESSAGE = "This address is not an Easy Dev API (got HTML). Check the URL and port.";
export class EasyDevClient {
  constructor(private baseURL = "http://127.0.0.1:4096", private password?: string) {}
  private async request<T>(path: string, init: RequestInit = {}): Promise<T> {
    const res = await fetch(`${this.baseURL}${path}`, { ...init,
      headers: { "content-type": "application/json", accept: "application/json", ...(this.password ? { authorization: `Bearer ${this.password}` } : {}), ...(init.headers ?? {}) } });
    if (!(res.headers.get("content-type") ?? "").includes("application/json")) {
      await res.text().catch(() => ""); throw new Error(NOT_API_MESSAGE);
    }
    const data = await res.json().catch(() => { throw new Error(NOT_API_MESSAGE); }) as T & { error?: string };
    if (!res.ok) throw new Error(`EasyDev API ${res.status}: ${data?.error ?? JSON.stringify(data).slice(0, 300)}`);
    return data;
  }
  health() { return this.request<{ ok: boolean; healthy: boolean; version: string }>("/health"); }
  /** Connectivity test before connect/login; throws NOT_API_MESSAGE on HTML. */
  async testConnection(): Promise<{ ok: boolean; version: string }> {
    try { const h = await this.health(); if (h.ok !== true && h.healthy !== true) throw new Error(NOT_API_MESSAGE); return h; }
    catch (e) {
      if ((e as Error).message.includes("404")) {
        const h = await this.request<{ healthy: boolean; version: string }>("/global/health");
        if (h.healthy !== true) throw new Error(NOT_API_MESSAGE);
        return { ok: true, version: h.version };
      }
      throw e;
    }
  }
  agents() { return this.request<unknown[]>("/agent"); }
  providers() { return this.request<unknown[]>("/provider"); }
  config() { return this.request<Record<string, unknown>>("/config"); }
  sessions() { return this.request<Session[]>("/session"); }
  createSession(body: { agent?: string; model?: string; title?: string } = {}) {
    return this.request<Session>("/session", { method: "POST", body: JSON.stringify(body) });
  }
  prompt(sessionID: string, text: string, opts: { agent?: string; model?: string } = {}) {
    return this.request<{ content: string; session: Session }>(`/session/${sessionID}/message`,
      { method: "POST", body: JSON.stringify({ text, ...opts }) });
  }
  messages(sessionID: string) { return this.request<unknown[]>(`/session/${sessionID}/message`); }
  fork(sessionID: string) { return this.request<Session>(`/session/${sessionID}/fork`, { method: "POST", body: "{}" }); }
  share(sessionID: string) { return this.request<{ shareID: string }>(`/session/${sessionID}/share`, { method: "POST", body: "{}" }); }
  gitStatus() { return this.request<{ branch: string | null; clean: boolean; files: { status: string; path: string }[] }>("/git/status"); }
  gitDiff(opts: { path?: string; staged?: boolean } = {}) {
    const q = new URLSearchParams(); if (opts.path) q.set("path", opts.path); if (opts.staged) q.set("staged", "1");
    return this.request<{ diff: string }>(`/git/diff?${q}`);
  }
  gitBranches() { return this.request<{ branches: { name: string; current: boolean }[]; current: string | null }>("/git/branches"); }
  gitCommit(message: string, opts: { all?: boolean; auto?: boolean } = {}) {
    return this.request<{ ok: boolean; hash: string }>("/git/commit", { method: "POST", body: JSON.stringify({ message, ...opts }) });
  }
  gitPush(opts: { remote?: string; branch?: string; auto?: boolean } = {}) {
    return this.request<{ ok: boolean; output: string }>("/git/push", { method: "POST", body: JSON.stringify(opts) });
  }
  fileTree(path = ".", depth = 2) { return this.request<{ entries: unknown[] }>(`/file/tree?path=${encodeURIComponent(path)}&depth=${depth}`); }
  fileRead(path: string) { return this.request<{ content: string; totalLines: number }>(`/file/read?path=${encodeURIComponent(path)}`); }
  grep(pattern: string) { return this.request<{ matches: { file: string; line: number; text: string }[] }>(`/find/grep?pattern=${encodeURIComponent(pattern)}`); }
  glob(pattern: string) { return this.request<{ files: string[] }>(`/find/glob?pattern=${encodeURIComponent(pattern)}`); }
  terminalExec(command: string, opts: { timeout?: number; auto?: boolean } = {}) {
    return this.request<{ code: number; stdout: string; stderr: string }>("/terminal/exec?stream=0",
      { method: "POST", body: JSON.stringify({ command, ...opts }) });
  }
  async *events(): AsyncGenerator<{ type: string; sessionID: string; data: unknown }> {
    const res = await fetch(`${this.baseURL}/event`, { headers: { accept: "text/event-stream", ...(this.password ? { authorization: `Bearer ${this.password}` } : {}) } });
    if (!(res.headers.get("content-type") ?? "").includes("text/event-stream")) throw new Error(NOT_API_MESSAGE);
    const reader = res.body!.getReader(); const decoder = new TextDecoder(); let buffer = "";
    for (;;) {
      const { done, value } = await reader.read(); if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const chunks = buffer.split("\n\n"); buffer = chunks.pop() ?? "";
      for (const chunk of chunks) {
        const data = chunk.split("\n").find((l) => l.startsWith("data: "))?.slice(6);
        if (data) yield JSON.parse(data);
      }
    }
  }
}
export const createClient = (baseURL?: string, password?: string) => new EasyDevClient(baseURL, password);
