const API_BASE_KEY = 'easydev-api-base';
const DEFAULT_API_BASE = 'http://localhost:8000';

function normalizeBase(url: string): string {
  return url.trim().replace(/\/+$/, '');
}

/** Backend base URL: Settings override (localStorage) > build-time env > localhost. */
export function getApiBase(): string {
  try {
    const saved = localStorage.getItem(API_BASE_KEY);
    if (saved && saved.trim()) return normalizeBase(saved);
  } catch { /* localStorage unavailable */ }
  const env = import.meta.env.VITE_API_BASE_URL as string | undefined;
  if (env && env.trim()) return normalizeBase(env);
  return DEFAULT_API_BASE;
}

/** Persist a backend base URL override; pass '' to clear it. */
export function setApiBase(url: string): void {
  try {
    if (url.trim()) localStorage.setItem(API_BASE_KEY, normalizeBase(url));
    else localStorage.removeItem(API_BASE_KEY);
  } catch { /* localStorage unavailable */ }
}

/** @deprecated Prefer getApiBase() so Settings changes take effect without reload. */
export const API_BASE = getApiBase();

export interface Provider { id: string; name: string; kind: 'ai' | 'service'; auth_types: string[]; base_url?: string; models_hint?: string[] }
export interface Account { id: string; provider_id: string; label: string; auth_type?: string; base_url?: string; priority?: number; enabled?: boolean; status?: string; health?: string; last_success_at?: string; [k: string]: unknown }
export interface Agent { id: string; name: string; role?: string; account_id?: string | null; model?: string | null; instructions?: string; enabled?: boolean; status?: string; [k: string]: unknown }
export interface Task { id: string; title: string; description?: string; status?: string; agent_id?: string | null; assigned_agent_id?: string | null; priority?: string; output?: string; [k: string]: unknown }
export interface Message { id: string; from_agent_id?: string; to_agent_id?: string; task_id?: string; body: string; kind?: string; created_at?: string }
export interface EventItem { id: string; type?: string; event_type?: string; message?: string; payload?: unknown; created_at?: string; [k: string]: unknown }
export interface Integration { id: string; kind: string; label: string; base_url?: string; status?: string; external_account_id?: string; [k: string]: unknown }
export interface Skill { id: string; name: string; description?: string; content?: string; enabled?: boolean; catalog_id?: string; [k: string]: unknown }
export interface SkillCatalogEntry { id: string; catalog_id?: string; name: string; description?: string; [k: string]: unknown }
export interface HookPreset { preset_id: string; name: string; event: string; action: string; pattern?: string | null; description: string; installed: boolean }
export interface Hook { id: string; event: string; action: string; pattern?: string; enabled?: boolean; [k: string]: unknown }
export interface MemoryItem { id: string; scope: string; title: string; content: string; project_id?: string; agent_id?: string; tags?: string[]; created_at?: string; [k: string]: unknown }
export interface Analytics { tasks_by_status?: Record<string, number>; events_by_type?: Record<string, number>; accounts_by_provider?: Record<string, number>; agents?: number; failovers?: number; messages?: number; [k: string]: unknown }
export interface Workflow { id: string; name: string; steps?: { agent_role?: string; title?: string }[]; [k: string]: unknown }
export interface McpTool { name: string; description?: string; inputSchema?: unknown; [k: string]: unknown }
export interface McpServer { id: string; name: string; command?: string; args?: string[] | string; enabled?: boolean; [k: string]: unknown }
export interface SshServer { id: string; label: string; host: string; port?: number; username?: string; allowed_paths?: string[]; [k: string]: unknown }
export interface User { id?: string; email?: string; name?: string; [k: string]: unknown }
export interface AuthResult { token?: string; access_token?: string; session_token?: string; user?: User; [k: string]: unknown }
export interface Workspace { id: string; name: string; [k: string]: unknown }
export interface Project { id: string; name: string; workspace_id?: string; path?: string; repo_url?: string; status?: string; [k: string]: unknown }
export interface Approval { id: string; kind?: string; title?: string; description?: string; status?: string; payload?: unknown; created_at?: string; [k: string]: unknown }
export interface FileChange { id: string; path?: string; status?: string; diff?: string; content?: string; agent_id?: string; created_at?: string; [k: string]: unknown }
export interface UsageRecord { id?: string; account_id?: string; provider_id?: string; model?: string; tokens?: number; input_tokens?: number; output_tokens?: number; cost?: number; created_at?: string; [k: string]: unknown }
export interface AuditLog { id?: string; action?: string; actor?: string; detail?: string; created_at?: string; [k: string]: unknown }
export interface Settings { auto_failover?: boolean; routing_strategy?: string; [k: string]: unknown }
export interface ToolCall { name: string; args?: unknown; arguments?: unknown; result?: unknown; result_summary?: string; [k: string]: unknown }
export interface CodingSession { id: string; title?: string; project_id?: string; agent_id?: string; account_id?: string; model?: string; root?: string; status?: string; archived?: boolean; created_at?: string; updated_at?: string; [k: string]: unknown }
export interface SessionMessage { id: string; session_id?: string; role: string; content?: string; tool_calls?: ToolCall[] | string; tool_results?: unknown; diff?: string; modified_files?: string[]; account_id?: string; model?: string; created_at?: string; [k: string]: unknown }
export interface SessionReply { reply?: string; content?: string; tool_calls?: ToolCall[]; modified_files?: string[]; diff?: string; account_id?: string; model?: string; failovers?: unknown[]; [k: string]: unknown }
export interface SessionStreamEvent { type: string; token?: string; content?: string; tool_call?: ToolCall; tool_result?: unknown; name?: string; args?: unknown; result_summary?: string; reply?: string; diff?: string; modified_files?: string[]; account_id?: string; model?: string; failovers?: unknown[]; error?: string; detail?: string; [k: string]: unknown }
export type RoutingStrategy = 'priority' | 'cheapest' | 'capability' | 'fastest' | 'context' | 'balanced';

