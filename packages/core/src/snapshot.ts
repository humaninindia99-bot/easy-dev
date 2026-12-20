// Git-based snapshots for undo/redo/revert. Uses a shadow index so the
// user's staging area is never touched.
import { existsSync, mkdirSync } from "node:fs";
import { join } from "node:path";
import { dataDir } from "./config.ts";

async function git(root: string, args: string[], env: Record<string, string> = {}): Promise<{ code: number; out: string }> {
  const proc = Bun.spawn(["git", ...args], { cwd: root, stdout: "pipe", stderr: "pipe", env: { ...process.env, ...env } });
  const out = await new Response(proc.stdout).text();
  await new Response(proc.stderr).text();
  return { code: await proc.exited, out: out.trim() };
}
export async function isGitRepo(root: string): Promise<boolean> { return (await git(root, ["rev-parse", "--is-inside-work-tree"])).code === 0; }

export class Snapshots {
  private stack: string[] = []; private redoStack: string[] = [];
  constructor(private root: string) {}
  private indexEnv(): Record<string, string> {
    const dir = join(dataDir(), "snapshots"); mkdirSync(dir, { recursive: true });
    return { GIT_INDEX_FILE: join(dir, Buffer.from(this.root).toString("hex").slice(0, 32) + ".index") };
  }
  async track(): Promise<string | undefined> {
    if (!(await isGitRepo(this.root))) return undefined;
    const env = this.indexEnv();
    await git(this.root, ["add", "-A"], env);
    const tree = await git(this.root, ["write-tree"], env);
    if (tree.code !== 0) return undefined;
    const commit = await git(this.root, ["commit-tree", tree.out, "-m", "easydev snapshot"], { ...env, GIT_AUTHOR_NAME: "easydev", GIT_AUTHOR_EMAIL: "easydev@local", GIT_COMMITTER_NAME: "easydev", GIT_COMMITTER_EMAIL: "easydev@local" });
    if (commit.code === 0) { this.stack.push(commit.out); this.redoStack = []; return commit.out; }
    return undefined;
  }
  private async restore(hash: string): Promise<boolean> {
    const env = this.indexEnv();
    const read = await git(this.root, ["read-tree", hash], env);
    if (read.code !== 0) return false;
    const checkout = await git(this.root, ["checkout-index", "-f", "-a"], env);
    return checkout.code === 0;
  }
  async undo(): Promise<boolean> {
    const current = this.stack.pop(); if (!current) return false;
    const prev = this.stack[this.stack.length - 1];
    if (!prev) { this.stack.push(current); return false; }
    this.redoStack.push(current);
    return this.restore(prev);
  }
  async redo(): Promise<boolean> {
    const next = this.redoStack.pop(); if (!next) return false;
    this.stack.push(next);
    return this.restore(next);
  }
  async diff(hash?: string): Promise<string> {
    if (!(await isGitRepo(this.root))) return "";
    const tracked = await git(this.root, ["diff", hash ?? "HEAD"]);
    let out = tracked.code === 0 ? tracked.out : (await git(this.root, ["diff"])).out;
    if (!hash) {
      // Untracked files (new files the agent created) are not in `git diff`.
      const untracked = (await git(this.root, ["ls-files", "--others", "--exclude-standard"])).out
        .split("\n").filter(Boolean).slice(0, 50);
      for (const file of untracked) {
        let body = "";
        try {
          const text = await Bun.file(join(this.root, file)).text();
          body = text.split("\n").slice(0, 200).map((l) => "+" + l).join("\n");
        } catch { body = "+(binary or unreadable)"; }
        out += `${out ? "\n" : ""}diff --git a/${file} b/${file}\nnew file\n--- /dev/null\n+++ b/${file}\n${body}`;
      }
    }
    return out;
  }
}
export async function initAgentsFile(root: string): Promise<string> {
  const path = join(root, "AGENTS.md");
  if (existsSync(path)) return "AGENTS.md already exists";
  const files = existsSync(join(root, "package.json")) ? "Node/Bun project (package.json present)." : "See README for project overview.";
  await Bun.write(path, `# AGENTS.md\n\n${files}\n\n## Commands\n- Test: (fill in)\n- Build: (fill in)\n\n## Conventions\n- Match existing code style.\n- Run tests before finishing.\n`);
  return `Created ${path}`;
}
