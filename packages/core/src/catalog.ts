// Slash-command catalog: the single source of truth for what Easy Dev
// supports in the TUI, what exists only as a CLI command today, and what is
// planned. Keep `implemented` in sync with packages/tui SLASH_COMMANDS
// (core cannot import the TUI). Status meanings:
//   implemented — handled by the TUI (or, for prompt commands, by the
//                 custom-command path shared by TUI + `easydev run`)
//   cli-only    — works via the CLI equivalent in `cli`; the slash form is
//                 not wired into the TUI yet
//   planned     — not implemented anywhere yet (see TODO.md)
export type SlashStatus = "implemented" | "cli-only" | "planned";
export interface SlashCommand {
  name: string;
  aliases?: string[];
  description: string;
  usage?: string;
  status: SlashStatus;
  /** CLI equivalent, when one exists. */
  cli?: string;
  /** Where the convention comes from. */
  origin: "opencode" | "claude-code" | "codex" | "easydev";
}

export const SLASH_COMMANDS_CATALOG: SlashCommand[] = [
  // --- Implemented in the TUI today ---
  { name: "help", description: "List slash commands and keys", status: "implemented", cli: "easydev commands", origin: "opencode" },
  { name: "init", description: "Generate AGENTS.md for this project", status: "implemented", origin: "opencode" },
  { name: "models", description: "List available provider/model pairs", status: "implemented", cli: "easydev models", origin: "opencode" },
  { name: "agents", description: "List primary agents and subagents", status: "implemented", cli: "easydev agent list", origin: "claude-code" },
  { name: "sessions", aliases: ["resume"], description: "Resume a previous session (picker)", status: "implemented", cli: "easydev session list", origin: "opencode" },
  { name: "new", description: "Start a new session", status: "implemented", origin: "opencode" },
  { name: "undo", description: "Undo last snapshot (git shadow index)", status: "implemented", origin: "opencode" },
  { name: "redo", description: "Redo an undone snapshot", status: "implemented", origin: "opencode" },
  { name: "compact", description: "Summarize the session into a fresh one", status: "implemented", origin: "opencode" },
  { name: "share", description: "Create a read-only share link (own server)", status: "implemented", cli: "easydev session share <id>", origin: "opencode" },
  { name: "unshare", description: "Revoke the share link", status: "implemented", cli: "easydev session unshare <id>", origin: "opencode" },
  { name: "export", description: "Export the session as markdown", usage: "/export", status: "implemented", cli: "easydev export <id> [--markdown]", origin: "opencode" },
  { name: "themes", description: "Cycle TUI themes", status: "implemented", origin: "opencode" },
  { name: "editor", description: "Compose the prompt in $EDITOR", status: "implemented", origin: "opencode" },
  { name: "details", description: "Toggle tool-call details", status: "implemented", origin: "opencode" },
  { name: "thinking", description: "Toggle thinking display", status: "implemented", origin: "opencode" },
  { name: "connect", description: "How to connect a provider (auth login)", status: "implemented", cli: "easydev auth login <provider>", origin: "opencode" },
  { name: "exit", aliases: ["quit"], description: "Exit the TUI", status: "implemented", origin: "opencode" },
  // --- Built-in prompt commands (custom-command path: TUI + run) ---
  { name: "review", description: "Review the working-tree diff for bugs", usage: "/review [focus]", status: "implemented", cli: 'easydev run "/review"', origin: "codex" },
  { name: "security-review", description: "Security review of the working-tree diff", usage: "/security-review [focus]", status: "implemented", cli: 'easydev run "/security-review"', origin: "claude-code" },
  { name: "commit", description: "Stage and commit with a generated message", usage: "/commit [hint]", status: "implemented", cli: 'easydev run "/commit"', origin: "claude-code" },
  // --- Also wired into the TUI (same helpers as the CLI) ---
  { name: "diff", description: "Show working-tree diff incl. untracked files", status: "implemented", cli: "easydev diff", origin: "codex" },
  { name: "doctor", description: "Diagnose install, config, providers, MCP, skills", status: "implemented", cli: "easydev doctor", origin: "claude-code" },
  { name: "status", description: "Project, git, model, agents, MCP, latest session", status: "implemented", cli: "easydev status", origin: "codex" },
  { name: "cost", aliases: ["usage"], description: "Token usage and cost across sessions", status: "implemented", cli: "easydev cost", origin: "claude-code" },
  { name: "tools", description: "List built-in tools", status: "implemented", cli: "easydev tools", origin: "easydev" },
  { name: "skills", description: "List discovered skills", status: "implemented", cli: "easydev skills list", origin: "claude-code" },
  { name: "mcp", description: "List/add/enable/disable/remove MCP servers", status: "implemented", cli: "easydev mcp list", origin: "claude-code" },
  { name: "permissions", aliases: ["approvals"], description: "Show effective permission rules for an agent", status: "implemented", cli: "easydev permissions [--agent plan]", origin: "claude-code" },
  { name: "config", description: "Show effective config (secrets redacted)", status: "implemented", cli: "easydev config", origin: "claude-code" },
  { name: "commands", description: "List slash + custom + built-in prompt commands", status: "implemented", cli: "easydev commands", origin: "easydev" },
  // --- Planned (honest gaps, see TODO.md / docs/FEATURE-MATRIX.md) ---
  { name: "clear", description: "Clear the screen and start a fresh session (= /new)", status: "implemented", origin: "claude-code" },
  { name: "memory", description: "View/edit AGENTS.md memory files", status: "planned", origin: "claude-code" },
  { name: "hooks", description: "Manage lifecycle hooks from config", status: "planned", origin: "claude-code" },
  { name: "add-dir", description: "Add an extra working directory", status: "planned", origin: "claude-code" },
  { name: "vim", description: "Vim editing mode in the TUI", status: "planned", origin: "claude-code" },
  { name: "statusline", description: "Custom status line", status: "planned", origin: "claude-code" },
  { name: "mention", description: "Fuzzy @file/@agent mention picker (type @ in the prompt)", status: "implemented", origin: "codex" },
  { name: "feedback", aliases: ["bug"], description: "File feedback/bug report", status: "planned", origin: "codex" },
];

export function findSlashCommand(name: string): SlashCommand | undefined {
  const n = name.replace(/^\//, "").toLowerCase();
  return SLASH_COMMANDS_CATALOG.find((c) => c.name === n || c.aliases?.includes(n));
}

export function formatSlashCatalog(commands: SlashCommand[] = SLASH_COMMANDS_CATALOG): string {
  const lines: string[] = [];
  for (const status of ["implemented", "cli-only", "planned"] as SlashStatus[]) {
    lines.push(`## ${status}`);
    for (const c of commands.filter((x) => x.status === status))
      lines.push(`/${c.name}${c.aliases?.length ? ` (/${c.aliases.join(", /")})` : ""}\t${c.description}${c.cli ? `\t[${c.cli}]` : ""}`);
  }
  return lines.join("\n");
}