/** Unwrap list endpoints that may return an array or {items|results|data: []}. */
export function asList<T>(v: unknown): T[] {
  if (Array.isArray(v)) return v as T[];
  if (v && typeof v === 'object') {
    const o = v as Record<string, unknown>;
    for (const k of ['items', 'results', 'data', 'records', 'logs']) if (Array.isArray(o[k])) return o[k] as T[];
  }
  return [];
}

const SESSION_KEY = 'easydev-session';
export function getSessionToken(): string {
  try { return localStorage.getItem(SESSION_KEY) ?? ''; } catch { return ''; }
}
export function setSessionToken(token: string): void {
  try {
    if (token) localStorage.setItem(SESSION_KEY, token);
    else localStorage.removeItem(SESSION_KEY);
  } catch { /* unavailable */ }
}
export function extractToken(r: AuthResult): string {
  return r.token ?? r.access_token ?? r.session_token ?? '';
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${getApiBase()}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(getSessionToken() ? { Authorization: `Bearer ${getSessionToken()}` } : {}),
      ...(init?.headers ?? {}),
    },
  });
  if (!res.ok) {
    let detail = `${res.status} ${res.statusText}`;
    try { const j = (await res.json()) as { detail?: string }; if (j.detail) detail = j.detail; } catch { /* keep */ }
    throw new Error(detail);
  }
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}
const post = <T,>(path: string, body: unknown) => request<T>(path, { method: 'POST', body: JSON.stringify(body) });
const del = <T,>(path: string) => request<T>(path, { method: 'DELETE' });
const patch = <T,>(path: string, body: unknown) => request<T>(path, { method: 'PATCH', body: JSON.stringify(body) });

