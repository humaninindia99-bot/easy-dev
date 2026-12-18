from __future__ import annotations
import json, os, sqlite3, threading, uuid
from datetime import datetime, timezone
from pathlib import Path

def now() -> str:
    return datetime.now(timezone.utc).isoformat()

def new_id(prefix: str) -> str:
    return f"{prefix}_{uuid.uuid4().hex[:16]}"

SCHEMA = """
CREATE TABLE IF NOT EXISTS accounts(
 id TEXT PRIMARY KEY, provider_id TEXT NOT NULL, label TEXT NOT NULL, auth_type TEXT NOT NULL,
 base_url TEXT, secret_enc TEXT, priority INTEGER NOT NULL DEFAULT 100, enabled INTEGER NOT NULL DEFAULT 1,
 status TEXT NOT NULL DEFAULT 'unknown', health TEXT NOT NULL DEFAULT 'unknown',
 last_success_at TEXT, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS agents(
 id TEXT PRIMARY KEY, slug TEXT UNIQUE, name TEXT NOT NULL, instructions TEXT NOT NULL DEFAULT '',
 account_id TEXT, model TEXT, enabled INTEGER NOT NULL DEFAULT 1, builtin INTEGER NOT NULL DEFAULT 0,
 created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS tasks(
 id TEXT PRIMARY KEY, title TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'pending',
 assigned_agent_id TEXT, parent_task_id TEXT, depth INTEGER NOT NULL DEFAULT 0,
 context TEXT NOT NULL DEFAULT '', output TEXT, account_id TEXT, priority INTEGER NOT NULL DEFAULT 100,
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS messages(
 id TEXT PRIMARY KEY, from_agent_id TEXT, to_agent_id TEXT, task_id TEXT, kind TEXT NOT NULL DEFAULT 'message',
 body TEXT NOT NULL, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS events(
 id TEXT PRIMARY KEY, type TEXT NOT NULL, task_id TEXT, agent_id TEXT, account_id TEXT,
 payload TEXT NOT NULL DEFAULT '{}', created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS integrations(
 id TEXT PRIMARY KEY, kind TEXT NOT NULL, label TEXT NOT NULL, token_enc TEXT, base_url TEXT,
 external_account_id TEXT, status TEXT NOT NULL DEFAULT 'unknown', created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS skills(
 id TEXT PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', content TEXT NOT NULL,
 source TEXT NOT NULL DEFAULT 'custom', created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS agent_skills(agent_id TEXT NOT NULL, skill_id TEXT NOT NULL, PRIMARY KEY(agent_id, skill_id));
CREATE TABLE IF NOT EXISTS mcp_servers(
 id TEXT PRIMARY KEY, name TEXT NOT NULL, command TEXT NOT NULL, args TEXT NOT NULL DEFAULT '[]',
 enabled INTEGER NOT NULL DEFAULT 0, permission_granted INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS ssh_servers(
 id TEXT PRIMARY KEY, label TEXT NOT NULL, host TEXT NOT NULL, port INTEGER NOT NULL DEFAULT 22,
 username TEXT NOT NULL, allowed_paths TEXT NOT NULL DEFAULT '[]', secret_enc TEXT, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS hooks(
 id TEXT PRIMARY KEY, event TEXT NOT NULL, action TEXT NOT NULL, pattern TEXT,
 enabled INTEGER NOT NULL DEFAULT 1, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS memory(
 id TEXT PRIMARY KEY, scope TEXT NOT NULL, project_id TEXT, agent_id TEXT,
 title TEXT NOT NULL, content TEXT NOT NULL, tags TEXT NOT NULL DEFAULT '[]',
 created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS workflows(
 id TEXT PRIMARY KEY, name TEXT NOT NULL, steps TEXT NOT NULL DEFAULT '[]',
 builtin INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS users(
 id TEXT PRIMARY KEY, email TEXT UNIQUE NOT NULL, name TEXT NOT NULL DEFAULT '',
 password_hash TEXT NOT NULL, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(
 id TEXT PRIMARY KEY, user_id TEXT NOT NULL, token_hash TEXT UNIQUE NOT NULL,
 created_at TEXT NOT NULL, expires_at TEXT);
CREATE TABLE IF NOT EXISTS workspaces(
 id TEXT PRIMARY KEY, name TEXT NOT NULL, owner_id TEXT, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS projects(
 id TEXT PRIMARY KEY, workspace_id TEXT, name TEXT NOT NULL, path TEXT, repo_url TEXT,
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS approvals(
 id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '{}',
 status TEXT NOT NULL DEFAULT 'pending', requested_by TEXT, decided_by TEXT,
 created_at TEXT NOT NULL, decided_at TEXT);
CREATE TABLE IF NOT EXISTS file_changes(
 id TEXT PRIMARY KEY, path TEXT NOT NULL, root TEXT, old_content TEXT, new_content TEXT NOT NULL,
 diff TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'proposed', agent_id TEXT,
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS usage_records(
 id TEXT PRIMARY KEY, account_id TEXT, agent_id TEXT, task_id TEXT, provider_id TEXT, model TEXT,
 prompt_tokens INTEGER, completion_tokens INTEGER, total_tokens INTEGER, latency_ms REAL,
 status TEXT NOT NULL DEFAULT 'ok', created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS audit_logs(
 id TEXT PRIMARY KEY, actor TEXT, action TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '{}',
 created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS coding_sessions(
 id TEXT PRIMARY KEY, title TEXT NOT NULL DEFAULT 'Coding session', project_id TEXT,
 agent_id TEXT, account_id TEXT, model TEXT, root TEXT,
 status TEXT NOT NULL DEFAULT 'active', permission_mode TEXT NOT NULL DEFAULT 'ask',
 modified_files TEXT NOT NULL DEFAULT '[]', read_hashes TEXT NOT NULL DEFAULT '{}',
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS session_messages(
 id TEXT PRIMARY KEY, session_id TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL DEFAULT '',
 tool_calls TEXT NOT NULL DEFAULT '[]', tool_results TEXT NOT NULL DEFAULT '[]',
 account_id TEXT, model TEXT, created_at TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS idx_session_messages_session ON session_messages(session_id, created_at);
CREATE TABLE IF NOT EXISTS schema_migrations(
 version TEXT PRIMARY KEY, applied_at TEXT NOT NULL);
"""

