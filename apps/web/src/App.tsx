import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Editor from '@monaco-editor/react';
import {
  api, asList, connectEvents, extractToken, getApiBase, getSessionToken, setApiBase, setSessionToken, streamSessionMessage,
  type Account, type Agent, type Approval, type AuditLog, type EventItem, type FileChange,
  type Integration, type McpServer, type Message, type Project, type Provider, type Skill,
  type SshServer, type Task, type UsageRecord, type User, type Workspace,
  type Analytics, type Hook, type HookPreset, type McpTool, type MemoryItem, type SkillCatalogEntry, type Workflow, type CodingSession, type SessionMessage, type ToolCall,
} from './api';
import { dict, isRtl, type Lang } from './i18n';

type View = 'code' | 'home' | 'connect' | 'more' | 'auth' | 'projects' | 'approvals' | 'workspace' | 'agents' | 'accounts' | 'integrations' | 'skills' | 'mcp' | 'servers' | 'tasks' | 'settings' | 'memory' | 'analytics' | 'workflows' | 'git';
type CenterTab = 'board' | 'conversation' | 'editor';
const TASK_COLUMNS = ['pending', 'running', 'blocked', 'completed', 'failed'] as const;

export default function App() {
  const [lang, setLang] = useState<Lang>(() => (localStorage.getItem('easydev-lang') as Lang) || 'en');
  const [theme, setTheme] = useState<'dark' | 'light'>(() => (localStorage.getItem('easydev-theme') as 'dark' | 'light') || 'light');
  const t = dict[lang];
  const [view, setView] = useState<View>('code');
  const [tab, setTab] = useState<CenterTab>('board');
  const [online, setOnline] = useState<boolean | null>(null);
  const [version, setVersion] = useState('');
  const [notice, setNotice] = useState<{ text: string; err?: boolean } | null>(null);
  const [providers, setProviders] = useState<Provider[]>([]);
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [agents, setAgents] = useState<Agent[]>([]);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [messages, setMessages] = useState<Message[]>([]);
  const [events, setEvents] = useState<EventItem[]>([]);
  const [integrations, setIntegrations] = useState<Integration[]>([]);
  const [skills, setSkills] = useState<Skill[]>([]);
  const [mcp, setMcp] = useState<McpServer[]>([]);
  const [servers, setServers] = useState<SshServer[]>([]);
  const [catalog, setCatalog] = useState<SkillCatalogEntry[]>([]);
  const [memoryItems, setMemoryItems] = useState<MemoryItem[]>([]);
  const [analytics, setAnalytics] = useState<Analytics | null>(null);
  const [workflows, setWorkflows] = useState<Workflow[]>([]);
  const [hooks, setHooks] = useState<Hook[]>([]);
  const [me, setMe] = useState<User | null>(null);
  const [workspaces, setWorkspaces] = useState<Workspace[]>([]);
  const [projects, setProjects] = useState<Project[]>([]);
  const [approvals, setApprovals] = useState<Approval[]>([]);
  const [fileChanges, setFileChanges] = useState<FileChange[]>([]);
  const [usage, setUsage] = useState<UsageRecord[]>([]);
  const [audit, setAudit] = useState<AuditLog[]>([]);
  const [routing, setRouting] = useState('priority');
  const [palette, setPalette] = useState(false);
  const [paletteQ, setPaletteQ] = useState('');
  const [showLeft, setShowLeft] = useState(true);
  const [showRight, setShowRight] = useState(true);
  const [showBottom, setShowBottom] = useState(true);
  const [leftW, setLeftW] = useState(212);
  const [rightW, setRightW] = useState(300);
  const [bottomH, setBottomH] = useState(190);
  const [autoFailover, setAutoFailover] = useState(() => localStorage.getItem('easydev-failover') !== 'false');
  const [serverUrl, setServerUrl] = useState(() => getApiBase());
  const [apiBaseVersion, setApiBaseVersion] = useState(0);

  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = isRtl(lang) ? 'rtl' : 'ltr';
    document.documentElement.dataset.theme = theme;
    localStorage.setItem('easydev-lang', lang);
    localStorage.setItem('easydev-theme', theme);
  }, [lang, theme]);

  const load = useCallback(async () => {
    try {
      const h = await api.health();
      setOnline(true); setVersion(h.version ?? '');
    } catch { setOnline(false); return; }
    const settled = await Promise.allSettled([
      api.providers(), api.accounts(), api.agents(), api.tasks(), api.messages(),
      api.events(), api.integrations(), api.skills(), api.mcpServers(), api.sshServers(),
      api.skillCatalog(), api.memory(), api.analytics(), api.workflows(), api.hooks(),
      api.workspaces(), api.projects(), api.approvals(), api.fileChanges(),
      api.usage(), api.auditLogs(), api.settings(),
      getSessionToken() ? api.me() : Promise.reject(new Error('no session')),
    ]);
    const [p, a, ag, ta, m, e, i, s, mc, sv, cat, mem, an, wf, hk, ws, pr, ap, fc, us, au, st, meR] = settled;
    if (p.status === 'fulfilled') setProviders(p.value);
    if (a.status === 'fulfilled') setAccounts(a.value);
    if (ag.status === 'fulfilled') setAgents(ag.value);
    if (ta.status === 'fulfilled') setTasks(ta.value);
    if (m.status === 'fulfilled') setMessages(m.value);
    if (e.status === 'fulfilled') setEvents(e.value);
    if (i.status === 'fulfilled') setIntegrations(i.value);
    if (s.status === 'fulfilled') setSkills(s.value);
    if (mc.status === 'fulfilled') setMcp(mc.value);
    if (sv.status === 'fulfilled') setServers(sv.value);
    if (cat.status === 'fulfilled') setCatalog(cat.value);
    if (mem.status === 'fulfilled') setMemoryItems(mem.value);
    if (an.status === 'fulfilled') setAnalytics(an.value);
    if (wf.status === 'fulfilled') setWorkflows(wf.value);
    if (hk.status === 'fulfilled') setHooks(hk.value);
    if (ws.status === 'fulfilled') setWorkspaces(asList<Workspace>(ws.value));
    if (pr.status === 'fulfilled') setProjects(asList<Project>(pr.value));
    if (ap.status === 'fulfilled') setApprovals(asList<Approval>(ap.value));
    if (fc.status === 'fulfilled') setFileChanges(asList<FileChange>(fc.value));
    if (us.status === 'fulfilled') setUsage(asList<UsageRecord>(us.value));
    if (au.status === 'fulfilled') setAudit(asList<AuditLog>(au.value));
    if (st.status === 'fulfilled' && st.value.routing_strategy) setRouting(st.value.routing_strategy);
    if (meR.status === 'fulfilled') setMe(meR.value); else if (!getSessionToken()) setMe(null);
  }, []);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    const ws = connectEvents((e) => setEvents((prev) => [e, ...prev].slice(0, 200)));
    const iv = setInterval(() => { void api.events().then(setEvents).catch(() => undefined); }, 8000);
    return () => { ws?.close(); clearInterval(iv); };
  }, [apiBaseVersion]);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); setPalette((v) => !v); }
      if (e.key === 'Escape') setPalette(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  const act = async (fn: () => Promise<string>) => {
    try { setNotice({ text: await fn() }); await load(); }
    catch (e) { setNotice({ text: e instanceof Error ? e.message : String(e), err: true }); }
  };
  const agentName = (id?: string | null) => agents.find((a) => a.id === id)?.name ?? id ?? '—';
  const providerName = (id?: string) => providers.find((p) => p.id === id)?.name ?? id ?? '—';

  const nav: { id: View; label: string; count?: number }[] = [
    { id: 'code', label: t.code }, { id: 'home', label: t.home }, { id: 'connect', label: t.connect, count: accounts.length + integrations.length },
    { id: 'projects', label: t.projects, count: projects.length },
    { id: 'approvals', label: t.approvals, count: approvals.filter((x) => (x.status ?? 'pending') === 'pending').length },
    { id: 'workspace', label: t.workspace }, { id: 'tasks', label: t.tasks, count: tasks.length },
    { id: 'agents', label: t.agents, count: agents.length }, { id: 'accounts', label: t.accounts, count: accounts.length },
    { id: 'integrations', label: t.integrations, count: integrations.length }, { id: 'skills', label: t.skills, count: skills.length },
    { id: 'mcp', label: t.mcp, count: mcp.length }, { id: 'servers', label: t.servers, count: servers.length },
    { id: 'memory', label: t.memory, count: memoryItems.length }, { id: 'workflows', label: t.workflows, count: workflows.length },
    { id: 'git', label: t.git }, { id: 'analytics', label: t.analytics },
    { id: 'settings', label: t.settings },
  ];
  const paletteItems = useMemo(
    () => nav.filter((n) => n.label.toLowerCase().includes(paletteQ.toLowerCase())),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [paletteQ, lang, tasks.length, agents.length, accounts.length],
  );

  const dragX = (setter: (n: number) => void, min: number, max: number, invert = false) =>
    (e: React.MouseEvent) => {
      const startX = e.clientX; const start = invert ? rightW : leftW;
      const move = (ev: MouseEvent) => setter(Math.min(max, Math.max(min, start + (ev.clientX - startX) * (invert ? -1 : 1))));
      const up = () => { window.removeEventListener('mousemove', move); window.removeEventListener('mouseup', up); };
      window.addEventListener('mousemove', move); window.addEventListener('mouseup', up);
    };

  return (
    <div className="shell">
      <header className="topbar">
        <button className="ghost" aria-label={t.collapse} onClick={() => setShowLeft((v) => !v)}>☰</button>
        <div className="logo">EASY<span>DEV</span></div>
        <div className="tagline">Your AI Engineering Team. One Workspace.</div>
        <div className="spacer" />
        <span className={`pill ${online ? 'ok' : 'bad'}`}>{online ? `${t.online}${version ? ` · v${version}` : ''}` : 'offline'}</span>
        {me ? (<>
          <span className="pill ok">{me.name || me.email || 'user'}</span>
          <button onClick={() => void act(async () => {
            try { await api.logout(); } catch { /* session may already be gone */ }
            setSessionToken(''); setMe(null); return t.logout;
          })}>{t.logout}</button>
        </>) : <button onClick={() => setView('auth')}>{t.login}</button>}
        <button onClick={() => setPalette(true)}>⌘K</button>
        <button onClick={() => void load()}>{t.refresh}</button>
        <button onClick={() => setLang(lang === 'en' ? 'fa' : 'en')}>{lang === 'en' ? 'فارسی' : 'English'}</button>
        <button onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')}>{theme === 'dark' ? '☀' : '☾'}</button>
        <button className="ghost" aria-label={t.collapse} onClick={() => setShowRight((v) => !v)}>▦</button>
      </header>
      {online === false && <div className="banner" role="alert">{t.offline}</div>}

      <div className="main">
        {showLeft && (
          <>
            <nav className="sidebar" style={{ width: leftW }}>
              {nav.map((n) => (
                <button key={n.id} className={`navitem ${view === n.id ? 'active' : ''}`} onClick={() => setView(n.id)}>
                  {n.label}{n.count !== undefined && <span className="count">{n.count}</span>}
                </button>
              ))}
              <div className="navlabel">{t.integrations}</div>
              {(['github', 'gitlab', 'cloudflare'] as const).map((k) => (
                <button key={k} className="navitem" onClick={() => setView('integrations')}>
                  {k === 'github' ? 'GitHub' : k === 'gitlab' ? 'GitLab' : 'Cloudflare'}
                  <span className="count">{integrations.filter((i) => i.kind === k).length}</span>
                </button>
              ))}
            </nav>
            <div className="drag" onMouseDown={dragX(setLeftW, 150, 360)} />
          </>
        )}

        <section className="center">
          {(view === 'workspace' || view === 'tasks') && (
            <div className="tabs">
              {(['board', 'conversation', 'editor'] as CenterTab[]).map((c) => (
                <button key={c} className={`tab ${tab === c ? 'active' : ''}`} onClick={() => setTab(c)}>{t[c]}</button>
              ))}
            </div>
          )}
          <div className="view">
            {notice && <div className={`notice ${notice.err ? 'err' : ''}`}>{notice.text}</div>}
            {view === 'code' && (
              <CodeView t={t} accounts={accounts} agents={agents} projects={projects} events={events} act={act} go={setView} />
            )}
            {view === 'home' && (
              <HomeView t={t} online={online} accounts={accounts} agents={agents} tasks={tasks}
                integrations={integrations} go={setView} />
            )}
            {view === 'connect' && (
              <ConnectView t={t} accounts={accounts} integrations={integrations} agents={agents}
                providerName={providerName} act={act} />
            )}
            {view === 'more' && (
              <div><h2>{t.more}</h2><p className="sub">EASY DEV</p>
                <div className="grid">{nav.filter((n) => !['code','connect','more'].includes(n.id)).map((n) => (
                  <button key={n.id} className="card" style={{ textAlign: 'start' }} onClick={() => setView(n.id)}>
                    <h3>{n.label}{n.count !== undefined ? ` · ${n.count}` : ''}</h3></button>
                ))}</div></div>
            )}
            {(view === 'workspace' || view === 'tasks') && tab === 'board' && (
              <TaskBoard t={t} tasks={tasks} agents={agents} agentName={agentName} act={act} />
            )}
            {(view === 'workspace' || view === 'tasks') && tab === 'conversation' && (
              <Conversation t={t} messages={messages} agents={agents} agentName={agentName} act={act} />
            )}
            {(view === 'workspace' || view === 'tasks') && tab === 'editor' && <EditorPane t={t} theme={theme} act={act} />}
            {view === 'auth' && <AuthView t={t} me={me} act={act} go={setView} />}
            {view === 'projects' && <ProjectsView t={t} projects={projects} workspaces={workspaces} act={act} />}
            {view === 'approvals' && <ApprovalsView t={t} approvals={approvals} act={act} />}
            {view === 'agents' && <AgentsView t={t} agents={agents} accounts={accounts} providerName={providerName} act={act} />}
            {view === 'accounts' && <AccountsView t={t} providers={providers} accounts={accounts} providerName={providerName} act={act} />}
            {view === 'integrations' && <IntegrationsView t={t} integrations={integrations} act={act} />}
            {view === 'skills' && <SkillsView t={t} skills={skills} catalog={catalog} agents={agents} act={act} />}
            {view === 'mcp' && <McpView t={t} servers={mcp} act={act} />}
            {view === 'servers' && <ServersView t={t} servers={servers} act={act} />}
            {view === 'memory' && <MemoryView t={t} items={memoryItems} act={act} />}
            {view === 'analytics' && <AnalyticsView t={t} data={analytics} usage={usage} audit={audit} />}
            {view === 'workflows' && <WorkflowsView t={t} workflows={workflows} act={act} />}
            {view === 'git' && <GitView t={t} act={act} fileChanges={fileChanges} agents={agents} />}
            {view === 'settings' && (
              <div>
                <h2>{t.settings}</h2><p className="sub">EASY DEV</p>
                <div className="form">
                  <label>{t.language}
                    <select value={lang} onChange={(e) => setLang(e.target.value as Lang)}>
                      <option value="en">English</option><option value="fa">فارسی (RTL)</option>
                    </select></label>
                  <label>{t.theme}
                    <select value={theme} onChange={(e) => setTheme(e.target.value as 'dark' | 'light')}>
                      <option value="dark">Dark</option><option value="light">Light</option>
                    </select></label>
                  <label>{t.routingStrategy}
                    <select value={routing} onChange={(e) => {
                      const v = e.target.value; setRouting(v);
                      void act(async () => { await api.patchSettings({ routing_strategy: v }); return `${t.routingStrategy}: ${v}`; });
                    }}>
                      {['priority', 'cheapest', 'capability', 'fastest', 'context', 'balanced']
                        .map((r) => <option key={r} value={r}>{r}</option>)}
                    </select></label>
                  <label className="row">
                    <input type="checkbox" style={{ width: 'auto' }} checked={autoFailover}
                      onChange={(e) => {
                        setAutoFailover(e.target.checked);
                        localStorage.setItem('easydev-failover', String(e.target.checked));
                        void api.patchSettings({ auto_failover: e.target.checked }).catch(() => undefined);
                      }} />
                    {t.autoFailover}
                  </label>
                  <p style={{ color: 'var(--muted)' }}>{t.autoFailoverHint}</p>
                  <label>{t.serverUrl}
                    <input type="url" dir="ltr" placeholder="http://192.168.1.10:8000" value={serverUrl}
                      onChange={(e) => setServerUrl(e.target.value)} /></label>
                  <p style={{ color: 'var(--muted)' }}>{t.serverUrlHint}</p>
                  <button onClick={() => {
                    setApiBase(serverUrl);
                    setServerUrl(getApiBase());
                    setApiBaseVersion((v) => v + 1);
                    void load();
                  }}>{t.save}</button>
                </div>
                <HooksManager t={t} hooks={hooks} act={act} />
              </div>
            )}
          </div>
        </section>

        {showRight && (
          <>
            <div className="drag" onMouseDown={dragX(setRightW, 200, 480, true)} />
            <aside className="right" style={{ width: rightW }}>
              <h3>{t.activity}</h3>
              {agents.length === 0 ? <div className="empty">{t.empty}</div> : agents.map((a) => (
                <div className="row" key={a.id} style={{ justifyContent: 'space-between', padding: '4px 0' }}>
                  <span>{a.name}</span>
                  <span className={`badge ${a.enabled === false ? 'warn' : 'ok'}`}>{a.status ?? (a.enabled === false ? 'disabled' : 'ready')}</span>
                </div>
              ))}
              <h3 style={{ marginTop: 18 }}>{t.events}</h3>
              {events.length === 0 ? <div className="empty">{t.empty}</div> : events.slice(0, 60).map((e, i) => (
                <div className="event" key={e.id ?? i}>
                  <span className="t">{e.type ?? e.event_type ?? 'event'}</span>{' '}
                  <span className="time">{e.created_at ? new Date(e.created_at).toLocaleTimeString() : ''}</span>
                  <p>{e.message ?? (e.payload ? JSON.stringify(e.payload) : '')}</p>
                </div>
              ))}
            </aside>
          </>
        )}
      </div>

      <div className="dragh" onMouseDown={(e) => {
        const startY = e.clientY; const start = bottomH;
        const move = (ev: MouseEvent) => setBottomH(Math.min(520, Math.max(90, start - (ev.clientY - startY))));
        const up = () => { window.removeEventListener('mousemove', move); window.removeEventListener('mouseup', up); };
        window.addEventListener('mousemove', move); window.addEventListener('mouseup', up);
      }} />
      <Terminal t={t} height={bottomH} open={showBottom} toggle={() => setShowBottom((v) => !v)} />

      <nav className="bottomnav" aria-label="Primary">
        {([['code', t.code], ['agents', t.agents], ['tasks', t.tasks], ['connect', t.connect], ['more', t.more]] as [View, string][]).map(([id, label]) => (
          <button key={id} className={view === id ? 'active' : ''} aria-current={view === id ? 'page' : undefined}
            onClick={() => setView(id)}>{label}</button>
        ))}
      </nav>

      {palette && (
        <div className="palette" onClick={() => setPalette(false)}>
          <div className="palettebox" onClick={(e) => e.stopPropagation()}>
            <input autoFocus placeholder={t.searchCommands} value={paletteQ} onChange={(e) => setPaletteQ(e.target.value)}
              onKeyDown={(e) => { if (e.key === 'Enter' && paletteItems[0]) { setView(paletteItems[0].id); setPalette(false); setPaletteQ(''); } }} />
            {paletteItems.map((n) => (
              <button key={n.id} className="palitem" onClick={() => { setView(n.id); setPalette(false); setPaletteQ(''); }}>{n.label}</button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

type T = typeof dict.en;
type Act = (fn: () => Promise<string>) => Promise<void>;

function HomeView({ t, online, accounts, agents, tasks, integrations, go }: {
  t: T; online: boolean | null; accounts: Account[]; agents: Agent[]; tasks: Task[];
  integrations: Integration[]; go: (v: View) => void;
}) {
  const running = tasks.filter((x) => x.status === 'running').length;
  return (
    <div className="hero">
      <h2>{t.heroTitle}</h2>
      <p className="sub">{t.heroSub}</p>
      <div className="statuscard">
        <span className={`statusdot ${online ? 'on' : ''}`} aria-hidden />
        <div className="grow">
          <strong>{online ? t.online : 'Offline'}</strong>
          <div className="hint" style={{ margin: 0 }}>{getApiBase()}</div>
        </div>
        <span className={`pill ${online ? 'ok' : 'bad'}`}>{online ? 'ONLINE' : 'OFFLINE'}</span>
      </div>
      <button className="bigaction" onClick={() => go(accounts.length ? 'tasks' : 'connect')}>
        <span className="arrow" aria-hidden>→</span>
        <span><strong>{accounts.length ? t.startTask : t.connectAi}</strong>
          <small>{accounts.length ? t.heroSub : t.noAccounts}</small></span>
      </button>
      <h3>{t.quickStats}</h3>
      <div className="statrow">
        <div className="stat"><b>{accounts.length}</b><span>{t.accounts}</span></div>
        <div className="stat"><b>{agents.length}</b><span>{t.agents}</span></div>
        <div className="stat"><b>{running}</b><span>{t.tasks} · running</span></div>
        <div className="stat"><b>{integrations.length}</b><span>{t.integrations}</span></div>
      </div>
      <h3>{t.teamReady}</h3>
      {agents.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="teamstrip">{agents.map((a) => <span className="agentchip" key={a.id}>{a.name}</span>)}</div>
      )}
    </div>
  );
}

const AI_CARDS = [
  { providerId: 'openai', name: 'ChatGPT', sub: 'OpenAI', icon: '◎', site: 'https://chatgpt.com' },
  { providerId: 'anthropic', name: 'Claude', sub: 'Anthropic', icon: '✳', site: 'https://claude.ai' },
  { providerId: 'meta-muse', name: 'Muse AI', sub: 'Meta', icon: '∞', site: 'https://www.meta.ai' },
  { providerId: 'google-gemini', name: 'Gemini', sub: 'Google', icon: '✦', site: 'https://gemini.google.com' },
] as const;

function ConnectView({ t, accounts, integrations, agents, providerName, act }: {
  t: T; accounts: Account[]; integrations: Integration[]; agents: Agent[];
  providerName: (id?: string) => string; act: Act;
}) {
  const [openCard, setOpenCard] = useState<string | null>(null);
  const [label, setLabel] = useState(''); const [key, setKey] = useState('');
  const [clientId, setClientId] = useState(() => localStorage.getItem('easydev-google-client-id') ?? '');
  const [redirectUri, setRedirectUri] = useState(() => localStorage.getItem('easydev-google-redirect') ?? `${window.location.origin}/oauth/callback`);
  const [svcKind, setSvcKind] = useState<'github' | 'gitlab' | 'cloudflare'>('github');
  const [svcLabel, setSvcLabel] = useState(''); const [svcToken, setSvcToken] = useState('');
  const names = { github: 'GitHub', gitlab: 'GitLab', cloudflare: 'Cloudflare' } as const;

  const google = () => void act(async () => {
    if (!clientId.trim()) throw new Error(t.googleSetup);
    localStorage.setItem('easydev-google-client-id', clientId.trim());
    localStorage.setItem('easydev-google-redirect', redirectUri.trim());
    const r = await api.oauthStart('google', clientId.trim(), redirectUri.trim());
    sessionStorage.setItem('easydev-oauth-verifier', r.code_verifier);
    sessionStorage.setItem('easydev-oauth-state', r.state);
    window.open(r.authorize_url, '_blank', 'noopener');
    return 'Google sign-in opened in a new tab.';
  });

  return (
    <div>
      <h2>{t.connect}</h2><p className="sub">{t.passwordHint}</p>
      <ConnectWizard t={t} agents={agents} act={act} />

      <div className="card" style={{ marginBottom: 16 }}>
        <button className="googlebtn" onClick={google}>
          <span className="g" aria-hidden>G</span>{t.continueGoogle}
        </button>
        <p className="hint">{t.googleHint}</p>
        <details>
          <summary style={{ cursor: 'pointer', fontWeight: 700, minHeight: 44 }}>{t.googleSetup}</summary>
          <label>{t.clientId}<input dir="ltr" value={clientId} placeholder="xxxx.apps.googleusercontent.com"
            onChange={(e) => setClientId(e.target.value)} /></label>
          <label>{t.redirectUri}<input dir="ltr" value={redirectUri} onChange={(e) => setRedirectUri(e.target.value)} /></label>
        </details>
      </div>

      <div className="grid">
        {AI_CARDS.map((c) => {
          const mine = accounts.filter((a) => a.provider_id === c.providerId);
          const open = openCard === c.providerId;
          return (
            <div className="card providercard" key={c.providerId}>
              <div className="providerhead">
                <span className="providericon" aria-hidden>{c.icon}</span>
                <div className="grow"><h3>{c.name}</h3><p className="sub2">{c.sub}</p></div>
                <span className={`badge ${mine.length ? 'ok' : 'warn'}`}>{mine.length || '—'}</span>
              </div>
              <div className="row">
                <button className="primary grow" aria-expanded={open}
                  onClick={() => { setOpenCard(open ? null : c.providerId); setLabel(`My ${c.name}`); }}>
                  {t.connectWithKey}</button>
                <a href={c.site} target="_blank" rel="noreferrer">
                  <button type="button">{t.openOfficial} ↗</button></a>
              </div>
              {open && (
                <form onSubmit={(e) => { e.preventDefault(); void act(async () => {
                  const acc = await api.createAccount({ provider_id: c.providerId, label, auth_type: 'api_key', api_key: key, enabled: true });
                  setKey(''); setOpenCard(null); return `${c.name}: ${acc.label} connected.`;
                }); }}>
                  <label>{t.label}<input required value={label} onChange={(e) => setLabel(e.target.value)} /></label>
                  <label>{t.apiKey}<input required type="password" autoComplete="off" dir="ltr" value={key}
                    onChange={(e) => setKey(e.target.value)} /></label>
                  <button className="primary" type="submit" style={{ width: '100%' }}>{t.connect}</button>
                </form>
              )}
            </div>
          );
        })}
      </div>

      <h3 style={{ marginTop: 26 }}>{t.connectedAccounts}</h3>
      {accounts.length === 0 ? <div className="empty">{t.noAccounts}</div> : accounts.map((a) => (
        <div className="accountrow" key={a.id}>
          <div className="grow"><strong>{a.label}</strong>
            <small>{providerName(a.provider_id)} · {a.auth_type ?? ''}</small></div>
          <span className={`badge ${a.enabled === false ? 'warn' : 'ok'}`}>
            {a.enabled === false ? 'disabled' : (a.status ?? a.health ?? 'connected')}</span>
          <button onClick={() => void act(async () => { const r = await api.testAccount(a.id); return `${a.label}: ${r.ok ? 'OK' : 'FAILED'} — ${r.detail}`; })}>{t.test}</button>
          <button onClick={() => void act(async () => { await api.patchAccount(a.id, { enabled: a.enabled === false }); return `${a.label} ${a.enabled === false ? 'enabled' : 'disabled'}.`; })}>
            {a.enabled === false ? t.enabled : t.disable}</button>
          <button onClick={() => void act(async () => { await api.deleteAccount(a.id); return `${a.label} deleted.`; })}>{t.delete}</button>
        </div>
      ))}

      <h3 style={{ marginTop: 26 }}>{t.services} · GitHub / GitLab / Cloudflare</h3>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const i = await api.createIntegration({ kind: svcKind, label: svcLabel || names[svcKind], token: svcToken });
        setSvcToken(''); setSvcLabel(''); return `${names[svcKind]}: ${i.label} connected.`;
      }); }}>
        <div className="formgrid">
          <label>{t.kind}<select value={svcKind} onChange={(e) => setSvcKind(e.target.value as typeof svcKind)}>
            <option value="github">GitHub</option><option value="gitlab">GitLab</option><option value="cloudflare">Cloudflare</option>
          </select></label>
          <label>{t.label}<input value={svcLabel} onChange={(e) => setSvcLabel(e.target.value)} placeholder={names[svcKind]} /></label>
        </div>
        <label>{t.token}<input required type="password" autoComplete="off" dir="ltr" value={svcToken}
          onChange={(e) => setSvcToken(e.target.value)} /></label>
        <button className="primary" type="submit" style={{ width: '100%' }}>{t.connect}</button>
      </form>
      {integrations.map((i) => (
        <div className="accountrow" key={i.id}>
          <div className="grow"><strong>{i.label}</strong><small>{names[i.kind as keyof typeof names] ?? i.kind}</small></div>
          <button onClick={() => void act(async () => { const r = await api.testIntegration(i.id); return `${i.label}: ${r.ok ? 'OK' : 'FAILED'} — ${r.detail}`; })}>{t.test}</button>
        </div>
      ))}
      <IntegrationExplorer t={t} integrations={integrations} act={act} />
    </div>
  );
}

function TaskBoard({ t, tasks, agents, agentName, act }: { t: T; tasks: Task[]; agents: Agent[]; agentName: (id?: string | null) => string; act: Act }) {
  const [title, setTitle] = useState(''); const [description, setDescription] = useState('');
  const [agentId, setAgentId] = useState(''); const [delegateTo, setDelegateTo] = useState<Record<string, string>>({});
  const colOf = (s?: string) => (TASK_COLUMNS.includes((s ?? 'pending') as typeof TASK_COLUMNS[number]) ? s! : 'pending');
  return (
    <div>
      <h2>{t.tasks}</h2><p className="sub">{t.board}</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const task = await api.createTask({ title, description, agent_id: agentId || undefined, assigned_agent_id: agentId || undefined });
        setTitle(''); setDescription(''); return `Task created: ${task.title}`;
      }); }}>
        <h3>{t.createTask}</h3>
        <label>{t.title}<input required value={title} onChange={(e) => setTitle(e.target.value)} /></label>
        <label>{t.description}<textarea rows={3} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
        <label>{t.assignAgent}
          <select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
            <option value="">—</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
          </select></label>
        <button className="primary" type="submit">{t.createTask}</button>
      </form>
      {tasks.length === 0 ? <div className="empty">{t.noTasks}</div> : (
        <div className="board">
          {TASK_COLUMNS.map((col) => (
            <div className="column" key={col}><h3>{col}</h3>
              {tasks.filter((task) => colOf(task.status) === col).map((task) => (
                <div className="task" key={task.id}>
                  <h4>{task.title}</h4>
                  {task.description && <p>{task.description}</p>}
                  <p>{agentName(task.agent_id ?? task.assigned_agent_id)}</p>
                  {task.output && <p>{String(task.output).slice(0, 600)}</p>}
                  <div className="row">
                    <button className="primary" onClick={() => void act(async () => {
                      const r = await api.runTask(task.id);
                      return `${task.title}: ${r.status}${r.output ? `\n${r.output}` : ''}`;
                    })}>{t.run}</button>
                    <select style={{ width: 'auto' }} value={delegateTo[task.id] ?? ''}
                      onChange={(e) => setDelegateTo({ ...delegateTo, [task.id]: e.target.value })}>
                      <option value="">{t.delegate}…</option>
                      {agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
                    </select>
                    <button disabled={!delegateTo[task.id]} onClick={() => void act(async () => {
                      await api.delegateTask(task.id, delegateTo[task.id], 'Delegated from EASY DEV board');
                      return `${task.title} → ${agentName(delegateTo[task.id])}`;
                    })}>{t.delegate}</button>
                  </div>
                  <div className="row">
                    <button onClick={() => void act(async () => { await api.pauseTask(task.id); return `${task.title}: paused`; })}>{t.pause}</button>
                    <button onClick={() => void act(async () => { await api.resumeTask(task.id); return `${task.title}: resumed`; })}>{t.resume}</button>
                    <button onClick={() => void act(async () => { await api.cancelTask(task.id); return `${task.title}: cancelled`; })}>{t.cancel}</button>
                    <button onClick={() => void act(async () => { await api.retryTask(task.id); return `${task.title}: retry queued`; })}>{t.retry}</button>
                  </div>
                </div>
              ))}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function Conversation({ t, messages, agents, agentName, act }: { t: T; messages: Message[]; agents: Agent[]; agentName: (id?: string | null) => string; act: Act }) {
  const [from, setFrom] = useState(''); const [to, setTo] = useState(''); const [body, setBody] = useState('');
  return (
    <div>
      <h2>{t.conversation}</h2><p className="sub">Agent → agent</p>
      {messages.length === 0 ? <div className="empty">{t.empty}</div> :
        messages.map((m) => (
          <div className="msg" key={m.id}>
            <div className="who">{agentName(m.from_agent_id)} → {agentName(m.to_agent_id)}{m.kind ? ` · ${m.kind}` : ''}</div>
            <p>{m.body}</p>
          </div>
        ))}
      <form className="form" style={{ marginTop: 14 }} onSubmit={(e) => { e.preventDefault(); void act(async () => {
        await api.createMessage({ from_agent_id: from, to_agent_id: to, body, kind: 'message' }); setBody(''); return 'Message sent.';
      }); }}>
        <div className="formgrid">
          <label>{t.from}<select required value={from} onChange={(e) => setFrom(e.target.value)}>
            <option value="">—</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
          <label>{t.to}<select required value={to} onChange={(e) => setTo(e.target.value)}>
            <option value="">—</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
        </div>
        <label>{t.message}<textarea required rows={3} value={body} onChange={(e) => setBody(e.target.value)} /></label>
        <button className="primary" type="submit">{t.send}</button>
      </form>
    </div>
  );
}

function EditorPane({ t, theme, act }: { t: T; theme: 'dark' | 'light'; act: Act }) {
  const [path, setPath] = useState('README.md');
  const [content, setContent] = useState('// Open a workspace file to edit it here.\n');
  const lang = path.endsWith('.py') ? 'python' : path.endsWith('.ts') || path.endsWith('.tsx') ? 'typescript'
    : path.endsWith('.json') ? 'json' : path.endsWith('.md') ? 'markdown' : 'plaintext';
  return (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%' }}>
      <h2>{t.editor}</h2><p className="sub">Monaco · /api/workspace/file</p>
      <div className="row" style={{ marginBottom: 10 }}>
        <input className="grow" aria-label={t.filePath} value={path} onChange={(e) => setPath(e.target.value)} />
        <button onClick={() => void act(async () => { const f = await api.readFile(path); setContent(f.content ?? ''); return `Opened ${path}`; })}>{t.open}</button>
        <button className="primary" onClick={() => void act(async () => { await api.writeFile(path, content); return `Saved ${path}`; })}>{t.save}</button>
      </div>
      <div className="editorwrap">
        <Editor height="100%" language={lang} theme={theme === 'dark' ? 'vs-dark' : 'light'}
          value={content} onChange={(v) => setContent(v ?? '')} options={{ minimap: { enabled: false }, fontSize: 13 }} />
      </div>
    </div>
  );
}

function AgentsView({ t, agents, accounts, providerName, act }: { t: T; agents: Agent[]; accounts: Account[]; providerName: (id?: string) => string; act: Act }) {
  const [draft, setDraft] = useState<Record<string, { account_id: string; model: string }>>({});
  const [name, setName] = useState(''); const [instructions, setInstructions] = useState('');
  return (
    <div>
      <h2>{t.agents}</h2><p className="sub">{agents.length}</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const a = await api.createAgent({ name, instructions }); setName(''); setInstructions(''); return `Agent created: ${a.name}`;
      }); }}>
        <h3>+ {t.agents}</h3>
        <label>{t.name}<input required value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>{t.description}<textarea rows={2} value={instructions} onChange={(e) => setInstructions(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {agents.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{agents.map((a) => {
          const d = draft[a.id] ?? { account_id: a.account_id ?? '', model: a.model ?? '' };
          return (
            <div className="card" key={a.id}>
              <h3>{a.name}</h3>
              <p>{a.role ?? ''} <span className="badge">{a.status ?? 'ready'}</span></p>
              {a.instructions && <p>{a.instructions.slice(0, 180)}</p>}
              <label>{t.accounts}
                <select value={d.account_id} onChange={(e) => setDraft({ ...draft, [a.id]: { ...d, account_id: e.target.value } })}>
                  <option value="">—</option>
                  {accounts.map((acc) => <option key={acc.id} value={acc.id}>{providerName(acc.provider_id)} · {acc.label}</option>)}
                </select></label>
              <label>{t.model}<input value={d.model} placeholder="gpt-… / claude-… / gemini-…"
                onChange={(e) => setDraft({ ...draft, [a.id]: { ...d, model: e.target.value } })} /></label>
              <button className="primary" onClick={() => void act(async () => {
                await api.patchAgent(a.id, { account_id: d.account_id || null, model: d.model || null });
                return `${a.name} updated.`;
              })}>{t.save}</button>
            </div>
          );
        })}</div>
      )}
    </div>
  );
}

function AccountsView({ t, providers, accounts, providerName, act }: { t: T; providers: Provider[]; accounts: Account[]; providerName: (id?: string) => string; act: Act }) {
  const ai = providers.filter((p) => p.kind === 'ai');
  const [providerId, setProviderId] = useState(''); const [label, setLabel] = useState('');
  const [apiKey, setApiKey] = useState(''); const [baseUrl, setBaseUrl] = useState(''); const [priority, setPriority] = useState(100);
  const selected = ai.find((p) => p.id === (providerId || ai[0]?.id));
  return (
    <div>
      <h2>{t.accounts}</h2><p className="sub">OpenAI · Anthropic · Gemini · OpenRouter · xAI · DeepSeek · Mistral · Muse · Ollama · LM Studio</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const acc = await api.createAccount({
          provider_id: providerId || ai[0]?.id, label, auth_type: apiKey ? 'api_key' : 'none',
          api_key: apiKey || undefined, base_url: baseUrl || undefined, priority, enabled: true,
        });
        setLabel(''); setApiKey(''); return `Account added: ${acc.label} (secret encrypted server-side, never returned)`;
      }); }}>
        <h3>{t.addAccount}</h3>
        <div className="formgrid">
          <label>{t.provider}<select value={providerId || ai[0]?.id || ''} onChange={(e) => setProviderId(e.target.value)}>
            {ai.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select></label>
          <label>{t.label}<input required value={label} onChange={(e) => setLabel(e.target.value)} placeholder="My Claude #1" /></label>
          <label>{t.apiKey}<input type="password" autoComplete="off" value={apiKey} onChange={(e) => setApiKey(e.target.value)} /></label>
          <label>{t.priority}<input type="number" value={priority} onChange={(e) => setPriority(Number(e.target.value))} /></label>
        </div>
        <label>{t.baseUrl}<input value={baseUrl} placeholder={selected?.base_url ?? 'https://…/v1'} onChange={(e) => setBaseUrl(e.target.value)} /></label>
        {selected?.models_hint && <p style={{ color: 'var(--muted)' }}>{selected.models_hint.join(' · ')}</p>}
        <button className="primary" type="submit">{t.addAccount}</button>
      </form>
      {accounts.length === 0 ? <div className="empty">{t.noAccounts}</div> : (
        <div className="grid">{accounts.map((a) => (
          <div className="card" key={a.id}>
            <h3>{a.label}</h3>
            <p>{providerName(a.provider_id)} · {a.auth_type ?? ''} · {t.priority} {a.priority ?? '—'}</p>
            <p><span className={`badge ${a.enabled === false ? 'warn' : 'ok'}`}>{a.enabled === false ? 'disabled' : (a.status ?? a.health ?? 'connected')}</span></p>
            {a.base_url && <p>{a.base_url}</p>}
            <div className="row">
              <button onClick={() => void act(async () => { const r = await api.testAccount(a.id); return `${a.label}: ${r.ok ? 'OK' : 'FAILED'} — ${r.detail}${r.models?.length ? `\n${r.models.join(', ')}` : ''}`; })}>{t.test}</button>
              <button onClick={() => void act(async () => { await api.patchAccount(a.id, { enabled: a.enabled === false }); return `${a.label} ${a.enabled === false ? 'enabled' : 'disabled'}.`; })}>
                {a.enabled === false ? t.enabled : 'Disable'}</button>
              <button onClick={() => void act(async () => { await api.deleteAccount(a.id); return `${a.label} deleted.`; })}>{t.delete}</button>
            </div>
          </div>
        ))}</div>
      )}
    </div>
  );
}