export const api = {
  health: () => request<{ status: string; version: string }>('/health'),
  providers: () => request<Provider[]>('/api/providers'),
  accounts: () => request<Account[]>('/api/accounts'),
  createAccount: (b: Record<string, unknown>) => post<Account>('/api/accounts', b),
  testAccount: (id: string) => post<{ ok: boolean; detail: string; models: string[] }>(`/api/accounts/${id}/test`, {}),
  patchAccount: (id: string, b: Record<string, unknown>) => patch<Account>(`/api/accounts/${id}`, b),
  deleteAccount: (id: string) => request<void>(`/api/accounts/${id}`, { method: 'DELETE' }),
  agents: () => request<Agent[]>('/api/agents'),
  createAgent: (b: Record<string, unknown>) => post<Agent>('/api/agents', b),
  patchAgent: (id: string, b: Record<string, unknown>) => patch<Agent>(`/api/agents/${id}`, b),
  tasks: () => request<Task[]>('/api/tasks'),
  createTask: (b: Record<string, unknown>) => post<Task>('/api/tasks', b),
  runTask: (id: string) => post<{ status: string; account_id?: string; output?: string; events?: EventItem[] }>(`/api/tasks/${id}/run`, {}),
  delegateTask: (id: string, to_agent_id: string, note: string) => post<Task>(`/api/tasks/${id}/delegate`, { to_agent_id, note }),
  messages: () => request<Message[]>('/api/messages'),
  createMessage: (b: Record<string, unknown>) => post<Message>('/api/messages', b),
  events: (limit = 100) => request<EventItem[]>(`/api/events?limit=${limit}`),
  integrations: () => request<Integration[]>('/api/integrations'),
  createIntegration: (b: Record<string, unknown>) => post<Integration>('/api/integrations', b),
  testIntegration: (id: string) => post<{ ok: boolean; detail: string }>(`/api/integrations/${id}/test`, {}),
  skills: () => request<Skill[]>('/api/skills'),
  createSkill: (b: Record<string, unknown>) => post<Skill>('/api/skills', b),
  assignSkill: (id: string, agent_id: string) => post<unknown>(`/api/skills/${id}/assign`, { agent_id }),
  mcpServers: () => request<McpServer[]>('/api/mcp-servers'),
  createMcp: (b: Record<string, unknown>) => post<McpServer>('/api/mcp-servers', b),
  sshServers: () => request<SshServer[]>('/api/ssh-servers'),
  createSsh: (b: Record<string, unknown>) => post<SshServer>('/api/ssh-servers', b),
  workspaceTree: (root = '.') => request<unknown>(`/api/workspace/tree?root=${encodeURIComponent(root)}`),
  readFile: (path: string) => post<{ path: string; content: string }>('/api/workspace/file', { path }),
  writeFile: (path: string, content: string) => post<unknown>('/api/workspace/file', { path, content }),
  terminalRun: (command: string, approved: boolean) =>
    post<{ ok?: boolean; stdout?: string; stderr?: string; exit_code?: number; detail?: string }>('/api/terminal/run', { command, approved }),
  // Phases 5-9
  skillCatalog: () => request<SkillCatalogEntry[]>('/api/skills/catalog'),
  installSkill: (b: Record<string, unknown>) => post<Skill>('/api/skills/install', b),
  patchSkill: (id: string, b: Record<string, unknown>) => patch<Skill>(`/api/skills/${id}`, b),
  deleteSkill: (id: string) => del<void>(`/api/skills/${id}`),
  mcpTools: (id: string) => post<{ tools?: McpTool[] } | McpTool[]>(`/api/mcp-servers/${id}/tools`, {}),
  mcpCall: (id: string, tool: string, args: Record<string, unknown>) =>
    post<unknown>(`/api/mcp-servers/${id}/call`, { tool, arguments: args }),
  hooks: () => request<Hook[]>('/api/hooks'),
  createHook: (b: Record<string, unknown>) => post<Hook>('/api/hooks', b),
  deleteHook: (id: string) => del<void>(`/api/hooks/${id}`),
  hookPresets: () => request<HookPreset[]>('/api/hooks/presets'),
  installHookPreset: (preset_id: string) => post<Hook>('/api/hooks/install-preset', { preset_id }),
  sshExec: (id: string, command: string, approved: boolean) =>
    post<{ ok?: boolean; stdout?: string; stderr?: string; exit_code?: number; detail?: string }>(`/api/ssh-servers/${id}/exec`, { command, approved }),
  memory: () => request<MemoryItem[]>('/api/memory'),
  searchMemory: (q: string, scope?: string) =>
    request<MemoryItem[]>(`/api/memory/search?q=${encodeURIComponent(q)}${scope ? `&scope=${encodeURIComponent(scope)}` : ''}`),
  createMemory: (b: Record<string, unknown>) => post<MemoryItem>('/api/memory', b),
  deleteMemory: (id: string) => del<void>(`/api/memory/${id}`),
  analytics: () => request<Analytics>('/api/analytics'),
  workflows: () => request<Workflow[]>('/api/workflows'),
  createWorkflow: (b: Record<string, unknown>) => post<Workflow>('/api/workflows', b),
  runWorkflow: (id: string, goal: string) => post<unknown>(`/api/workflows/${id}/run`, { goal }),
  gitStatus: (root = '.') => request<unknown>(`/api/git/status?root=${encodeURIComponent(root)}`),
  gitLog: (root = '.', limit = 20) => request<unknown>(`/api/git/log?root=${encodeURIComponent(root)}&limit=${limit}`),
  gitDiff: (root = '.') => request<unknown>(`/api/git/diff?root=${encodeURIComponent(root)}`),
  gitCommit: (root: string, message: string, approved: boolean) =>
    post<unknown>('/api/git/commit', { root, message, approved }),
  pauseTask: (id: string) => post<Task>(`/api/tasks/${id}/pause`, {}),
  resumeTask: (id: string) => post<Task>(`/api/tasks/${id}/resume`, {}),
  cancelTask: (id: string) => post<Task>(`/api/tasks/${id}/cancel`, {}),
  oauthStart: (provider: string, clientId: string, redirectUri: string) =>
    request<{ provider: string; authorize_url: string; code_verifier: string; state: string }>(
      `/api/oauth/${provider}/start?client_id=${encodeURIComponent(clientId)}&redirect_uri=${encodeURIComponent(redirectUri)}`),
  retryTask: (id: string) => post<Task>(`/api/tasks/${id}/retry`, {}),
  // Platform rebuild (CONTRACT3)
  register: (b: { email: string; password: string; name?: string }) => post<AuthResult>('/api/auth/register', b),
  login: (b: { email: string; password: string }) => post<AuthResult>('/api/auth/login', b),
  me: () => request<User>('/api/auth/me'),
  logout: () => post<unknown>('/api/auth/logout', {}),
  workspaces: () => request<Workspace[] | { items: Workspace[] }>('/api/workspaces'),
  createWorkspace: (b: Record<string, unknown>) => post<Workspace>('/api/workspaces', b),
  projects: () => request<Project[] | { items: Project[] }>('/api/projects'),
  createProject: (b: Record<string, unknown>) => post<Project>('/api/projects', b),
  project: (id: string) => request<Project>(`/api/projects/${id}`),
  cloneProject: (id: string) => post<unknown>(`/api/projects/${id}/clone`, {}),
  approvals: () => request<Approval[] | { items: Approval[] }>('/api/approvals'),
  createApproval: (b: Record<string, unknown>) => post<Approval>('/api/approvals', b),
  approveApproval: (id: string) => post<Approval>(`/api/approvals/${id}/approve`, {}),
  rejectApproval: (id: string) => post<Approval>(`/api/approvals/${id}/reject`, {}),
  fileChanges: () => request<FileChange[] | { items: FileChange[] }>('/api/file-changes'),
  proposeFileChange: (b: { path: string; content: string; agent_id?: string }) =>
    post<FileChange>('/api/workspace/propose', b),
  applyFileChange: (id: string) => post<unknown>(`/api/file-changes/${id}/apply`, {}),
  rejectFileChange: (id: string) => post<unknown>(`/api/file-changes/${id}/reject`, {}),
  revertFileChange: (id: string) => post<unknown>(`/api/file-changes/${id}/revert`, {}),
  settings: () => request<Settings>('/api/settings'),
  patchSettings: (b: Partial<Settings>) => patch<Settings>('/api/settings', b),
  usage: () => request<UsageRecord[] | { items: UsageRecord[] }>('/api/usage'),
  auditLogs: () => request<AuditLog[] | { items: AuditLog[] }>('/api/audit-logs'),
  // Integrations explorer (Backend B)
  githubRepos: (id: string) => request<unknown>(`/api/integrations/${id}/github/repos`),
  githubBranches: (id: string, owner: string, repo: string) =>
    request<unknown>(`/api/integrations/${id}/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/branches`),
  githubPulls: (id: string, owner: string, repo: string) =>
    request<unknown>(`/api/integrations/${id}/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/pulls`),
  githubIssues: (id: string, owner: string, repo: string) =>
    request<unknown>(`/api/integrations/${id}/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/issues`),
  githubCommits: (id: string, owner: string, repo: string) =>
    request<unknown>(`/api/integrations/${id}/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/commits`),
  githubActions: (id: string) => request<unknown>(`/api/integrations/${id}/github/actions`),
  gitlabProjects: (id: string) => request<unknown>(`/api/integrations/${id}/gitlab/projects`),
  gitlabMergeRequests: (id: string, projectId: string) =>
    request<unknown>(`/api/integrations/${id}/gitlab/projects/${encodeURIComponent(projectId)}/merge_requests`),
  gitlabPipelines: (id: string, projectId: string) =>
    request<unknown>(`/api/integrations/${id}/gitlab/projects/${encodeURIComponent(projectId)}/pipelines`),
  gitlabBranches: (id: string, projectId: string) =>
    request<unknown>(`/api/integrations/${id}/gitlab/projects/${encodeURIComponent(projectId)}/branches`),
  cloudflareAccounts: (id: string) => request<unknown>(`/api/integrations/${id}/cloudflare/accounts`),
  cloudflareZones: (id: string) => request<unknown>(`/api/integrations/${id}/cloudflare/zones`),
  cloudflareDns: (id: string, zoneId: string) =>
    request<unknown>(`/api/integrations/${id}/cloudflare/zones/${encodeURIComponent(zoneId)}/dns_records`),
  cloudflareWorkers: (id: string) => request<unknown>(`/api/integrations/${id}/cloudflare/workers`),
  // Coding sessions (CONTRACT4)
  sessions: (q = '') => request<CodingSession[] | { items: CodingSession[] }>(`/api/sessions${q ? `?q=${encodeURIComponent(q)}` : ''}`),
  createSession: (b: Record<string, unknown>) => post<CodingSession>('/api/sessions', b),
  patchSession: (id: string, b: Record<string, unknown>) => patch<CodingSession>(`/api/sessions/${id}`, b),
  deleteSession: (id: string) => del<void>(`/api/sessions/${id}`),
  sessionMessages: (id: string) => request<SessionMessage[] | { items: SessionMessage[] }>(`/api/sessions/${id}/messages`),
  sendSessionMessage: (id: string, b: Record<string, unknown>) => post<SessionReply>(`/api/sessions/${id}/message`, b),
  cloudflarePages: (id: string) => request<unknown>(`/api/integrations/${id}/cloudflare/pages`),
};

