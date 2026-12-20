/** Typed client for the Easy Dev server API. */
export interface Session { id: string; title: string; agent: string; model?: string; cost: number }
export class EasyDevClient {
  constructor(private baseURL = "http://127.0.0.1:4096", private password?: string) {}
  private async request<T>(path: string, init: RequestInit = {}): Promise<T> {
    const res = await fetch(`${this.baseURL}${path}`, { ...init,
      headers: { "content-type": "application/json", ...(this.password ? { authorization: `Bearer ${this.password}` } : {}), ...(init.headers ?? {}) } });
    if (!res.ok) throw new Error(`EasyDev API ${res.status}: ${await res.text()}`);
    return res.json() as Promise<T>;
  }
  health() { return this.request<{ healthy: boolean; version: string }>("/global/health"); }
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
  async *events(): AsyncGenerator<{ type: string; sessionID: string; data: unknown }> {
    const res = await fetch(`${this.baseURL}/event`, { headers: this.password ? { authorization: `Bearer ${this.password}` } : {} });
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