function IntegrationsView({ t, integrations, act }: { t: T; integrations: Integration[]; act: Act }) {
  const [kind, setKind] = useState<'github' | 'gitlab' | 'cloudflare'>('github');
  const [label, setLabel] = useState(''); const [token, setToken] = useState(''); const [baseUrl, setBaseUrl] = useState('');
  const names = { github: 'GitHub', gitlab: 'GitLab', cloudflare: 'Cloudflare' } as const;
  return (
    <div>
      <h2>{t.integrations}</h2><p className="sub">GitHub · GitLab · Cloudflare</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const i = await api.createIntegration({ kind, label: label || names[kind], token, base_url: baseUrl || undefined });
        setToken(''); setLabel(''); return `${names[kind]} connected: ${i.label} (token encrypted, never returned)`;
      }); }}>
        <h3>{t.addIntegration}</h3>
        <div className="formgrid">
          <label>{t.kind}<select value={kind} onChange={(e) => setKind(e.target.value as typeof kind)}>
            <option value="github">GitHub</option><option value="gitlab">GitLab</option><option value="cloudflare">Cloudflare</option>
          </select></label>
          <label>{t.label}<input value={label} onChange={(e) => setLabel(e.target.value)} placeholder={names[kind]} /></label>
        </div>
        <label>{t.token}<input required type="password" autoComplete="off" value={token} onChange={(e) => setToken(e.target.value)} /></label>
        <label>{t.baseUrl}<input value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)}
          placeholder={kind === 'gitlab' ? 'https://gitlab.com' : kind === 'github' ? 'https://api.github.com' : 'https://api.cloudflare.com/client/v4'} /></label>
        <button className="primary" type="submit">{t.addIntegration}</button>
      </form>
      {integrations.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{integrations.map((i) => (
          <div className="card" key={i.id}>
            <h3>{i.label}</h3><p>{names[i.kind as keyof typeof names] ?? i.kind} · {i.status ?? ''}</p>
            {i.external_account_id && <p>{i.external_account_id}</p>}
            <button onClick={() => void act(async () => { const r = await api.testIntegration(i.id); return `${i.label}: ${r.ok ? 'OK' : 'FAILED'} — ${r.detail}`; })}>{t.test}</button>
          </div>
        ))}</div>
      )}
    </div>
  );
}

