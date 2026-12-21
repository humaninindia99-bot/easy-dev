import { afterAll, beforeAll, describe, expect, test } from "bun:test";
import { mkdirSync, mkdtempSync, readFileSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const root = mkdtempSync(join(tmpdir(), "easydev-zen-test-"));
process.env.XDG_DATA_HOME = join(root, "data");
process.env.XDG_CONFIG_HOME = join(root, "config");
mkdirSync(process.env.XDG_DATA_HOME, { recursive: true });

const { BUILTIN_PROVIDERS } = await import("../packages/core/src/providers.ts");
const { LLM } = await import("../packages/core/src/llm.ts");
const { loadAuth, authPath } = await import("../packages/core/src/auth.ts");
const {
  NOT_API_MESSAGE, fetchZenModels, hasZenCredential, normalizeZenUrl, readJson, saveZenCredential,
  zenBaseURL, zenHealth, zenLogin,
} = await import("../packages/core/src/zen.ts");

// Minimal fake companion: /health, /auth/*, /me/api-keys, /v1/models, /v1/chat/completions.
let server: ReturnType<typeof Bun.serve>;
let base = "";
const seen: { path: string; auth: string | null; body: unknown }[] = [];
const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json" } });

beforeAll(() => {
  server = Bun.serve({
    port: 0,
    async fetch(req) {
      const url = new URL(req.url);
      const body = req.method === "POST" ? await req.json().catch(() => null) : null;
      seen.push({ path: url.pathname, auth: req.headers.get("authorization"), body });
      if (url.pathname === "/health") return json({ ok: true, version: "test" });
      if (url.pathname === "/auth/login" || url.pathname === "/auth/register") {
        const b = body as { email?: string; password?: string };
        if (b?.password !== "correct-horse") return json({ error: "invalid email or password", code: "invalid_credentials", message: "invalid email or password" }, 401);
        return json({ accessToken: "jwt-abc", refreshToken: "r", expiresIn: 900 });
      }
      if (url.pathname === "/me/api-keys") {
        if (req.headers.get("authorization") !== "Bearer jwt-abc") return json({ message: "unauthorized" }, 401);
        return json({ id: 1, name: "n", prefix: "edz_abcd", createdAt: 1, key: "edz_secretkey123" }, 201);
      }
      if (url.pathname === "/v1/models") {
        if (req.headers.get("authorization") !== "Bearer edz_secretkey123") return json({ message: "unauthorized" }, 401);
        return json({ object: "list", data: [
          { id: "auto", capabilities: ["chat", "tools"] },
          { id: "easydev-free-code", capabilities: ["chat", "tools"] },
          { id: "easydev-free-vision", capabilities: ["chat", "vision"] },
        ] });
      }
      if (url.pathname === "/v1/chat/completions") {
        if (req.headers.get("authorization") !== "Bearer edz_secretkey123") return json({ message: "unauthorized" }, 401);
        const b = body as { model: string };
        return json({ choices: [{ message: { content: `hello from ${b.model}` } }], usage: { prompt_tokens: 3, completion_tokens: 4 } });
      }
      if (url.pathname === "/html") return new Response("<!doctype html><h1>site</h1>", { headers: { "content-type": "text/html" } });
      return new Response("<!doctype html><h1>Not an API</h1>", { status: 200, headers: { "content-type": "text/html" } });
    },
  });
  base = `http://127.0.0.1:${server.port}`;
});
afterAll(() => server.stop(true));

describe("zen url + json helpers", () => {
  test("normalizeZenUrl adds scheme, strips slash and /v1", () => {
    expect(normalizeZenUrl("192.168.1.10:8080/")).toBe("http://192.168.1.10:8080");
    expect(normalizeZenUrl("https://zen.example.com/v1/")).toBe("https://zen.example.com");
    expect(normalizeZenUrl("  http://h:1  ")).toBe("http://h:1");
  });
  test("HTML instead of JSON gives the readable error, not a JSON parse error", async () => {
    const res = await fetch(`${base}/html`);
    await expect(readJson(res)).rejects.toThrow(NOT_API_MESSAGE);
  });
  test("zenHealth accepts a real API and rejects an HTML site", async () => {
    expect((await zenHealth(base)).ok).toBe(true);
    await expect(zenHealth(`${base}/html-site`)).rejects.toThrow(NOT_API_MESSAGE);
  });
});

describe("zen login + models", () => {
  test("login mints an API key; wrong password is a clear error", async () => {
    const r = await zenLogin(base, "a@b.co", "correct-horse");
    expect(r.key).toBe("edz_secretkey123");
    await expect(zenLogin(base, "a@b.co", "nope")).rejects.toThrow(/401.*invalid email or password/);
    expect(seen.some((s) => s.path === "/me/api-keys" && s.auth === "Bearer jwt-abc")).toBe(true);
  });
  test("register uses /auth/register", async () => {
    seen.length = 0;
    await zenLogin(base, "new@b.co", "correct-horse", { register: true });
    expect(seen.some((s) => s.path === "/auth/register")).toBe(true);
  });
  test("saveZenCredential writes auth.json with 0600 and enables the default", () => {
    expect(hasZenCredential()).toBe(false);
    saveZenCredential("edz_secretkey123", `${base}/v1`);
    expect(loadAuth().zen).toEqual({ type: "api", key: "edz_secretkey123", url: base });
    expect(statSync(authPath()).mode & 0o777).toBe(0o600);
    expect(readFileSync(authPath(), "utf8")).toContain("edz_secretkey123");
    expect(hasZenCredential()).toBe(true);
    expect(zenBaseURL()).toBe(base);
  });
  test("fetchZenModels maps the live catalog to free models", async () => {
    const models = await fetchZenModels(base, "edz_secretkey123");
    expect(models.map((m) => m.id)).toEqual(["auto", "easydev-free-code", "easydev-free-vision"]);
    expect(models.every((m) => m.inputCost === 0 && m.outputCost === 0)).toBe(true);
    expect(models[2].toolCall).toBe(false);
    await expect(fetchZenModels(base, "wrong")).rejects.toThrow(/401/);
  });
});

describe("zen provider in the engine path", () => {
  test("registry has zen with free aliases and GitHub Copilot is named correctly", () => {
    const zen = BUILTIN_PROVIDERS.find((p) => p.id === "zen")!;
    expect(zen.models.map((m) => m.id)).toContain("auto");
    expect(zen.models.every((m) => m.inputCost === 0)).toBe(true);
    expect(BUILTIN_PROVIDERS.find((p) => p.id === "github-copilot")!.name).toBe("GitHub Copilot");
  });
  test("LLM talks to the saved companion URL with the saved key", async () => {
    const llm = new LLM("zen/easydev-free-code", {} as never);
    const out = await llm.chat([{ role: "user", content: "hi" }], []);
    expect(out.content).toBe("hello from easydev-free-code");
    expect(out.provider).toBe("zen");
    expect(out.inputTokens).toBe(3);
  });
  test("LLM reports HTML responses with a base-URL hint", async () => {
    const prev = process.env.EASYDEV_ZEN_URL;
    process.env.EASYDEV_ZEN_URL = `${base}/html-site`;
    try {
      const llm = new LLM("zen/auto", {} as never);
      await expect(llm.chat([{ role: "user", content: "hi" }], [])).rejects.toThrow(/HTML|Check the base URL/);
    } finally { if (prev === undefined) delete process.env.EASYDEV_ZEN_URL; else process.env.EASYDEV_ZEN_URL = prev; }
  });
});
