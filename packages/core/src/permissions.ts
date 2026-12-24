import { resolve, sep } from "node:path";
export type Decision = "allow" | "ask" | "deny";
export type RuleSet = Record<string, Decision | Record<string, Decision>>;

export function globMatch(pattern: string, value: string): boolean {
  const re = new RegExp("^" + pattern.split("*").map((s) => s.replace(/[.+?^${}()|[\]\\]/g, "\\$&")).join(".*") + "$");
  return re.test(value);
}
/** Evaluate rules: last matching pattern wins; default allow for read tools, ask for bash/edit. */
export function evaluate(rules: RuleSet, tool: string, target = ""): Decision {
  const rule = rules[tool] ?? rules["*"];
  if (rule === undefined) return ["bash", "edit", "write", "multiedit", "patch"].includes(tool) ? "ask" : "allow";
  if (typeof rule === "string") return rule;
  let decision: Decision = "ask"; let best = -1;
  for (const [pattern, d] of Object.entries(rule))
    if (globMatch(pattern, target) && pattern.length >= best) { decision = d; best = pattern.length; }
  return decision;
}
export type AskFn = (tool: string, target: string, detail?: string) => Promise<"once" | "always" | "reject">;
export class PermissionGate {
  private always = new Set<string>();
  constructor(private rules: RuleSet, private root: string,
    private ask?: AskFn, private signal?: AbortSignal) {}
  async check(tool: string, target = "", pathArg?: string, detail?: string): Promise<{ ok: boolean; reason?: string }> {
    if (this.signal?.aborted) return { ok: false, reason: "Interrupted" };
    if (pathArg) {
      const abs = resolve(this.root, pathArg);
      if (abs !== resolve(this.root) && !abs.startsWith(resolve(this.root) + sep)) {
        const d = evaluate(this.rules, "external_directory", abs);
        if (d === "deny") return { ok: false, reason: `Path outside project root denied: ${pathArg}` };
        if (d === "ask" && !(await this.prompt("external_directory", abs, detail))) return { ok: false, reason: "User rejected access outside project root" };
      }
    }
    const key = `${tool}:${target}`;
    if (this.always.has(key) || this.always.has(tool)) return { ok: true };
    const decision = evaluate(this.rules, tool, target);
    if (decision === "allow") return { ok: true };
    if (decision === "deny") return { ok: false, reason: `Permission denied by config: ${tool} ${target}` };
    if (await this.prompt(tool, target, detail)) return { ok: true };
    return { ok: false, reason: `User rejected: ${tool} ${target}` };
  }
  private async prompt(tool: string, target: string, detail?: string): Promise<boolean> {
    if (!this.ask) return false; // headless: ask = deny unless --auto
    if (this.signal?.aborted) return false;
    // Esc/abort while the approval card is open rejects immediately instead
    // of leaving the run parked on a prompt nobody will answer.
    const answer = this.signal
      ? await Promise.race([this.ask(tool, target, detail),
          new Promise<"reject">((res) => this.signal!.addEventListener("abort", () => res("reject"), { once: true }))])
      : await this.ask(tool, target, detail);
    if (answer === "always") { this.always.add(`${tool}:${target}`); return true; }
    return answer === "once";
  }
}
export const PLAN_PERMISSIONS: RuleSet = { edit: "ask", write: "ask", multiedit: "ask", patch: "ask", bash: { "*": "ask", "git status*": "allow", "git diff*": "allow", "git log*": "allow", "ls*": "allow", "pwd": "allow", "cat *": "allow" } };
// Build asks before file changes (with a diff preview) and before shell
// commands, except a small read-only allow-list. `--auto` / config rules
// (permission: {edit:"allow", bash:"allow"}) restore the old no-prompt flow.
const SAFE_BASH: Record<string, Decision> = { "*": "ask", "git status*": "allow", "git diff*": "allow",
  "git log*": "allow", "ls*": "allow", "pwd": "allow", "cat *": "allow", "echo *": "allow" };
export const BUILD_PERMISSIONS: RuleSet = { "*": "allow", edit: "ask", write: "ask", multiedit: "ask", patch: "ask",
  bash: { ...SAFE_BASH, "rm -rf *": "ask", "sudo *": "ask", "git push*": "ask" }, external_directory: "ask" };