function SkillsView({ t, skills, catalog, agents, act }: { t: T; skills: Skill[]; catalog: SkillCatalogEntry[]; agents: Agent[]; act: Act }) {
  const [name, setName] = useState(''); const [content, setContent] = useState('---\nname: my-skill\ndescription: \n---\n');
  const [assign, setAssign] = useState<Record<string, string>>({});
  return (
    <div>
      <h2>{t.skills}</h2><p className="sub">SKILL.md · ECC / Claude Code / Codex / OpenCode compatible</p>
      <h3>{t.catalog}</h3>
      {catalog.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{catalog.map((c) => (
          <div className="card" key={c.catalog_id ?? c.id}><h3>{c.name}</h3><p>{c.description ?? ''}</p>
            <button className="primary" onClick={() => void act(async () => {
              const s = await api.installSkill({ catalog_id: c.catalog_id ?? c.id });
              return `${t.install}: ${s.name}`;
            })}>{t.install}</button></div>
        ))}</div>
      )}
      <h3 style={{ marginTop: 18 }}>{t.installed}</h3>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const s = await api.createSkill({ name, content }); setName(''); return `Skill imported: ${s.name}`;
      }); }}>
        <h3>{t.addSkill}</h3>
        <label>{t.name}<input required value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>SKILL.md<textarea rows={7} value={content} onChange={(e) => setContent(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {skills.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{skills.map((s) => (
          <div className="card" key={s.id}><h3>{s.name}</h3><p>{s.description ?? ''}</p>
            <div className="row">
              <select style={{ width: 'auto' }} value={assign[s.id] ?? ''} onChange={(e) => setAssign({ ...assign, [s.id]: e.target.value })}>
                <option value="">{t.assignAgent}…</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
              </select>
              <button disabled={!assign[s.id]} onClick={() => void act(async () => { await api.assignSkill(s.id, assign[s.id]); return `${s.name} assigned.`; })}>{t.save}</button>
              <button onClick={() => void act(async () => { await api.patchSkill(s.id, { enabled: s.enabled === false }); return `${s.name} ${s.enabled === false ? t.enabled : t.disable}`; })}>
                {s.enabled === false ? t.enabled : t.disable}</button>
              <button onClick={() => void act(async () => { await api.deleteSkill(s.id); return `${s.name} deleted.`; })}>{t.delete}</button>
            </div></div>
        ))}</div>
      )}
    </div>
  );
}

