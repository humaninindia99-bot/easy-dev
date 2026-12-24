import { describe, expect, test, afterAll } from "bun:test";
import { mkdtempSync, writeFileSync, mkdirSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { startServer } from "../packages/server/src/index.ts";
import { EasyDevClient, NOT_API_MESSAGE } from "../packages/sdk/src/index.ts";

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
  test("health + git/file/terminal endpoints (mobile)", async () => {
    const dir = mkdtempSync(join(tmpdir(), "easydev-git-"));
    const bare = mkdtempSync(join(tmpdir(), "easydev-bare-"));
    const sh = async (cmd: string, cwd = dir) => {
      const proc = Bun.spawn(["bash", "-lc", cmd], { cwd, stdout: "pipe", stderr: "pipe" });
      const [out, err, code] = await Promise.all([new Response(proc.stdout).text(), new Response(proc.stderr).text(), proc.exited]);
      if (code !== 0) throw new Error(`${cmd}: ${err}${out}`);
      return out;
    };
    await sh("git init -q -b main && git config user.email t@t.t && git config user.name t");
    await sh("git init -q --bare .", bare);
    mkdirSync(join(dir, "src"));
    writeFileSync(join(dir, "src/app.ts"), "export const needle = 1;\n");
    await sh("git add -A && git commit -qm init");
    await sh(`git remote add origin "${bare.replaceAll("\\","/")}"`);
    writeFileSync(join(dir, "src/app.ts"), "export const needle = 2;\n");
    const started = await startServer({ directory: dir, port: 0 });
    try {
      const client = new EasyDevClient(started.url);
      expect(await client.testConnection()).toMatchObject({ ok: true });
      const status = await client.gitStatus();
      expect(status.branch).toBe("main"); expect(status.clean).toBe(false);
      expect(status.files.map((f) => f.path)).toContain("src/app.ts");
      expect((await client.gitDiff()).diff).toContain("needle = 2");
      expect((await client.gitBranches()).current).toBe("main");
      const tree = await client.fileTree(".", 2) as { entries: { name: string; children?: { name: string }[] }[] };
      expect(tree.entries.find((e) => e.name === "src")?.children?.map((c) => c.name)).toContain("app.ts");
      expect((await client.fileRead("src/app.ts")).content).toContain("needle");
      expect((await client.grep("needle")).matches[0]).toMatchObject({ file: "src/app.ts", line: 1 });
      expect((await client.glob("src/**/*.ts")).files).toContain("src/app.ts");
      const term = await client.terminalExec("echo hello-term", { auto: true });
      expect(term).toMatchObject({ code: 0 }); expect(term.stdout).toContain("hello-term");
      const sse = await fetch(`${started.url}/terminal/exec`, { method: "POST",
        headers: { "content-type": "application/json", accept: "text/event-stream" },
        body: JSON.stringify({ command: "echo streamed", auto: true }) }).then((r) => r.text());
      expect(sse).toContain("event: stdout"); expect(sse).toContain("streamed"); expect(sse).toContain("event: exit");
      const commit = await client.gitCommit("second", { all: true, auto: true });
      expect(commit.ok).toBe(true); expect(commit.hash.length).toBeGreaterThan(3);
      expect((await client.gitStatus()).clean).toBe(true);
      expect((await client.gitPush({ auto: true })).ok).toBe(true);
      // path traversal + permission deny
      const esc = await fetch(`${started.url}/file/read?path=${encodeURIComponent("../etc/passwd")}`);
      expect(esc.status).toBe(403);
    } finally { started.stop(); }
  });
  test("HTML instead of JSON gives the clear not-an-API error", async () => {
    const html = Bun.serve({ port: 0, fetch: () => new Response("<!doctype html><h1>hi</h1>", { headers: { "content-type": "text/html" } }) });
    try {
      const client = new EasyDevClient(`http://127.0.0.1:${html.port}`);
      await expect(client.testConnection()).rejects.toThrow(NOT_API_MESSAGE);
      await expect(client.sessions()).rejects.toThrow("not an Easy Dev API (got HTML)");
    } finally { html.stop(); }
  });

  test("abort cancels a prompt parked on a permission card", async () => {
    const started = await startServer({ directory: root, port: 0 });
    try {
      const client = new EasyDevClient(started.url);
      const session = await client.createSession({ model: "mock/mock-1", agent: "plan" });
      const promptPromise = fetch(`${started.url}/session/${session.id}/message`, { method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ text: "create file abort-me.txt with content x", agent: "plan", auto: false }) })
        .then((r) => r.json()) as Promise<{ aborted?: boolean; content: string }>;
      let pending: unknown[] = [];
      for (let i = 0; i < 50 && !pending.length; i++) {
        pending = await fetch(`${started.url}/permission`).then((r) => r.json()) as unknown[];
        if (!pending.length) await Bun.sleep(50);
      }
      expect(pending.length).toBe(1);
      const aborted = await fetch(`${started.url}/session/${session.id}/abort`, { method: "POST" })
        .then((r) => r.json()) as { ok: boolean; aborted: boolean };
      expect(aborted).toMatchObject({ ok: true, aborted: true });
      const result = await promptPromise;
      expect(result.aborted).toBe(true);
      expect(await fetch(`${started.url}/permission`).then((r) => r.json())).toEqual([]);
      // second abort with nothing running reports honestly
      const again = await fetch(`${started.url}/session/${session.id}/abort`, { method: "POST" })
        .then((r) => r.json()) as { aborted: boolean };
      expect(again.aborted).toBe(false);
    } finally { started.stop(); }
  });
  test("refuses non-loopback bind without a password; /config redacts secrets", async () => {
    await expect(startServer({ directory: root, port: 0, hostname: "0.0.0.0" }))
      .rejects.toThrow("without a password");
    const started = await startServer({ directory: root, port: 0 });
    try {
      const cfg = await fetch(`${started.url}/config`).then((r) => r.text());
      expect(cfg).not.toContain("edz_");
    } finally { started.stop(); }
  });

});
afterAll(() => stop?.());
