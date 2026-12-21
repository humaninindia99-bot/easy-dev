// Easy Dev Zen client: lets the CLI/TUI/server use the free models served by
// the companion gateway (packages/companion), the same way OpenCode uses Zen.
// Flow: `easydev auth login zen` -> email+password (or Google-created API key)
// -> companion mints a personal API key (edz_...) -> stored in auth.json.
import { loadAuth, setCredential } from "./auth.ts";
import type { ModelInfo } from "./providers.ts";

export const ZEN_DEFAULT_URL = "http://127.0.0.1:8080";
export const ZEN_ALIASES = ["auto", "easydev-free-fast", "easydev-free-code", "easydev-free-vision", "easydev-free-reasoning"];
export const NOT_API_MESSAGE = "This address is not an Easy Dev API (got HTML). Check the URL and port.";

/** Strip whitespace, trailing slashes and a trailing /v1 so callers can append paths. */
export function normalizeZenUrl(raw: string): string {
  let url = raw.trim();
  if (!/^https?:\/\//i.test(url)) url = `http://${url}`;
  url = url.replace(/\/+$/, "").replace(/\/v1$/i, "");
  return url;
}

/** Base URL (no /v1): env > saved at login > default. */
export function zenBaseURL(): string {
  const env = process.env.EASYDEV_ZEN_URL;
  if (env) return normalizeZenUrl(env);
  const saved = loadAuth().zen?.url;
  return saved ? normalizeZenUrl(saved) : ZEN_DEFAULT_URL;
}

/** True when the user has a Zen key (auth.json or env), so zen/auto can be the default model. */
export function hasZenCredential(): boolean {
  return Boolean(loadAuth().zen?.key || process.env.EASYDEV_ZEN_API_KEY);
}

/** Parse a response as JSON, turning HTML/non-JSON bodies into a readable error. */
export async function readJson<T>(res: Response): Promise<T> {
  const type = res.headers.get("content-type") ?? "";
  const text = await res.text();
  if (!type.toLowerCase().includes("json")) {
    if (/^\s*<(!doctype|html)/i.test(text)) throw new Error(NOT_API_MESSAGE);
    throw new Error(`Unexpected response (HTTP ${res.status}, ${type || "no content-type"}): ${text.slice(0, 120)}`);
  }
  try { return JSON.parse(text) as T; }
  catch { throw new Error(`Invalid JSON from server (HTTP ${res.status}).`); }
}

function errorText(data: unknown, status: number): string {
  const d = data as { message?: string; error?: string } | null;
  return `HTTP ${status}: ${d?.message ?? d?.error ?? "request failed"}`;
}

const jsonHeaders = { "content-type": "application/json", accept: "application/json" };

/** GET /health must answer JSON {ok:true}; catches wrong address/port before login. */
export async function zenHealth(baseURL: string, fetchImpl: typeof fetch = fetch): Promise<{ ok: boolean; version?: string }> {
  const res = await fetchImpl(`${normalizeZenUrl(baseURL)}/health`, { headers: { accept: "application/json" }, signal: AbortSignal.timeout(8000) });
  const data = await readJson<{ ok?: boolean; healthy?: boolean; version?: string }>(res);
  if (data.ok !== true && data.healthy !== true) throw new Error(NOT_API_MESSAGE);
  return { ok: true, version: data.version };
}

export interface ZenLoginResult { key: string; email: string; url: string }

/** Email+password sign-in (or registration) against the companion, then mint a personal API key. */
export async function zenLogin(
  rawUrl: string, email: string, password: string,
  opts: { register?: boolean; keyName?: string; fetchImpl?: typeof fetch } = {},
): Promise<ZenLoginResult> {
  const f = opts.fetchImpl ?? fetch;
  const url = normalizeZenUrl(rawUrl);
  await zenHealth(url, f);
  const auth = await f(`${url}/auth/${opts.register ? "register" : "login"}`, {
    method: "POST", headers: jsonHeaders, body: JSON.stringify({ email, password }), signal: AbortSignal.timeout(15000),
  });
  const authData = await readJson<{ accessToken?: string; message?: string; error?: string }>(auth);
  if (!auth.ok || !authData.accessToken) throw new Error(errorText(authData, auth.status));
  const keyRes = await f(`${url}/me/api-keys`, {
    method: "POST", headers: { ...jsonHeaders, authorization: `Bearer ${authData.accessToken}` },
    body: JSON.stringify({ name: opts.keyName ?? `easydev-cli-${new Date().toISOString().slice(0, 10)}` }),
  });
  const keyData = await readJson<{ key?: string; message?: string; error?: string }>(keyRes);
  if (!keyRes.ok || !keyData.key) throw new Error(errorText(keyData, keyRes.status));
  return { key: keyData.key, email, url };
}

/** Save a Zen key (and the server it belongs to) to auth.json (0600). */
export function saveZenCredential(key: string, url: string): void {
  setCredential("zen", { type: "api", key, url: normalizeZenUrl(url) });
}

/** Live model list from GET /v1/models. All Zen models are free (cost 0). */
export async function fetchZenModels(baseURL: string, key: string, fetchImpl: typeof fetch = fetch): Promise<ModelInfo[]> {
  const res = await fetchImpl(`${normalizeZenUrl(baseURL)}/v1/models`, {
    headers: { accept: "application/json", authorization: `Bearer ${key}` }, signal: AbortSignal.timeout(10000),
  });
  const data = await readJson<{ data?: { id: string; capabilities?: string[] }[]; message?: string; error?: string }>(res);
  if (!res.ok) throw new Error(errorText(data, res.status));
  return (data.data ?? []).map((m) => ({
    id: m.id, name: m.id, context: 128000, inputCost: 0, outputCost: 0,
    toolCall: m.capabilities ? m.capabilities.includes("tools") : true,
  }));
}