function McpView({ t, servers, act }: { t: T; servers: McpServer[]; act: Act }) {
  const [name, setName] = useState(''); const [command, setCommand] = useState(''); const [args, setArgs] = useState('');
  const [tools, setTools] = useState<Record<string, McpTool[]>>({});
  const [callTool, setCallTool] = useState<Record<string, string>>({});
  const [callArgs, setCallArgs] = useState<Record<string, string>>({});
  const [callOut, setCallOut] = useState<Record<string, string>>({});
  return (
    <div>
      <h2>{t.mcp}</h2><p className="sub">Explicit permission required before a server can run.</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const s = await api.createMcp({ name, command, args: args.split(' ').filter(Boolean), enabled: false });
        setName(''); setCommand(''); setArgs(''); return `MCP server saved (disabled): ${s.name}`;
      }); }}>
        <h3>{t.addMcp}</h3>
        <label>{t.name}<input required value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>{t.command}<input required value={command} onChange={(e) => setCommand(e.target.value)} placeholder="npx" /></label>
        <label>args<input value={args} onChange={(e) => setArgs(e.target.value)} placeholder="-y @modelcontextprotocol/server-filesystem ." /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {servers.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{servers.map((s) => (
          <div className="card" key={s.id}><h3>{s.name}</h3>
            <p>{s.command} {Array.isArray(s.args) ? s.args.join(' ') : s.args ?? ''}</p>
            <span className={`badge ${s.enabled ? 'ok' : 'warn'}`}>{s.enabled ? 'enabled' : 'disabled'}</span>
            <div className="row" style={{ marginTop: 8 }}>
              <button onClick={() => void act(async () => {
                const r = await api.mcpTools(s.id);
                const list = Array.isArray(r) ? r : (r.tools ?? []);
                setTools({ ...tools, [s.id]: list });
                return `${s.name}: ${list.length} ${t.tools}`;
              })}>{t.tools}</button>
            </div>
            {(tools[s.id] ?? []).map((tool) => (
              <p key={tool.name}><strong>{tool.name}</strong>{tool.description ? ` — ${tool.description}` : ''}</p>
            ))}
            <label>{t.tools}<input dir="ltr" value={callTool[s.id] ?? ''} placeholder="tool_name"
              onChange={(e) => setCallTool({ ...callTool, [s.id]: e.target.value })} /></label>
            <label>JSON args<textarea dir="ltr" rows={3} value={callArgs[s.id] ?? '{}'}
              onChange={(e) => setCallArgs({ ...callArgs, [s.id]: e.target.value })} /></label>
            <button className="primary" disabled={!callTool[s.id]} onClick={() => void act(async () => {
              let parsed: Record<string, unknown>;
              try { parsed = JSON.parse(callArgs[s.id] ?? '{}') as Record<string, unknown>; }
              catch { throw new Error('Invalid JSON arguments'); }
              const r = await api.mcpCall(s.id, callTool[s.id], parsed);
              const text = JSON.stringify(r, null, 2);
              setCallOut({ ...callOut, [s.id]: text });
              return `${s.name} · ${callTool[s.id]}: OK`;
            })}>{t.call}</button>
            {callOut[s.id] && <pre className="termout" style={{ marginTop: 8 }}>{callOut[s.id]}</pre>}
            </div>
        ))}</div>
      )}
    </div>
  );
}