export function connectEvents(onEvent: (e: EventItem) => void): WebSocket | null {
  try {
    const wsBase = getApiBase().replace(/^https:/i, 'wss:').replace(/^http:/i, 'ws:');
    const ws = new WebSocket(`${wsBase}/ws/events`);
    ws.onmessage = (ev) => { try { onEvent(JSON.parse(String(ev.data)) as EventItem); } catch { /* ignore */ } };
    return ws;
  } catch { return null; }
}

/** Stream a session message via SSE (POST + fetch reader). Throws if the
 *  stream endpoint is unavailable before any event, so callers can fall back. */
export async function streamSessionMessage(
  id: string, body: Record<string, unknown>,
  onEvent: (e: SessionStreamEvent) => void,
): Promise<SessionReply> {
  const res = await fetch(`${getApiBase()}/api/sessions/${id}/message/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json', Accept: 'text/event-stream',
      ...(getSessionToken() ? { Authorization: `Bearer ${getSessionToken()}` } : {}),
    },
    body: JSON.stringify(body),
  });
  if (!res.ok || !res.body) {
    let detail = `${res.status} ${res.statusText}`;
    try { const j = (await res.json()) as { detail?: string }; if (j.detail) detail = j.detail; } catch { /* keep */ }
    throw new Error(detail);
  }
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buf = ''; let reply: SessionReply = {}; let sawEvent = false;
  const handle = (raw: string) => {
    for (const line of raw.split('\n')) {
      const m = line.match(/^data:\s?(.*)$/);
      if (!m || m[1] === '[DONE]') continue;
      try {
        const ev = JSON.parse(m[1]) as SessionStreamEvent;
        sawEvent = true; onEvent(ev);
        if (ev.type === 'done') reply = { ...reply, ...ev, reply: ev.reply ?? ev.content ?? reply.reply };
        if (ev.type === 'error') throw new Error(ev.error ?? ev.detail ?? 'stream error');
      } catch (e) { if (e instanceof SyntaxError) continue; throw e; }
    }
  };
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buf += decoder.decode(value, { stream: true });
    const parts = buf.split('\n\n'); buf = parts.pop() ?? '';
    for (const part of parts) handle(part);
  }
  if (buf.trim()) handle(buf);
  if (!sawEvent) throw new Error('empty stream');
  return reply;
}