# Additive migrations for databases created by earlier phases.
MIGRATIONS = [
    ("skills", "enabled", "ALTER TABLE skills ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1"),
    ("skills", "catalog_id", "ALTER TABLE skills ADD COLUMN catalog_id TEXT"),
    ("tasks", "depends_on", "ALTER TABLE tasks ADD COLUMN depends_on TEXT NOT NULL DEFAULT '[]'"),
    ("tasks", "project_id", "ALTER TABLE tasks ADD COLUMN project_id TEXT"),
    ("accounts", "cost_per_1k", "ALTER TABLE accounts ADD COLUMN cost_per_1k REAL"),
    ("accounts", "capability_score", "ALTER TABLE accounts ADD COLUMN capability_score REAL NOT NULL DEFAULT 50"),
    ("accounts", "context_window", "ALTER TABLE accounts ADD COLUMN context_window INTEGER NOT NULL DEFAULT 128000"),
    ("accounts", "avg_latency_ms", "ALTER TABLE accounts ADD COLUMN avg_latency_ms REAL"),
    ("events", "user_id", "ALTER TABLE events ADD COLUMN user_id TEXT"),
    ("events", "workspace_id", "ALTER TABLE events ADD COLUMN workspace_id TEXT"),
    ("events", "project_id", "ALTER TABLE events ADD COLUMN project_id TEXT"),
]
SCHEMA_VERSION = "2026.12-coding-runtime-v4"

class DB:
    def __init__(self, path: str | None = None):
        self.path = path or os.environ.get("DATABASE_PATH") or str(Path(__file__).resolve().parents[1] / "easydev.db")
        if self.path != ":memory:":
            Path(self.path).parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self.conn = sqlite3.connect(self.path, check_same_thread=False)
        self.conn.row_factory = sqlite3.Row
        with self._lock:
            self.conn.executescript(SCHEMA)
            for table, column, ddl in MIGRATIONS:
                cols = {r[1] for r in self.conn.execute(f"PRAGMA table_info({table})")}
                if column not in cols:
                    self.conn.execute(ddl)
            self.conn.execute(
                "INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(?,?)",
                (SCHEMA_VERSION, now()))
            self.conn.commit()

    def execute(self, sql: str, params: tuple = ()) -> None:
        with self._lock:
            self.conn.execute(sql, params); self.conn.commit()

    def one(self, sql: str, params: tuple = ()) -> dict | None:
        with self._lock:
            r = self.conn.execute(sql, params).fetchone()
        return dict(r) if r else None

    def all(self, sql: str, params: tuple = ()) -> list[dict]:
        with self._lock:
            return [dict(r) for r in self.conn.execute(sql, params).fetchall()]

    def event(self, type_: str, task_id=None, agent_id=None, account_id=None, payload: dict | None = None,
              user_id=None, workspace_id=None, project_id=None) -> dict:
        ev = {"id": new_id("evt"), "type": type_, "task_id": task_id, "agent_id": agent_id,
              "account_id": account_id, "user_id": user_id, "workspace_id": workspace_id,
              "project_id": project_id, "payload": payload or {}, "created_at": now()}
        self.execute("INSERT INTO events(id,type,task_id,agent_id,account_id,payload,created_at,user_id,workspace_id,project_id)"
                     " VALUES(?,?,?,?,?,?,?,?,?,?)",
                     (ev["id"], type_, task_id, agent_id, account_id, json.dumps(ev["payload"]),
                      ev["created_at"], user_id, workspace_id, project_id))
        return ev

    def setting(self, key: str, default: str) -> str:
        r = self.one("SELECT value FROM settings WHERE key=?", (key,))
        return r["value"] if r else default

    def set_setting(self, key: str, value: str) -> None:
        self.execute("INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", (key, value))

    def audit(self, action: str, actor: str | None = None, detail: dict | None = None) -> dict:
        row = {"id": new_id("aud"), "actor": actor, "action": action,
               "detail": detail or {}, "created_at": now()}
        self.execute("INSERT INTO audit_logs(id,actor,action,detail,created_at) VALUES(?,?,?,?,?)",
                     (row["id"], actor, action, json.dumps(row["detail"]), row["created_at"]))
        return row