function ServersView({ t, servers, act }: { t: T; servers: SshServer[]; act: Act }) {
  const [label, setLabel] = useState(''); const [host, setHost] = useState('');
  const [username, setUsername] = useState(''); const [port, setPort] = useState(22); const [paths, setPaths] = useState('/opt');
  const [execCmd, setExecCmd] = useState<Record<string, string>>({});
  const [execApproved, setExecApproved] = useState<Record<string, boolean>>({});
  const [execOut, setExecOut] = useState<Record<string, string>>({});
  return (
    <div>
      <h2>{t.servers}</h2><p className="sub">SSH · per-agent, per-path permissions</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const s = await api.createSsh({ label, host, port, username, allowed_paths: paths.split(',').map((p) => p.trim()).filter(Boolean) });
        setLabel(''); setHost(''); return `SSH server saved: ${s.label}`;
      }); }}>
        <h3>{t.addServer}</h3>
        <div className="formgrid">
          <label>{t.label}<input required value={label} onChange={(e) => setLabel(e.target.value)} /></label>
          <label>{t.host}<input required value={host} onChange={(e) => setHost(e.target.value)} placeholder="203.0.113.10" /></label>
          <label>{t.username}<input value={username} onChange={(e) => setUsername(e.target.value)} /></label>
          <label>Port<input type="number" value={port} onChange={(e) => setPort(Number(e.target.value))} /></label>
        </div>
        <label>Allowed paths<input value={paths} onChange={(e) => setPaths(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {servers.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{servers.map((s) => (
          <div className="card" key={s.id}><h3>{s.label}</h3>
            <p>{s.username ? `${s.username}@` : ''}{s.host}:{s.port ?? 22}</p>
            <p>{(s.allowed_paths ?? []).join(', ')}</p>
            <label>{t.command}<input dir="ltr" value={execCmd[s.id] ?? ''} placeholder="ls /opt"
              onChange={(e) => setExecCmd({ ...execCmd, [s.id]: e.target.value })} /></label>
            <label className="row"><input type="checkbox" style={{ width: 'auto' }} checked={!!execApproved[s.id]}
              onChange={(e) => setExecApproved({ ...execApproved, [s.id]: e.target.checked })} />{t.approved}</label>
            <button className="primary" disabled={!execCmd[s.id]} onClick={() => void act(async () => {
              const r = await api.sshExec(s.id, execCmd[s.id], !!execApproved[s.id]);
              const text = [r.stdout, r.stderr, r.detail].filter(Boolean).join('\n') || `(exit ${r.exit_code ?? 0})`;
              setExecOut({ ...execOut, [s.id]: text });
              return `${s.label}: ${r.ok === false ? 'FAILED' : 'OK'}`;
            })}>{t.execRemote}</button>
            {execOut[s.id] && <pre className="termout" style={{ marginTop: 8 }}>{execOut[s.id]}</pre>}
            </div>
        ))}</div>
      )}
    </div>
  );
}

function Terminal({ t, height, open, toggle }: { t: T; height: number; open: boolean; toggle: () => void }) {
  const [command, setCommand] = useState('');
  const [approved, setApproved] = useState(false);
  const [lines, setLines] = useState<string[]>(['EASY DEV terminal — commands run through the backend approval gateway.']);
  const outRef = useRef<HTMLDivElement>(null);
  useEffect(() => { outRef.current?.scrollTo({ top: outRef.current.scrollHeight }); }, [lines, open]);
  const run = async () => {
    if (!command.trim()) return;
    setLines((l) => [...l, `$ ${command}`]);
    try {
      const r = await api.terminalRun(command, approved);
      const text = [r.stdout, r.stderr, r.detail].filter(Boolean).join('\n') || `(exit ${r.exit_code ?? 0})`;
      setLines((l) => [...l, text]);
    } catch (e) {
      setLines((l) => [...l, `Error: ${e instanceof Error ? e.message : String(e)}`]);
    }
    setCommand('');
  };
  return (
    <footer className="bottom" style={{ height: open ? height : 34 }}>
      <div className="bottomhead">
        <strong>{t.terminal}</strong>
        <button className="ghost" onClick={toggle}>{open ? '▾' : '▴'}</button>
      </div>
      {open && (
        <>
          <div className="termout" ref={outRef}>{lines.join('\n')}</div>
          <form className="termin" onSubmit={(e) => { e.preventDefault(); void run(); }}>
            <span>$</span>
            <input type="text" value={command} placeholder={t.command} onChange={(e) => setCommand(e.target.value)} />
            <label><input type="checkbox" checked={approved} onChange={(e) => setApproved(e.target.checked)} />{t.approved}</label>
            <button className="primary" type="submit">{t.run}</button>
          </form>
        </>
      )}
    </footer>
  );
}

function MemoryView({ t, items, act }: { t: T; items: MemoryItem[]; act: Act }) {
  const [q, setQ] = useState(''); const [found, setFound] = useState<MemoryItem[] | null>(null);
  const [scope, setScope] = useState('project'); const [title, setTitle] = useState('');
  const [content, setContent] = useState(''); const [tags, setTags] = useState('');
  const shown = found ?? items;
  return (
    <div>
      <h2>{t.memory}</h2><p className="sub">user · project · agent · task · team</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const r = await api.searchMemory(q); setFound(r); return `${t.search}: ${r.length}`;
      }); }}>
        <div className="row"><input className="grow" value={q} placeholder={t.search} onChange={(e) => setQ(e.target.value)} />
          <button className="primary" type="submit">{t.search}</button>
          {found && <button type="button" onClick={() => setFound(null)}>{t.refresh}</button>}</div>
      </form>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const m = await api.createMemory({ scope, title, content, tags: tags.split(',').map((x) => x.trim()).filter(Boolean) });
        setTitle(''); setContent(''); setFound(null); return `${t.memory}: ${m.title}`;
      }); }}>
        <h3>{t.addMemory}</h3>
        <div className="formgrid">
          <label>{t.scope}<select value={scope} onChange={(e) => setScope(e.target.value)}>
            {['user', 'project', 'agent', 'task', 'team'].map((s) => <option key={s} value={s}>{s}</option>)}
          </select></label>
          <label>{t.title}<input required value={title} onChange={(e) => setTitle(e.target.value)} /></label>
        </div>
        <label>{t.content}<textarea required rows={4} value={content} onChange={(e) => setContent(e.target.value)} /></label>
        <label>tags<input value={tags} placeholder="architecture, auth" onChange={(e) => setTags(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {shown.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{shown.map((m) => (
          <div className="card" key={m.id}><h3>{m.title}</h3>
            <p><span className="badge">{m.scope}</span> {(m.tags ?? []).join(', ')}</p>
            <p>{m.content.slice(0, 400)}</p>
            <button onClick={() => void act(async () => { await api.deleteMemory(m.id); setFound(null); return `${m.title} deleted.`; })}>{t.delete}</button>
          </div>
        ))}</div>
      )}
    </div>
  );
}

function AnalyticsView({ t, data, usage, audit }: { t: T; data: Analytics | null; usage: UsageRecord[]; audit: AuditLog[] }) {
  const usageSection = (
    <div style={{ marginTop: 22 }}>
      <h3>{t.usage}</h3>
      {usage.length === 0 ? <div className="empty">{t.empty}</div> : usage.slice(0, 50).map((u, i) => (
        <div className="accountrow" key={u.id ?? i}>
          <div className="grow"><strong>{u.model ?? u.provider_id ?? '—'}</strong>
            <small>{u.created_at ? new Date(u.created_at).toLocaleString() : ''}</small></div>
          <span className="badge">{u.tokens ?? ((u.input_tokens ?? 0) + (u.output_tokens ?? 0))} tokens</span>
          {u.cost !== undefined && <span className="badge">${String(u.cost)}</span>}
        </div>
      ))}
      <h3 style={{ marginTop: 22 }}>{t.audit}</h3>
      {audit.length === 0 ? <div className="empty">{t.empty}</div> : audit.slice(0, 50).map((a, i) => (
        <div className="event" key={a.id ?? i}>
          <span className="t">{a.action ?? 'audit'}</span>{' '}
          <span className="time">{a.created_at ? new Date(a.created_at).toLocaleString() : ''}</span>
          <p>{[a.actor, a.detail].filter(Boolean).join(' · ')}</p>
        </div>
      ))}
    </div>
  );
  if (!data) return (<div><h2>{t.analytics}</h2><div className="empty">{t.empty}</div>{usageSection}</div>);
  const section = (title: string, rec?: Record<string, number>) => (
    <div className="card"><h3>{title}</h3>
      {!rec || Object.keys(rec).length === 0 ? <p>{t.empty}</p> :
        Object.entries(rec).map(([k, v]) => (
          <div className="row" key={k} style={{ justifyContent: 'space-between' }}><span>{k}</span><strong>{v}</strong></div>
        ))}
    </div>
  );
  return (
    <div>
      <h2>{t.analytics}</h2><p className="sub">/api/analytics</p>
      <div className="grid">
        <div className="card"><h3>{t.agents}</h3><p style={{ fontSize: 28 }}>{data.agents ?? 0}</p></div>
        <div className="card"><h3>{t.failovers}</h3><p style={{ fontSize: 28 }}>{data.failovers ?? 0}</p></div>
        <div className="card"><h3>{t.totalMessages}</h3><p style={{ fontSize: 28 }}>{data.messages ?? 0}</p></div>
        {section(t.tasks, data.tasks_by_status)}
        {section(t.accounts, data.accounts_by_provider)}
        {section(t.events, data.events_by_type)}
      </div>
      {usageSection}
    </div>
  );
}

function WorkflowsView({ t, workflows, act }: { t: T; workflows: Workflow[]; act: Act }) {
  const [goal, setGoal] = useState<Record<string, string>>({});
  const [results, setResults] = useState<Record<string, string>>({});
  const [name, setName] = useState(''); const [steps, setSteps] = useState('Project Manager: Plan\nSenior Backend Developer: Implement\nQA Engineer: Test');
  return (
    <div>
      <h2>{t.workflows}</h2><p className="sub">PLAN → ARCHITECTURE → IMPLEMENTATION → TESTING → REVIEW → SECURITY → DELIVERY</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const parsed = steps.split('\n').map((l) => l.trim()).filter(Boolean).map((l) => {
          const [role, ...rest] = l.split(':'); return { agent_role: role.trim(), title: rest.join(':').trim() || role.trim() };
        });
        const w = await api.createWorkflow({ name, steps: parsed }); setName(''); return `${t.workflows}: ${w.name}`;
      }); }}>
        <h3>+ {t.workflows}</h3>
        <label>{t.name}<input required value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>steps (role: title)<textarea dir="ltr" rows={4} value={steps} onChange={(e) => setSteps(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {workflows.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{workflows.map((w) => (
          <div className="card" key={w.id}><h3>{w.name}</h3>
            {(w.steps ?? []).map((s, i) => <p key={i}>{i + 1}. {s.agent_role ?? ''} — {s.title ?? ''}</p>)}
            <label>{t.goal}<input value={goal[w.id] ?? ''} onChange={(e) => setGoal({ ...goal, [w.id]: e.target.value })} /></label>
            <button className="primary" disabled={!goal[w.id]} onClick={() => void act(async () => {
              const r = await api.runWorkflow(w.id, goal[w.id]);
              setResults({ ...results, [w.id]: JSON.stringify(r, null, 2) });
              return `${w.name}: done`;
            })}>{t.runWorkflow}</button>
            {results[w.id] && (<><h4>{t.results}</h4><pre className="termout">{results[w.id]}</pre></>)}
          </div>
        ))}</div>
      )}
    </div>
  );
}

function GitView({ t, act, fileChanges, agents }: { t: T; act: Act; fileChanges: FileChange[]; agents: Agent[] }) {
  const [root, setRoot] = useState('.'); const [message, setMessage] = useState('');
  const [approved, setApproved] = useState(false); const [out, setOut] = useState('');
  const show = (label: string, fn: () => Promise<unknown>) => void act(async () => {
    const r = await fn();
    setOut(typeof r === 'string' ? r : JSON.stringify(r, null, 2));
    return label;
  });
  return (
    <div>
      <h2>{t.git}</h2><p className="sub">status · diff · log · commit</p>
      <div className="form">
        <label>{t.root}<input dir="ltr" value={root} onChange={(e) => setRoot(e.target.value)} /></label>
        <div className="row">
          <button onClick={() => show(`${t.git} status`, () => api.gitStatus(root))}>{t.status}</button>
          <button onClick={() => show(`${t.git} ${t.diff}`, () => api.gitDiff(root))}>{t.diff}</button>
          <button onClick={() => show(`${t.git} ${t.history}`, () => api.gitLog(root))}>{t.history}</button>
        </div>
        <label>{t.messageText}<input value={message} onChange={(e) => setMessage(e.target.value)} /></label>
        <label className="row"><input type="checkbox" style={{ width: 'auto' }} checked={approved}
          onChange={(e) => setApproved(e.target.checked)} />{t.approveCommit}</label>
        <button className="primary" disabled={!message} onClick={() => show(`${t.commit}: ${message}`,
          () => api.gitCommit(root, message, approved))}>{t.commit}</button>
      </div>
      {out && (<><h3>{t.output}</h3><pre className="termout" dir="ltr">{out}</pre></>)}
      <FileChangesReview t={t} changes={fileChanges} agents={agents} act={act} />
    </div>
  );
}

