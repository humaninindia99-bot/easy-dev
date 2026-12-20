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
});
afterAll(() => stop?.());
