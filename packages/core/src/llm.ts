import { resolveKey } from "./auth.ts";
import type { Config } from "./config.ts";
import { findModel, loadProviders, type ProviderInfo } from "./providers.ts";
import { toolJsonSchema, type ToolDef } from "./tools.ts";
import { zenBaseURL } from "./zen.ts";

export interface ChatMessage { role: "system" | "user" | "assistant" | "tool"; content: string; toolCallID?: string; toolCalls?: ToolCall[]; name?: string; images?: string[] }
export interface ToolCall { id: string; name: string; args: Record<string, unknown> }
export interface LLMResult { content: string; toolCalls: ToolCall[]; inputTokens: number; outputTokens: number; model: string; provider: string }
export interface LLMOptions { temperature?: number; top_p?: number; maxTokens?: number; reasoningEffort?: string; signal?: AbortSignal }

export class LLM {
  provider: ProviderInfo; modelID: string; private apiKey?: string; private baseURL?: string;
  constructor(ref: string, private config: Config) {
    const providers = loadProviders().filter((p) => !(config.disabled_providers ?? []).includes(p.id));
    const found = findModel(providers, ref);
    if (!found) throw new Error(`Unknown provider/model "${ref}". Run \`easydev models\` or \`easydev auth login\`.`);
    this.provider = found.provider; this.modelID = found.model.id;
    const over = config.provider?.[this.provider.id];
    this.baseURL = over?.baseURL ?? (this.provider.id === "zen" ? `${zenBaseURL()}/v1` : this.provider.baseURL);
    this.apiKey = resolveKey(this.provider, over?.apiKey);
    if (!this.apiKey && this.provider.kind !== "mock")
      throw new Error(`No credentials for ${this.provider.id}. Run \`easydev auth login ${this.provider.id}\` or set ${this.provider.env[0]}.`);
  }
  async chat(messages: ChatMessage[], tools: ToolDef[], onToken?: (t: string) => void, opts: LLMOptions = {}): Promise<LLMResult> {
    switch (this.provider.kind) {
      case "mock": return this.mock(messages, onToken);
      case "anthropic": return this.anthropic(messages, tools, onToken, opts);
      case "gemini": return this.gemini(messages, tools, onToken, opts);
      default: return this.openai(messages, tools, onToken, opts);
    }
  }
  /** Deterministic offline provider: understands simple file/command intents, else echoes. */
  private async mock(messages: ChatMessage[], onToken?: (t: string) => void): Promise<LLMResult> {
    const lastTool = [...messages].reverse().find((m) => m.role === "tool");
    const lastUser = [...messages].reverse().find((m) => m.role === "user")?.content ?? "";
    const done = messages.some((m) => m.role === "assistant" && m.toolCalls?.length) && lastTool;
    let result: LLMResult;
    const write = lastUser.match(/create file (\S+) with (?:content )?(.+)/is) ?? lastUser.match(/write (.+?) to (\S+)/is);
    const run = lastUser.match(/run (?:command )?`([^`]+)`/i) ?? lastUser.match(/^run (.+)$/im);
    if (done) result = { content: `Done. Tool result: ${lastTool!.content.slice(0, 300)}`, toolCalls: [], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (write && lastUser.toLowerCase().includes("create file"))
      result = { content: "", toolCalls: [{ id: "call_1", name: "write", args: { filePath: write[1], content: write[2].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (write)
      result = { content: "", toolCalls: [{ id: "call_1", name: "write", args: { filePath: write[2], content: write[1].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else if (run)
      result = { content: "", toolCalls: [{ id: "call_1", name: "bash", args: { command: run[1].trim() } }], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    else result = { content: `[mock] ${lastUser}`, toolCalls: [], inputTokens: 10, outputTokens: 10, model: this.modelID, provider: "mock" };
    if (result.content && onToken) for (const chunk of result.content.match(/.{1,16}/gs) ?? []) onToken(chunk);
    return result;
  }
  private async openai(messages: ChatMessage[], tools: ToolDef[], onToken?: (t: string) => void, opts: LLMOptions = {}): Promise<LLMResult> {
    const body = {
      model: this.modelID, stream: Boolean(onToken), temperature: opts.temperature, top_p: opts.top_p,
      max_tokens: opts.maxTokens, reasoning_effort: opts.reasoningEffort,
      messages: messages.map((m) => m.role === "tool"
        ? { role: "tool", tool_call_id: m.toolCallID, content: m.content }
        : { role: m.role, content: m.images?.length ? [{ type: "text", text: m.content }, ...m.images.map((u) => ({ type: "image_url", image_url: { url: u } }))] : m.content,
            ...(m.toolCalls?.length ? { tool_calls: m.toolCalls.map((t) => ({ id: t.id, type: "function", function: { name: t.name, arguments: JSON.stringify(t.args) } })) } : {}) }),
      tools: tools.length ? tools.map((t) => ({ type: "function", function: { name: t.name, description: t.description, parameters: toolJsonSchema(t) } })) : undefined,
    };
    const res = await fetch(`${this.baseURL}/chat/completions`, { method: "POST", signal: opts.signal,
      headers: { "content-type": "application/json", authorization: `Bearer ${this.apiKey}`, ...(this.config.provider?.[this.provider.id]?.headers ?? {}) },
      body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`${this.provider.id} HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    if ((res.headers.get("content-type") ?? "").includes("text/html"))
      throw new Error(`${this.provider.id}: got HTML instead of an API response from ${this.baseURL}. Check the base URL and port.`);
    if (!onToken || !res.body) {
      const data = await res.json() as { choices: { message: { content?: string; tool_calls?: { id: string; function: { name: string; arguments: string } }[] } }[]; usage?: { prompt_tokens: number; completion_tokens: number } };
      const msg = data.choices[0].message;
      return { content: msg.content ?? "", inputTokens: data.usage?.prompt_tokens ?? 0, outputTokens: data.usage?.completion_tokens ?? 0,
        model: this.modelID, provider: this.provider.id,
        toolCalls: (msg.tool_calls ?? []).map((t) => ({ id: t.id, name: t.function.name, args: safeParse(t.function.arguments) })) };
    }
    let content = "", inputTokens = 0, outputTokens = 0;
    const calls = new Map<number, { id: string; name: string; args: string }>();
    const reader = res.body.getReader(); const decoder = new TextDecoder(); let buffer = "";
    for (;;) {
      const { done, value } = await reader.read(); if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split("\n"); buffer = lines.pop() ?? "";
      for (const line of lines) {
        if (!line.startsWith("data: ") || line.includes("[DONE]")) continue;
        try {
          const chunk = JSON.parse(line.slice(6)) as { choices?: { delta: { content?: string; tool_calls?: { index: number; id?: string; function?: { name?: string; arguments?: string } }[] } }[]; usage?: { prompt_tokens: number; completion_tokens: number } };
          const delta = chunk.choices?.[0]?.delta;
          if (delta?.content) { content += delta.content; onToken(delta.content); }
          for (const tc of delta?.tool_calls ?? []) {
            const cur = calls.get(tc.index) ?? { id: tc.id ?? `call_${tc.index}`, name: "", args: "" };
            if (tc.function?.name) cur.name += tc.function.name;
            if (tc.function?.arguments) cur.args += tc.function.arguments;
            calls.set(tc.index, cur);
          }
          if (chunk.usage) { inputTokens = chunk.usage.prompt_tokens; outputTokens = chunk.usage.completion_tokens; }
        } catch { /* partial */ }
      }
    }
    return { content, inputTokens, outputTokens, model: this.modelID, provider: this.provider.id,
      toolCalls: [...calls.values()].map((c) => ({ id: c.id, name: c.name, args: safeParse(c.args) })) };
  }
  private async anthropic(messages: ChatMessage[], tools: ToolDef[], onToken?: (t: string) => void, opts: LLMOptions = {}): Promise<LLMResult> {
    const system = messages.filter((m) => m.role === "system").map((m) => m.content).join("\n");
    const body = { model: this.modelID, max_tokens: opts.maxTokens ?? 8192, temperature: opts.temperature, system,
      messages: messages.filter((m) => m.role !== "system").map((m) => m.role === "tool"
        ? { role: "user", content: [{ type: "tool_result", tool_use_id: m.toolCallID, content: m.content }] }
        : { role: m.role, content: m.toolCalls?.length
            ? [...(m.content ? [{ type: "text", text: m.content }] : []), ...m.toolCalls.map((t) => ({ type: "tool_use", id: t.id, name: t.name, input: t.args }))]
            : m.content }),
      tools: tools.map((t) => ({ name: t.name, description: t.description, input_schema: toolJsonSchema(t) })) };
    const res = await fetch(`${this.baseURL}/messages`, { method: "POST", signal: opts.signal,
      headers: { "content-type": "application/json", "x-api-key": this.apiKey!, "anthropic-version": "2023-06-01" }, body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`anthropic HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    const data = await res.json() as { content: { type: string; text?: string; id?: string; name?: string; input?: Record<string, unknown> }[]; usage: { input_tokens: number; output_tokens: number } };
    const content = data.content.filter((c) => c.type === "text").map((c) => c.text).join("");
    if (content && onToken) onToken(content);
    return { content, inputTokens: data.usage.input_tokens, outputTokens: data.usage.output_tokens, model: this.modelID, provider: "anthropic",
      toolCalls: data.content.filter((c) => c.type === "tool_use").map((c) => ({ id: c.id!, name: c.name!, args: c.input ?? {} })) };
  }
  private async gemini(messages: ChatMessage[], tools: ToolDef[], onToken?: (t: string) => void, opts: LLMOptions = {}): Promise<LLMResult> {
    const system = messages.filter((m) => m.role === "system").map((m) => m.content).join("\n");
    const body = { systemInstruction: { parts: [{ text: system }] },
      contents: messages.filter((m) => m.role !== "system").map((m) => m.role === "tool"
        ? { role: "user", parts: [{ functionResponse: { name: m.name ?? "tool", response: { result: m.content } } }] }
        : { role: m.role === "assistant" ? "model" : "user",
            parts: m.toolCalls?.length ? m.toolCalls.map((t) => ({ functionCall: { name: t.name, args: t.args } })) : [{ text: m.content }] }),
      tools: tools.length ? [{ functionDeclarations: tools.map((t) => ({ name: t.name, description: t.description, parameters: toolJsonSchema(t) })) }] : undefined,
      generationConfig: { temperature: opts.temperature, topP: opts.top_p, maxOutputTokens: opts.maxTokens } };
    const res = await fetch(`${this.baseURL}/models/${this.modelID}:generateContent?key=${this.apiKey}`, { method: "POST", signal: opts.signal,
      headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`gemini HTTP ${res.status}: ${(await res.text()).slice(0, 400)}`);
    const data = await res.json() as { candidates: { content: { parts: { text?: string; functionCall?: { name: string; args: Record<string, unknown> } }[] } }[]; usageMetadata?: { promptTokenCount: number; candidatesTokenCount: number } };
    const parts = data.candidates[0]?.content.parts ?? [];
    const content = parts.filter((p) => p.text).map((p) => p.text).join("");
    if (content && onToken) onToken(content);
    return { content, inputTokens: data.usageMetadata?.promptTokenCount ?? 0, outputTokens: data.usageMetadata?.candidatesTokenCount ?? 0,
      model: this.modelID, provider: "google",
      toolCalls: parts.filter((p) => p.functionCall).map((p, i) => ({ id: `call_${i}`, name: p.functionCall!.name, args: p.functionCall!.args })) };
  }
}
function safeParse(text: string): Record<string, unknown> { try { return JSON.parse(text); } catch { return {}; } }