function FileChangesReview({ t, changes, agents, act }: { t: T; changes: FileChange[]; agents: Agent[]; act: Act }) {
  const [path, setPath] = useState(''); const [content, setContent] = useState(''); const [agentId, setAgentId] = useState('');
  return (
    <div style={{ marginTop: 26 }}>
      <h3>{t.fileChanges}</h3>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const c = await api.proposeFileChange({ path, content, agent_id: agentId || undefined });
        setPath(''); setContent(''); return `${t.propose}: ${c.path ?? path} (${c.status ?? 'pending'})`;
      }); }}>
        <h3>{t.propose}</h3>
        <label>{t.filePath}<input required dir="ltr" value={path} onChange={(e) => setPath(e.target.value)} /></label>
        <label>{t.content}<textarea required dir="ltr" rows={6} value={content} onChange={(e) => setContent(e.target.value)} /></label>
        <label>{t.assignAgent}<select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
          <option value="">—</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
        <button className="primary" type="submit">{t.propose}</button>
      </form>
      {changes.length === 0 ? <div className="empty">{t.empty}</div> : changes.map((c) => (
        <div className="card" key={c.id} style={{ marginBottom: 12 }}>
          <div className="row" style={{ justifyContent: 'space-between' }}>
            <strong dir="ltr">{c.path ?? c.id}</strong>
            <span className={`badge ${c.status === 'applied' ? 'ok' : c.status === 'rejected' ? 'danger' : 'warn'}`}>{c.status ?? 'pending'}</span>
          </div>
          {c.diff && <pre className="termout" dir="ltr" style={{ marginTop: 10 }}>{c.diff}</pre>}
          {!c.diff && c.content && <pre className="termout" dir="ltr" style={{ marginTop: 10 }}>{c.content}</pre>}
          <div className="row" style={{ marginTop: 10 }}>
            <button className="primary" onClick={() => void act(async () => { await api.applyFileChange(c.id); return `${t.apply}: ${c.path ?? c.id}`; })}>{t.apply}</button>
            <button onClick={() => void act(async () => { await api.rejectFileChange(c.id); return `${t.reject}: ${c.path ?? c.id}`; })}>{t.reject}</button>
            <button onClick={() => void act(async () => { await api.revertFileChange(c.id); return `${t.revert}: ${c.path ?? c.id}`; })}>{t.revert}</button>
          </div>
        </div>
      ))}
    </div>
  );
}

function HooksManager({ t, hooks, act }: { t: T; hooks: Hook[]; act: Act }) {
  const [event, setEvent] = useState('before_terminal'); const [action, setAction] = useState('block_pattern');
  const [pattern, setPattern] = useState('');
  const [presets, setPresets] = useState<HookPreset[]>([]);
  useEffect(() => { api.hookPresets().then(setPresets).catch(() => setPresets([])); }, [hooks]);
  return (
    <div style={{ marginTop: 22 }}>
      <h3>{t.hooks}</h3>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const h = await api.createHook({ event, action, pattern: pattern || undefined, enabled: true });
        setPattern(''); return `${t.hooks}: ${h.event} · ${h.action}`;
      }); }}>
        <h3>{t.addHook}</h3>
        <div className="formgrid">
          <label>{t.event}<select value={event} onChange={(e) => setEvent(e.target.value)}>
            {['before_terminal', 'before_file_write', 'before_task', 'after_file_write', 'after_terminal', 'before_completion', 'after_completion']
              .map((ev) => <option key={ev} value={ev}>{ev}</option>)}
          </select></label>
          <label>{t.action}<select value={action} onChange={(e) => setAction(e.target.value)}>
            <option value="log">log</option><option value="block_pattern">block_pattern</option>
          </select></label>
        </div>
        <label>{t.pattern}<input dir="ltr" value={pattern} placeholder="rm -rf" onChange={(e) => setPattern(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {presets.length > 0 && (<div style={{ margin: '10px 0' }}>
        <h3>{t.hookPresets}</h3>
        {presets.map((pr) => (
          <div className="row" key={pr.preset_id} style={{ justifyContent: 'space-between', padding: '4px 0' }}>
            <span>{pr.name} — <span style={{ color: 'var(--muted)' }}>{pr.description}</span></span>
            <button disabled={pr.installed} onClick={() => void act(async () => {
              await api.installHookPreset(pr.preset_id); return `${t.hooks}: ${pr.name}`;
            })}>{pr.installed ? t.installed : t.install}</button>
          </div>
        ))}
      </div>)}
      {hooks.length === 0 ? <div className="empty">{t.empty}</div> : hooks.map((h) => (
        <div className="row" key={h.id} style={{ justifyContent: 'space-between', padding: '6px 0' }}>
          <span>{h.event} · {h.action}{h.pattern ? ` · ${h.pattern}` : ''}</span>
          <button onClick={() => void act(async () => { await api.deleteHook(h.id); return `${t.hooks}: deleted`; })}>{t.delete}</button>
        </div>
      ))}
    </div>
  );
}

function AuthView({ t, me, act, go }: { t: T; me: User | null; act: Act; go: (v: View) => void }) {
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState(''); const [password, setPassword] = useState(''); const [name, setName] = useState('');
  if (me) return (
    <div><h2>{t.login}</h2><p className="sub">{t.authHint}</p>
      <div className="card"><h3>{me.name || me.email || 'user'}</h3><p>{me.email ?? ''}</p>
        <button className="primary" onClick={() => go('home')}>{t.home}</button></div></div>
  );
  return (
    <div>
      <h2>{mode === 'login' ? t.login : t.register}</h2><p className="sub">{t.authHint}</p>
      <div className="tabs">
        <button className={`tab ${mode === 'login' ? 'active' : ''}`} onClick={() => setMode('login')}>{t.login}</button>
        <button className={`tab ${mode === 'register' ? 'active' : ''}`} onClick={() => setMode('register')}>{t.register}</button>
      </div>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const r = mode === 'login'
          ? await api.login({ email, password })
          : await api.register({ email, password, name: name || undefined });
        const token = extractToken(r);
        if (!token) throw new Error('No session token returned by backend.');
        setSessionToken(token); setPassword(''); go('home');
        return `${mode === 'login' ? t.login : t.register}: ${r.user?.email ?? email}`;
      }); }}>
        {mode === 'register' && <label>{t.name}<input value={name} onChange={(e) => setName(e.target.value)} /></label>}
        <label>{t.email}<input required type="email" dir="ltr" autoComplete="email" value={email}
          onChange={(e) => setEmail(e.target.value)} /></label>
        <label>{t.password}<input required type="password" dir="ltr"
          autoComplete={mode === 'login' ? 'current-password' : 'new-password'} value={password}
          onChange={(e) => setPassword(e.target.value)} /></label>
        <button className="primary" type="submit" style={{ width: '100%' }}>
          {mode === 'login' ? t.login : t.register}</button>
      </form>
    </div>
  );
}

function ProjectsView({ t, projects, workspaces, act }: {
  t: T; projects: Project[]; workspaces: Workspace[]; act: Act;
}) {
  const [name, setName] = useState(''); const [repoUrl, setRepoUrl] = useState('');
  const [path, setPath] = useState(''); const [wsId, setWsId] = useState('');
  const [wsName, setWsName] = useState('');
  return (
    <div>
      <h2>{t.projects}</h2><p className="sub">{projects.length} · {workspaces.length} workspace(s)</p>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const w = await api.createWorkspace({ name: wsName }); setWsName(''); return `Workspace: ${w.name}`;
      }); }}>
        <h3>+ Workspace</h3>
        <label>{t.name}<input required value={wsName} onChange={(e) => setWsName(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      <form className="form" onSubmit={(e) => { e.preventDefault(); void act(async () => {
        const pr = await api.createProject({
          name, repo_url: repoUrl || undefined, path: path || undefined,
          workspace_id: wsId || workspaces[0]?.id || undefined,
        });
        setName(''); setRepoUrl(''); setPath(''); return `${t.projects}: ${pr.name}`;
      }); }}>
        <h3>+ {t.projects}</h3>
        <label>{t.name}<input required value={name} onChange={(e) => setName(e.target.value)} /></label>
        <label>Workspace<select value={wsId} onChange={(e) => setWsId(e.target.value)}>
          <option value="">—</option>{workspaces.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}</select></label>
        <label>{t.repoUrl}<input dir="ltr" value={repoUrl} placeholder="https://github.com/owner/repo.git"
          onChange={(e) => setRepoUrl(e.target.value)} /></label>
        <label>{t.filePath}<input dir="ltr" value={path} placeholder="projects/my-app"
          onChange={(e) => setPath(e.target.value)} /></label>
        <button className="primary" type="submit">{t.save}</button>
      </form>
      {projects.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="grid">{projects.map((pr) => (
          <div className="card" key={pr.id}><h3>{pr.name}</h3>
            {pr.repo_url && <p dir="ltr">{pr.repo_url}</p>}
            {pr.path && <p dir="ltr">{pr.path}</p>}
            <span className="badge">{pr.status ?? 'ready'}</span>
            <div className="row" style={{ marginTop: 10 }}>
              <button className="primary" disabled={!pr.repo_url} onClick={() => void act(async () => {
                const r = await api.cloneProject(pr.id);
                return `${t.clone}: ${pr.name} — ${typeof r === 'string' ? r : JSON.stringify(r)}`;
              })}>{t.clone}</button>
            </div></div>
        ))}</div>
      )}
    </div>
  );
}

function ApprovalsView({ t, approvals, act }: { t: T; approvals: Approval[]; act: Act }) {
  const pending = approvals.filter((a) => (a.status ?? 'pending') === 'pending');
  const rest = approvals.filter((a) => (a.status ?? 'pending') !== 'pending');
  const row = (a: Approval) => (
    <div className="card" key={a.id} style={{ marginBottom: 12 }}>
      <div className="row" style={{ justifyContent: 'space-between' }}>
        <strong>{a.title ?? a.kind ?? a.id}</strong>
        <span className={`badge ${a.status === 'approved' ? 'ok' : a.status === 'rejected' ? 'danger' : 'warn'}`}>
          {a.status ?? 'pending'}</span>
      </div>
      {a.kind && <p>{a.kind}</p>}
      {a.description && <p>{a.description}</p>}
      {a.payload !== undefined && a.payload !== null &&
        <pre className="termout" dir="ltr" style={{ marginTop: 8 }}>{JSON.stringify(a.payload, null, 2)}</pre>}
      {(a.status ?? 'pending') === 'pending' && (
        <div className="row" style={{ marginTop: 10 }}>
          <button className="primary" onClick={() => void act(async () => {
            await api.approveApproval(a.id); return `${t.approve}: ${a.title ?? a.id}`;
          })}>{t.approve}</button>
          <button onClick={() => void act(async () => {
            await api.rejectApproval(a.id); return `${t.reject}: ${a.title ?? a.id}`;
          })}>{t.reject}</button>
        </div>
      )}
    </div>
  );
  return (
    <div>
      <h2>{t.approvals}</h2><p className="sub">{t.pending}: {pending.length}</p>
      {pending.length === 0 ? <div className="empty">{t.noApprovals}</div> : pending.map(row)}
      {rest.length > 0 && (<><h3 style={{ marginTop: 22 }}>{t.history}</h3>{rest.map(row)}</>)}
    </div>
  );
}

function itemTitle(x: Record<string, unknown>): string {
  const v = x.full_name ?? x.name ?? x.title ?? x.path_with_namespace ?? x.id;
  return v === undefined ? JSON.stringify(x).slice(0, 120) : String(v);
}
function itemSub(x: Record<string, unknown>): string {
  const parts = [x.description, x.state, x.status, x.type, x.html_url, x.web_url]
    .filter((v) => typeof v === 'string' && v).slice(0, 2);
  return parts.join(' · ');
}

