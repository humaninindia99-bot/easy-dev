import { describe, expect, test, afterAll } from "bun:test";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { startServer } from "../packages/server/src/index.ts";
import { EasyDevClient } from "../packages/sdk/src/index.ts";

const root = mkdtempSync(join(tmpdir(), "easydev-server-"));
process.env.XDG_DATA_HOME = join(root, "data");
let stop: () => void;
describe("server + sdk", () => {
  test("health, session, prompt via mock, share, openapi", async () => {
    const started = await startServer({ directory: root, port: 0 });
    stop = started.stop;
    const client = new EasyDevClient(started.url);
    expect((await client.health()).healthy).toBe(true);
    const session = await client.createSession({ model: "mock/mock-1" });
    const result = await client.prompt(session.id, "create file via-server.txt with content ok");
    expect(result.content).toContain("Done");
    const share = await client.share(session.id);
    const shared = await fetch(`${started.url}/share/${share.shareID}`).then((r) => r.json()) as { messages: unknown[] };
    expect(shared.messages.length).toBeGreaterThan(0);
    const doc = await fetch(`${started.url}/doc`).then((r) => r.json()) as { openapi: string };
    expect(doc.openapi).toBe("3.1.0");
    const agents = await client.agents() as { name: string }[];
    expect(agents.map((a) => a.name)).toContain("plan");
  });
  test("CORS preflight + remote permission approval (mobile)", async () => {
    const started = await startServer({ directory: root, port: 0 });
    try {
      const pre = await fetch(`${started.url}/session`, { method: "OPTIONS",
        headers: { origin: "https://localhost", "access-control-request-method": "POST" } });
      expect(pre.status).toBe(204);
      expect(pre.headers.get("access-control-allow-origin")).toBe("*");
      const client = new EasyDevClient(started.url);
      const session = await client.createSession({ model: "mock/mock-1", agent: "plan" });
      const promptPromise = fetch(`${started.url}/session/${session.id}/message`, { method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ text: "create file mobile-perm.txt with content approved", agent: "plan", auto: false }) })
        .then((r) => r.json()) as Promise<{ content: string }>;
      let pending: { id: string; tool: string }[] = [];
      for (let i = 0; i < 50 && !pending.length; i++) {
        pending = await fetch(`${started.url}/permission`).then((r) => r.json()) as typeof pending;
        if (!pending.length) await Bun.sleep(50);
      }
      expect(pending.length).toBe(1);
      expect(pending[0].tool).toBe("edit");
      const answered = await fetch(`${started.url}/permission/${pending[0].id}`, { method: "POST",
        headers: { "content-type": "application/json" }, body: JSON.stringify({ reply: "once" }) })
        .then((r) => r.json()) as { ok: boolean };
      expect(answered.ok).toBe(true);
      const result = await promptPromise;
      expect(result.content).toContain("Done");
      expect(await Bun.file(join(root, "mobile-perm.txt")).text()).toContain("approved");
    } finally { started.stop(); }
  });
});
afterAll(() => stop?.());
