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
export class PermissionGate {
  private always = new Set<string>();
  constructor(private rules: RuleSet, private root: string,
    private ask?: (tool: string, target: string) => Promise<"once" | "always" | "reject">) {}
  async check(tool: string, target = "", pathArg?: string): Promise<{ ok: boolean; reason?: string }> {
    if (pathArg) {
      const abs = resolve(this.root, pathArg);
      if (abs !== resolve(this.root) && !abs.startsWith(resolve(this.root) + sep)) {
        const d = evaluate(this.rules, "external_directory", abs);
        if (d === "deny") return { ok: false, reason: `Path outside project root denied: ${pathArg}` };
        if (d === "ask" && !(await this.prompt("external_directory", abs))) return { ok: false, reason: "User rejected access outside project root" };
      }
    }
    const key = `${tool}:${target}`;
    if (this.always.has(key) || this.always.has(tool)) return { ok: true };
    const decision = evaluate(this.rules, tool, target);
    if (decision === "allow") return { ok: true };
    if (decision === "deny") return { ok: false, reason: `Permission denied by config: ${tool} ${target}` };
    if (await this.prompt(tool, target)) return { ok: true };
    return { ok: false, reason: `User rejected: ${tool} ${target}` };
  }
  private async prompt(tool: string, target: string): Promise<boolean> {
    if (!this.ask) return false; // headless: ask = deny unless --auto
    const answer = await this.ask(tool, target);
    if (answer === "always") { this.always.add(`${tool}:${target}`); return true; }
    return answer === "once";
  }
}
export const PLAN_PERMISSIONS: RuleSet = { edit: "ask", write: "ask", multiedit: "ask", patch: "ask", bash: { "*": "ask", "git status*": "allow", "git diff*": "allow", "git log*": "allow", "ls*": "allow", "cat *": "allow" } };
export const BUILD_PERMISSIONS: RuleSet = { "*": "allow", bash: { "*": "allow", "rm -rf *": "ask", "sudo *": "ask", "git push*": "ask" }, external_directory: "ask" };