function IntegrationExplorer({ t, integrations, act }: { t: T; integrations: Integration[]; act: Act }) {
  const [selId, setSelId] = useState('');
  const [ownerRepo, setOwnerRepo] = useState('');
  const [projectId, setProjectId] = useState('');
  const [zoneId, setZoneId] = useState('');
  const [items, setItems] = useState<Record<string, unknown>[]>([]);
  const [heading, setHeading] = useState('');
  const sel = integrations.find((i) => i.id === selId) ?? integrations[0];
  const loadList = (label: string, fn: () => Promise<unknown>) => void act(async () => {
    const r = await fn();
    const list = asList<Record<string, unknown>>(r);
    setItems(list); setHeading(label);
    return `${label}: ${list.length}`;
  });
  const [owner, repo] = ownerRepo.split('/').map((x) => x.trim());
  return (
    <div style={{ marginTop: 26 }}>
      <h3>{t.explorer}</h3>
      {integrations.length === 0 ? <div className="empty">{t.empty}</div> : (
        <div className="form">
          <label>{t.selectIntegration}
            <select value={sel?.id ?? ''} onChange={(e) => setSelId(e.target.value)}>
              {integrations.map((i) => <option key={i.id} value={i.id}>{i.kind} · {i.label}</option>)}
            </select></label>
          {sel?.kind === 'github' && (<>
            <div className="row">
              <button onClick={() => loadList(t.repos, () => api.githubRepos(sel.id))}>{t.repos}</button>
              <button onClick={() => loadList('Actions', () => api.githubActions(sel.id))}>Actions</button>
            </div>
            <label>owner/repo<input dir="ltr" value={ownerRepo} placeholder="owner/repo"
              onChange={(e) => setOwnerRepo(e.target.value)} /></label>
            <div className="row">
              <button disabled={!owner || !repo} onClick={() => loadList(t.branches, () => api.githubBranches(sel.id, owner, repo))}>{t.branches}</button>
              <button disabled={!owner || !repo} onClick={() => loadList(t.pullRequests, () => api.githubPulls(sel.id, owner, repo))}>{t.pullRequests}</button>
              <button disabled={!owner || !repo} onClick={() => loadList(t.issues, () => api.githubIssues(sel.id, owner, repo))}>{t.issues}</button>
              <button disabled={!owner || !repo} onClick={() => loadList(t.history, () => api.githubCommits(sel.id, owner, repo))}>{t.history}</button>
            </div>
          </>)}
          {sel?.kind === 'gitlab' && (<>
            <div className="row">
              <button onClick={() => loadList(t.projects, () => api.gitlabProjects(sel.id))}>{t.projects}</button>
            </div>
            <label>Project ID<input dir="ltr" value={projectId} onChange={(e) => setProjectId(e.target.value)} /></label>
            <div className="row">
              <button disabled={!projectId} onClick={() => loadList(t.pullRequests, () => api.gitlabMergeRequests(sel.id, projectId))}>{t.pullRequests}</button>
              <button disabled={!projectId} onClick={() => loadList('Pipelines', () => api.gitlabPipelines(sel.id, projectId))}>Pipelines</button>
              <button disabled={!projectId} onClick={() => loadList(t.branches, () => api.gitlabBranches(sel.id, projectId))}>{t.branches}</button>
            </div>
          </>)}
          {sel?.kind === 'cloudflare' && (<>
            <div className="row">
              <button onClick={() => loadList(t.accounts, () => api.cloudflareAccounts(sel.id))}>{t.accounts}</button>
              <button onClick={() => loadList(t.zones, () => api.cloudflareZones(sel.id))}>{t.zones}</button>
              <button onClick={() => loadList('Workers', () => api.cloudflareWorkers(sel.id))}>Workers</button>
              <button onClick={() => loadList('Pages', () => api.cloudflarePages(sel.id))}>Pages</button>
            </div>
            <label>Zone ID<input dir="ltr" value={zoneId} onChange={(e) => setZoneId(e.target.value)} /></label>
            <div className="row">
              <button disabled={!zoneId} onClick={() => loadList('DNS', () => api.cloudflareDns(sel.id, zoneId))}>DNS</button>
            </div>
          </>)}
        </div>
      )}
      {heading && (<>
        <h4>{heading}</h4>
        {items.length === 0 ? <div className="empty">{t.empty}</div> : items.slice(0, 100).map((x, i) => (
          <div className="accountrow" key={String(x.id ?? i)}>
            <div className="grow"><strong dir="ltr">{itemTitle(x)}</strong>
              {itemSub(x) && <small dir="ltr">{itemSub(x)}</small>}</div>
          </div>
        ))}
      </>)}
    </div>
  );
}

function ConnectWizard({ t, agents, act }: { t: T; agents: Agent[]; act: Act }) {
  const [step, setStep] = useState(1);
  const [providerId, setProviderId] = useState('openai');
  const [method, setMethod] = useState<'api_key' | 'oauth'>('api_key');
  const [label, setLabel] = useState(''); const [key, setKey] = useState('');
  const [account, setAccount] = useState<Account | null>(null);
  const [models, setModels] = useState<string[]>([]);
  const [model, setModel] = useState(''); const [agentId, setAgentId] = useState('');
  const steps = [t.provider, t.method, t.authenticate, t.test, t.models, t.assign];
  return (
    <div className="card" style={{ marginBottom: 16 }}>
      <h3>{t.wizard}</h3>
      <div className="teamstrip" aria-label={t.wizard}>
        {steps.map((labelText, i) => (
          <span key={labelText} className="agentchip"
            style={step === i + 1 ? { background: 'var(--accent-soft)', fontWeight: 900 } : undefined}>
            {i + 1}. {labelText}</span>
        ))}
      </div>
      {step === 1 && (<>
        <label>{t.provider}<select value={providerId} onChange={(e) => setProviderId(e.target.value)}>
          {AI_CARDS.map((c) => <option key={c.providerId} value={c.providerId}>{c.name} ({c.sub})</option>)}
          <option value="openrouter">OpenRouter</option><option value="xai">xAI</option>
          <option value="deepseek">DeepSeek</option><option value="mistral">Mistral</option>
          <option value="ollama">Ollama (local)</option><option value="custom-openai">Custom OpenAI-compatible</option>
        </select></label>
        <button className="primary" onClick={() => setStep(2)}>{t.next}</button>
      </>)}
      {step === 2 && (<>
        <label>{t.method}<select value={method} onChange={(e) => setMethod(e.target.value as 'api_key' | 'oauth')}>
          <option value="api_key">API key</option><option value="oauth">OAuth / Google</option>
        </select></label>
        <p className="hint">{t.passwordHint}</p>
        <div className="row"><button onClick={() => setStep(1)}>{t.back}</button>
          <button className="primary" onClick={() => setStep(3)}>{t.next}</button></div>
      </>)}
      {step === 3 && (method === 'oauth' ? (<>
        <p className="hint">{t.googleHint}</p>
        <div className="row"><button onClick={() => setStep(2)}>{t.back}</button></div>
      </>) : (
        <form onSubmit={(e) => { e.preventDefault(); void act(async () => {
          const acc = await api.createAccount({
            provider_id: providerId, label: label || providerId, auth_type: 'api_key', api_key: key, enabled: true,
          });
          setAccount(acc); setKey(''); setStep(4);
          return `${t.authenticate}: ${acc.label}`;
        }); }}>
          <label>{t.label}<input value={label} onChange={(e) => setLabel(e.target.value)} placeholder={providerId} /></label>
          <label>{t.apiKey}<input required type="password" autoComplete="off" dir="ltr" value={key}
            onChange={(e) => setKey(e.target.value)} /></label>
          <div className="row"><button type="button" onClick={() => setStep(2)}>{t.back}</button>
            <button className="primary" type="submit">{t.authenticate}</button></div>
        </form>
      ))}
      {step === 4 && (<>
        <p>{account ? `${account.label} · ${providerId}` : t.empty}</p>
        <div className="row">
          <button onClick={() => setStep(3)}>{t.back}</button>
          <button className="primary" disabled={!account} onClick={() => void act(async () => {
            const r = await api.testAccount(account!.id);
            setModels(r.models ?? []); setModel(r.models?.[0] ?? ''); setStep(5);
            return `${t.test}: ${r.ok ? 'OK' : 'FAILED'} — ${r.detail}`;
          })}>{t.test}</button>
        </div>
      </>)}
      {step === 5 && (<>
        {models.length === 0 ? <div className="empty">{t.empty}</div> : (
          <label>{t.models}<select value={model} onChange={(e) => setModel(e.target.value)}>
            {models.map((m) => <option key={m} value={m}>{m}</option>)}</select></label>
        )}
        <div className="row"><button onClick={() => setStep(4)}>{t.back}</button>
          <button className="primary" onClick={() => setStep(6)}>{t.next}</button></div>
      </>)}
      {step === 6 && (<>
        <label>{t.assignAgent}<select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
          <option value="">—</option>{agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}</select></label>
        <div className="row"><button onClick={() => setStep(5)}>{t.back}</button>
          <button className="primary" disabled={!agentId || !account} onClick={() => void act(async () => {
            await api.patchAgent(agentId, { account_id: account!.id, model: model || null });
            setStep(1); setAccount(null); setModels([]);
            return `${t.assign}: ${account!.label}${model ? ` · ${model}` : ''}`;
          })}>{t.finish}</button></div>
      </>)}
    </div>
  );
}

/* ---------------- Coding workspace (CONTRACT4) ---------------- */

function parseToolCalls(m: SessionMessage): ToolCall[] {
  const raw = m.tool_calls;
  if (Array.isArray(raw)) return raw;
  if (typeof raw === 'string' && raw.trim()) {
    try { const v = JSON.parse(raw) as unknown; return Array.isArray(v) ? (v as ToolCall[]) : []; } catch { return []; }
  }
  return [];
}
function argsSummary(tc: ToolCall): string {
  const a = tc.args ?? tc.arguments;
  if (a == null) return '';
  const s = typeof a === 'string' ? a : JSON.stringify(a);
  return s.length > 140 ? `${s.slice(0, 140)}…` : s;
}
function resultText(tc: ToolCall): string {
  if (tc.result_summary) return tc.result_summary;
  if (tc.result == null) return '';
  return typeof tc.result === 'string' ? tc.result : JSON.stringify(tc.result, null, 2);
}

function DiffView({ diff }: { diff: string }) {
  return (
    <pre className="diffview" dir="ltr">
      {diff.split('\n').map((line, i) => (
        <span key={i} className={
          line.startsWith('+') && !line.startsWith('+++') ? 'diff-add'
          : line.startsWith('-') && !line.startsWith('---') ? 'diff-del'
          : line.startsWith('@@') ? 'diff-hunk' : undefined}>{line}{'\n'}</span>
      ))}
    </pre>
  );
}

function ToolCard({ t, tc }: { t: T; tc: ToolCall }) {
  const res = resultText(tc);
  return (
    <details className="toolcard">
      <summary>
        <span className="badge">{t.toolCall}</span>{' '}
        <code dir="ltr">{tc.name}</code>{' '}
        <span className="toolargs" dir="ltr">{argsSummary(tc)}</span>
      </summary>
      {res && <pre className="toolresult" dir="ltr">{res}</pre>}
    </details>
  );
}

function CodeView({ t, accounts, agents, projects, events, act, go }: {
  t: T; accounts: Account[]; agents: Agent[]; projects: Project[]; events: EventItem[];
  act: Act; go: (v: View) => void;
}) {
  const [sessions, setSessions] = useState<CodingSession[]>([]);
  const [activeId, setActiveId] = useState('');
  const [msgs, setMsgs] = useState<SessionMessage[]>([]);
  const [search, setSearch] = useState('');
  const [title, setTitle] = useState('');
  const [root, setRoot] = useState('');
  const [projectId, setProjectId] = useState('');
  const [agentId, setAgentId] = useState('');
  const [accountId, setAccountId] = useState('');
  const [model, setModel] = useState('');
  const [perm, setPerm] = useState<'ask' | 'auto'>('ask');
  const [plan, setPlan] = useState(false);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [liveText, setLiveText] = useState('');
  const [liveTools, setLiveTools] = useState<ToolCall[]>([]);
  const [liveDiff, setLiveDiff] = useState('');
  const [liveFiles, setLiveFiles] = useState<string[]>([]);
  const [failover, setFailover] = useState(false);
  const [drawer, setDrawer] = useState(false);
  const [tree, setTree] = useState<string[]>([]);
  const [treeQ, setTreeQ] = useState('');
  const [gitInfo, setGitInfo] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);

  const active = sessions.find((s) => s.id === activeId);
  const loadSessions = useCallback(async (q = '') => {
    try {
      const list = asList<CodingSession>(await api.sessions(q));
      setSessions(list);
      return list;
    } catch { return []; }
  }, []);
  const loadMsgs = useCallback(async (id: string) => {
    if (!id) { setMsgs([]); return; }
    try { setMsgs(asList<SessionMessage>(await api.sessionMessages(id))); }
    catch { setMsgs([]); }
  }, []);

  useEffect(() => {
    void (async () => {
      const list = await loadSessions();
      const first = list.find((s) => !s.archived) ?? list[0];
      if (first) { setActiveId(first.id); await loadMsgs(first.id); }
    })();
  }, [loadSessions, loadMsgs]);

  useEffect(() => {
    const r = active?.root || root || '.';
    void api.workspaceTree(r).then((v) => {
      const flat: string[] = [];
      const walk = (n: unknown, depth: number) => {
        if (typeof n === 'string') { flat.push(n); return; }
        if (Array.isArray(n)) { n.forEach((x) => walk(x, depth)); return; }
        if (n && typeof n === 'object') {
          const o = n as Record<string, unknown>;
          const name = String(o.path ?? o.name ?? '');
          if (name) flat.push(`${'  '.repeat(depth)}${name}${o.type === 'dir' || o.children ? '/' : ''}`);
          if (o.children) walk(o.children, depth + 1);
          if (o.entries) walk(o.entries, depth);
          if (o.files) walk(o.files, depth);
          if (o.tree) walk(o.tree, depth);
        }
      };
      walk(v, 0); setTree(flat.slice(0, 400));
    }).catch(() => setTree([]));
    void api.gitStatus(r).then((v) => setGitInfo(
      typeof v === 'string' ? v : JSON.stringify(v, null, 2))).catch(() => setGitInfo(''));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeId]);

  useEffect(() => {
    scrollRef.current?.scrollTo({ top: scrollRef.current.scrollHeight, behavior: 'smooth' });
  }, [msgs, liveText, liveTools, busy]);

  const select = (s: CodingSession) => {
    setActiveId(s.id); setDrawer(false);
    if (s.account_id) setAccountId(s.account_id);
    if (s.model) setModel(s.model);
    void loadMsgs(s.id);
  };
  const create = () => void act(async () => {
    const s = await api.createSession({
      title: title.trim() || undefined, root: root.trim() || undefined,
      project_id: projectId || undefined, agent_id: agentId || undefined,
      account_id: accountId || undefined, model: model.trim() || undefined,
    });
    setTitle('');
    await loadSessions(search);
    if (s.id) { setActiveId(s.id); setMsgs([]); }
    return `${t.newSession}: ${s.title ?? s.id}`;
  });
  const rename = (s: CodingSession) => {
    const next = window.prompt(t.sessionTitle, s.title ?? '');
    if (next == null || !next.trim()) return;
    void act(async () => {
      await api.patchSession(s.id, { title: next.trim() });
      await loadSessions(search);
      return `${t.rename}: ${next.trim()}`;
    });
  };
  const toggleArchive = (s: CodingSession) => void act(async () => {
    await api.patchSession(s.id, { archived: !s.archived });
    await loadSessions(search);
    return s.archived ? t.unarchive : t.archive;
  });
  const remove = (s: CodingSession) => {
    if (!window.confirm(`${t.delete}: ${s.title ?? s.id}?`)) return;
    void act(async () => {
      await api.deleteSession(s.id);
      if (activeId === s.id) { setActiveId(''); setMsgs([]); }
      await loadSessions(search);
      return t.delete;
    });
  };

  const send = async () => {
    const content = draft.trim();
    if (!content || busy) return;
    let sid = activeId;
    setBusy(true); setLiveText(''); setLiveTools([]); setLiveDiff(''); setLiveFiles([]); setFailover(false);
    try {
      if (!sid) {
        const s = await api.createSession({
          title: content.slice(0, 60), root: root.trim() || undefined,
          project_id: projectId || undefined, agent_id: agentId || undefined,
          account_id: accountId || undefined, model: model.trim() || undefined,
        });
        sid = s.id; setActiveId(sid);
        await loadSessions(search);
      }
      setDraft('');
      setMsgs((prev) => [...prev, { id: `local-${Date.now()}`, role: 'user', content }]);
      const body: Record<string, unknown> = {
        content, permission_mode: perm, plan_only: plan,
        ...(accountId ? { account_id: accountId } : {}),
        ...(model.trim() ? { model: model.trim() } : {}),
        ...(agentId ? { agent_id: agentId } : {}),
      };
      let streamed = false;
      try {
        const reply = await streamSessionMessage(sid, body, (ev) => {
          streamed = true;
          if (ev.type === 'token' || ev.type === 'chunk') setLiveText((p) => p + (ev.token ?? ev.content ?? ''));
          if (ev.type === 'tool_call') {
            const tc = ev.tool_call ?? { name: ev.name ?? 'tool', args: ev.args };
            setLiveTools((p) => [...p, tc]);
          }
          if (ev.type === 'tool_result') {
            setLiveTools((p) => {
              const copy = [...p];
              const idx = copy.map((x) => x.name).lastIndexOf(ev.name ?? '');
              const target = idx >= 0 ? idx : copy.length - 1;
              if (target >= 0) copy[target] = { ...copy[target], result_summary: ev.result_summary ?? resultText(ev as ToolCall) };
              return copy;
            });
          }
          if (ev.type === 'done') {
            if (ev.diff) setLiveDiff(ev.diff);
            if (ev.modified_files) setLiveFiles(ev.modified_files);
            if (ev.failovers?.length) setFailover(true);
            if (Array.isArray(ev.tool_calls) && ev.tool_calls.length) setLiveTools(ev.tool_calls as ToolCall[]);
          }
        });
        if (reply.diff) setLiveDiff(reply.diff);
        if (reply.modified_files) setLiveFiles(reply.modified_files);
        if (reply.failovers?.length) setFailover(true);
      } catch (streamErr) {
        if (streamed) throw streamErr;
        const reply = await api.sendSessionMessage(sid, body);
        setLiveText(reply.reply ?? reply.content ?? '');
        if (reply.tool_calls) setLiveTools(reply.tool_calls);
        if (reply.diff) setLiveDiff(reply.diff);
        if (reply.modified_files) setLiveFiles(reply.modified_files);
        if (reply.failovers?.length) setFailover(true);
      }
      await loadMsgs(sid);
      await loadSessions(search);
    } catch (e) {
      setLiveText((p) => p || (e instanceof Error ? e.message : String(e)));
    } finally { setBusy(false); }
  };

  const sessionList = (
    <div className="sessionlist">
      <div className="row" style={{ justifyContent: 'space-between' }}>
        <h3>{t.sessions}</h3>
        <button className="primary" onClick={create}>{t.newSession}</button>
      </div>
      <input placeholder={t.searchSessions} value={search}
        onChange={(e) => { setSearch(e.target.value); void loadSessions(e.target.value); }} />
      <div className="formgrid" style={{ marginTop: 10 }}>
        <label>{t.sessionTitle}<input value={title} onChange={(e) => setTitle(e.target.value)} /></label>
        <label>{t.projectRoot}<input dir="ltr" value={root} onChange={(e) => setRoot(e.target.value)} placeholder="." /></label>
        <label>{t.projects}
          <select value={projectId} onChange={(e) => setProjectId(e.target.value)}>
            <option value="">—</option>
            {projects.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select></label>
        <label>{t.agents}
          <select value={agentId} onChange={(e) => setAgentId(e.target.value)}>
            <option value="">—</option>
            {agents.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
          </select></label>
      </div>
      {sessions.length === 0 ? <div className="empty">{t.noSessions}</div> : sessions.map((s) => (
        <div key={s.id} className={`sessionitem ${s.id === activeId ? 'active' : ''}`}>
          <button className="sessionmain" onClick={() => select(s)}>
            <strong>{s.title || s.id}</strong>
            <small>{[s.model, s.root, s.archived ? t.archived : s.status].filter(Boolean).join(' · ')}</small>
          </button>
          <div className="row sessionactions">
            <button onClick={() => rename(s)}>{t.rename}</button>
            <button onClick={() => toggleArchive(s)}>{s.archived ? t.unarchive : t.archive}</button>
            <button onClick={() => remove(s)}>{t.delete}</button>
          </div>
        </div>
      ))}
      <h3 style={{ marginTop: 18 }}>{t.projectFiles}</h3>
      <input placeholder={t.search} value={treeQ} onChange={(e) => setTreeQ(e.target.value)} />
      <pre className="filetree" dir="ltr">
        {tree.filter((x) => x.toLowerCase().includes(treeQ.toLowerCase())).join('\n') || t.empty}
      </pre>
      <h3 style={{ marginTop: 14 }}>{t.gitChanges}</h3>
      <pre className="filetree" dir="ltr">{gitInfo || t.empty}</pre>
    </div>
  );

  return (
    <div className="codewrap">
      <aside className="codeleft">{sessionList}</aside>
      <div className="codecenter">
        <div className="row codehead">
          <button className="drawertoggle" onClick={() => setDrawer((v) => !v)}>{t.sessionsDrawer}</button>
          <h2 className="grow">{active?.title || t.code}</h2>
          {accounts.length === 0 && <button className="primary" onClick={() => go('connect')}>{t.connectAi}</button>}
        </div>
        {drawer && <div className="drawer">{sessionList}</div>}
        <div className="chatlog" ref={scrollRef}>
          {msgs.length === 0 && !busy && <div className="empty">{t.noSessions}</div>}
          {msgs.map((m) => (
            <div key={m.id} className={`chatmsg ${m.role === 'user' ? 'user' : 'assistant'}`}>
              <div className="who">{m.role}{m.model ? ` · ${m.model}` : ''}</div>
              {m.content && <p>{m.content}</p>}
              {parseToolCalls(m).map((tc, i) => <ToolCard key={i} t={t} tc={tc} />)}
              {m.modified_files && m.modified_files.length > 0 && (
                <p className="hint">{t.modifiedFiles}: {m.modified_files.join(', ')}</p>
              )}
              {m.diff && <DiffView diff={m.diff} />}
            </div>
          ))}
          {busy && (
            <div className="chatmsg assistant">
              <div className="who">{t.thinking}</div>
              {liveText && <p>{liveText}</p>}
              {liveTools.map((tc, i) => <ToolCard key={i} t={t} tc={tc} />)}
            </div>
          )}
          {!busy && (liveDiff || liveFiles.length > 0 || failover) && (
            <div className="chatmsg assistant">
              {failover && <p className="hint">{t.failoverNote}</p>}
              {liveFiles.length > 0 && <p className="hint">{t.modifiedFiles}: {liveFiles.join(', ')}</p>}
              {liveDiff && <DiffView diff={liveDiff} />}
            </div>
          )}
        </div>
        <div className="composer">
          <div className="row composerrow">
            <label className="grow">{t.account}
              <select value={accountId} onChange={(e) => setAccountId(e.target.value)}>
                <option value="">{t.autoAccount}</option>
                {accounts.map((a) => (
                  <option key={a.id} value={a.id}>{a.label} · {a.provider_id}</option>
                ))}
              </select></label>
            <label className="grow">{t.model}
              <input dir="ltr" value={model} onChange={(e) => setModel(e.target.value)} placeholder="auto" /></label>
          </div>
          <div className="row composerrow" role="group" aria-label={t.permissionMode}>
            <span className="badge">{t.permissionMode}</span>
            <button className={`tab ${perm === 'ask' ? 'active' : ''}`} onClick={() => setPerm('ask')}>{t.askMode}</button>
            <button className={`tab ${perm === 'auto' ? 'active' : ''}`} onClick={() => setPerm('auto')}>{t.autoMode}</button>
            <label className="row" style={{ margin: 0 }}>
              <input type="checkbox" style={{ width: 'auto' }} checked={plan}
                onChange={(e) => setPlan(e.target.checked)} /> {t.planMode}
            </label>
          </div>
          <div className="row composerrow">
            <textarea className="grow" rows={3} placeholder={t.composer} value={draft}
              onChange={(e) => setDraft(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) { e.preventDefault(); void send(); }
              }} />
            <button className="primary sendbtn" disabled={busy || !draft.trim()} onClick={() => void send()}>
              {busy ? '…' : t.send}
            </button>
          </div>
        </div>
      </div>
      <aside className="coderight">
        <h3>{t.activity}</h3>
        {agents.slice(0, 8).map((a) => (
          <div className="row" key={a.id} style={{ justifyContent: 'space-between', padding: '3px 0' }}>
            <span>{a.name}</span>
            <span className={`badge ${a.enabled === false ? 'warn' : 'ok'}`}>{a.status ?? 'ready'}</span>
          </div>
        ))}
        <h3 style={{ marginTop: 16 }}>{t.context}</h3>
        <p className="hint">{active ? `${active.title ?? active.id} · ${active.model ?? model ?? 'auto'} · ${perm}${plan ? ' · plan' : ''}` : t.empty}</p>
        {liveTools.length > 0 && (<>
          <h3 style={{ marginTop: 14 }}>{t.tools}</h3>
          {liveTools.map((tc, i) => <ToolCard key={i} t={t} tc={tc} />)}
        </>)}
        <h3 style={{ marginTop: 16 }}>{t.events}</h3>
        {events.slice(0, 20).map((e, i) => (
          <div className="event" key={e.id ?? i}>
            <span className="t">{e.type ?? e.event_type ?? 'event'}</span>
            <p>{e.message ?? ''}</p>
          </div>
        ))}
      </aside>
    </div>
  );
}
