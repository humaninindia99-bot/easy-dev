from __future__ import annotations
import asyncio, difflib, hashlib, json, os, re, secrets, subprocess, time
from pathlib import Path
from typing import Any

import httpx
from fastapi import FastAPI, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import JSONResponse
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

from . import __version__
from .crypto import encrypt
from .db import DB, new_id, now
from .orchestrator import FAILOVER_KINDS, ProviderError, chat, run_agent_loop, sort_accounts, test_account
from .policy import PathTraversalError, dangerous_reason, resolve_inside, validate_base_url
from .providers import BY_ID, DEFAULT_AGENTS, list_providers
from .extras import (CATALOG_BY_ID, DEFAULT_WORKFLOW, HOOK_PRESETS, HOOK_PRESETS_BY_ID,
                     OAUTH_PROVIDERS, SKILLS_CATALOG,
                     McpError, SshPolicyError, git_run, mcp_call, mcp_tools,
                     oauth_authorize_url, ssh_exec, ssh_policy_check)

MAX_DELEGATION_DEPTH = 5

# ---------- schemas ----------
class AccountIn(BaseModel):
    provider_id: str; label: str; auth_type: str = "api_key"
    base_url: str | None = None; api_key: str | None = None
    priority: int = 100; enabled: bool = True
    cost_per_1k: float | None = None; capability_score: float = 50; context_window: int = 128000
class AccountPatch(BaseModel):
    label: str | None = None; priority: int | None = None; enabled: bool | None = None
    cost_per_1k: float | None = None; capability_score: float | None = None; context_window: int | None = None
class AgentIn(BaseModel):
    name: str; instructions: str = ""; account_id: str | None = None; model: str | None = None; enabled: bool = True
class AgentPatch(BaseModel):
    account_id: str | None = None; model: str | None = None; instructions: str | None = None; enabled: bool | None = None
class TaskIn(BaseModel):
    title: str; description: str = ""; assigned_agent_id: str | None = None; context: str = ""; priority: int = 100
    depends_on: list[str] = []; project_id: str | None = None
class DelegateIn(BaseModel):
    to_agent_id: str; note: str = ""
class MessageIn(BaseModel):
    from_agent_id: str | None = None; to_agent_id: str | None = None; task_id: str | None = None
    body: str; kind: str = "message"
class IntegrationIn(BaseModel):
    kind: str; label: str; token: str | None = None; base_url: str | None = None; external_account_id: str | None = None
class SkillIn(BaseModel):
    name: str | None = None; description: str = ""; content: str; source: str = "custom"
class AssignIn(BaseModel):
    agent_id: str
class McpIn(BaseModel):
    name: str; command: str; args: list[str] = []; enabled: bool = False; permission_granted: bool = False
class FileIn(BaseModel):
    path: str; content: str = ""; root: str | None = None
class TerminalIn(BaseModel):
    command: str; cwd: str | None = None; approved: bool = False
class SshIn(BaseModel):
    label: str; host: str; port: int = 22; username: str; allowed_paths: list[str] = []
    password: str | None = None; private_key: str | None = None
class SettingsIn(BaseModel):
    auto_failover: bool | None = None; routing_strategy: str | None = None
class AuthIn(BaseModel):
    email: str; password: str; name: str = ""
class WorkspaceIn(BaseModel):
    name: str
class ProjectIn(BaseModel):
    workspace_id: str | None = None; name: str; path: str | None = None; repo_url: str | None = None
class ProjectPatch(BaseModel):
    name: str | None = None; path: str | None = None; repo_url: str | None = None
class ApprovalIn(BaseModel):
    kind: str; title: str; detail: dict = {}
class ProposeIn(BaseModel):
    path: str; content: str; root: str | None = None; agent_id: str | None = None
class ApplyIn(BaseModel):
    approved: bool = True
class RunIn(BaseModel):
    max_steps: int = 8; tool_mode: str = "direct"; root: str | None = None
class SkillInstallIn(BaseModel):
    catalog_id: str | None = None; name: str | None = None; description: str = ""; content: str | None = None
class SkillPatch(BaseModel):
    enabled: bool | None = None
class McpCallIn(BaseModel):
    tool: str; arguments: dict = {}
class HookIn(BaseModel):
    event: str; action: str; pattern: str | None = None; enabled: bool = True
class SshExecIn(BaseModel):
    command: str; approved: bool = False
class MemoryIn(BaseModel):
    scope: str; project_id: str | None = None; agent_id: str | None = None
    title: str; content: str; tags: list[str] = []
class WorkflowIn(BaseModel):
    name: str; steps: list[dict] = []
class WorkflowRunIn(BaseModel):
    goal: str
class GitCommitIn(BaseModel):
    root: str | None = None; message: str; approved: bool = False
class OAuthExchangeIn(BaseModel):
    code: str; code_verifier: str; client_id: str; client_secret: str | None = None
    redirect_uri: str; label: str | None = None

# ---------- serializers (secrets NEVER leave the server) ----------
def pub_account(r: dict) -> dict:
    return {k: r[k] for k in ("id", "provider_id", "label", "auth_type", "base_url", "priority",
            "status", "health", "last_success_at", "created_at")} | {"enabled": bool(r["enabled"]),
            "has_secret": bool(r.get("secret_enc")),
            "cost_per_1k": r.get("cost_per_1k"), "capability_score": r.get("capability_score"),
            "context_window": r.get("context_window"), "avg_latency_ms": r.get("avg_latency_ms")}
def pub_agent(db: DB, r: dict) -> dict:
    skills = [x["skill_id"] for x in db.all("SELECT skill_id FROM agent_skills WHERE agent_id=?", (r["id"],))]
    return {k: r[k] for k in ("id", "slug", "name", "instructions", "account_id", "model", "created_at")} | \
           {"enabled": bool(r["enabled"]), "builtin": bool(r["builtin"]), "skill_ids": skills}
def pub_task(r: dict) -> dict:
    d = dict(r)
    try: d["depends_on"] = json.loads(d.get("depends_on") or "[]")
    except Exception: d["depends_on"] = []
    return d
def pub_skill(r: dict) -> dict:
    return {**r, "enabled": bool(r.get("enabled", 1))}
def pub_hook(r: dict) -> dict:
    return {**r, "enabled": bool(r["enabled"])}
def pub_memory(r: dict) -> dict:
    return {**r, "tags": json.loads(r.get("tags") or "[]")}
def pub_workflow(r: dict) -> dict:
    return {**r, "steps": json.loads(r.get("steps") or "[]"), "builtin": bool(r.get("builtin"))}
def pub_integration(r: dict) -> dict:
    return {k: r[k] for k in ("id", "kind", "label", "base_url", "external_account_id", "status", "created_at")} | \
           {"has_token": bool(r.get("token_enc"))}
def pub_ssh(r: dict) -> dict:
    return {k: r[k] for k in ("id", "label", "host", "port", "username", "created_at")} | \
           {"allowed_paths": json.loads(r["allowed_paths"]), "has_credentials": bool(r.get("secret_enc"))}
def pub_event(r: dict) -> dict:
    d = dict(r); d["payload"] = json.loads(d["payload"] or "{}"); return d

def create_app(db_path: str | None = None) -> FastAPI:
    db = DB(db_path)
    for slug, name, instr in DEFAULT_AGENTS:
        if not db.one("SELECT id FROM agents WHERE slug=?", (slug,)):
            db.execute("INSERT INTO agents(id,slug,name,instructions,builtin,created_at) VALUES(?,?,?,?,1,?)",
                       (new_id("agt"), slug, name, instr, now()))
    if not db.one("SELECT id FROM workflows WHERE builtin=1"):
        db.execute("INSERT INTO workflows(id,name,steps,builtin,created_at) VALUES(?,?,?,?,?)",
                   (new_id("wfl"), DEFAULT_WORKFLOW["name"], json.dumps(DEFAULT_WORKFLOW["steps"]), 1, now()))
    app = FastAPI(title="EASY DEV", version=__version__)
    app.state.db = db
    app.add_middleware(CORSMiddleware, allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
                       allow_methods=["*"], allow_headers=["*"])
    workspace_root = lambda root=None: root or os.environ.get("EASYDEV_WORKSPACE_ROOT") or str(Path.cwd())

    # Restart recovery: tasks stuck in 'running' after a crash become paused.
    for stuck in db.all("SELECT * FROM tasks WHERE status='running'"):
        db.execute("UPDATE tasks SET status='paused', updated_at=? WHERE id=?", (now(), stuck["id"]))
        db.event("TaskRecovered", task_id=stuck["id"], payload={"from": "running", "to": "paused"})

    # Per-IP rate limiting (token bucket) + optional auth gate.
    _buckets: dict[str, list[float]] = {}
    @app.middleware("http")
    async def _guard(request: Request, call_next):
        limit = int(os.environ.get("EASYDEV_RATE_LIMIT_PER_MIN", "600"))
        if limit > 0:
            ip = request.client.host if request.client else "unknown"
            now_ts = time.monotonic()
            bucket = [t for t in _buckets.get(ip, []) if now_ts - t < 60]
            if len(bucket) >= limit:
                return JSONResponse({"detail": "rate limit exceeded"}, status_code=429)
            bucket.append(now_ts); _buckets[ip] = bucket
        if (os.environ.get("EASYDEV_REQUIRE_AUTH") == "1"
                and request.method in ("POST", "PATCH", "PUT", "DELETE")
                and request.url.path.startswith("/api/")
                and not request.url.path.startswith("/api/auth/")):
            token = request.headers.get("authorization", "").removeprefix("Bearer ").strip()
            session = db.one("SELECT * FROM sessions WHERE token_hash=?",
                             (hashlib.sha256(token.encode()).hexdigest(),)) if token else None
            if not session:
                return JSONResponse({"detail": "authentication required"}, status_code=401)
        return await call_next(request)

    def _hash_password(password: str, salt: str | None = None) -> str:
        salt = salt or secrets.token_hex(16)
        digest = hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt), 200_000).hex()
        return f"pbkdf2_sha256$200000${salt}${digest}"
    def _check_password(password: str, stored: str) -> bool:
        try:
            _, _, salt, _ = stored.split("$", 3)
        except ValueError:
            return False
        return secrets.compare_digest(_hash_password(password, salt), stored)
    def _session_user(request: Request) -> dict | None:
        token = request.headers.get("authorization", "").removeprefix("Bearer ").strip()
        if not token:
            return None
        row = db.one("SELECT u.* FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=?",
                     (hashlib.sha256(token.encode()).hexdigest(),))
        return row
    def _make_approval(kind: str, title: str, detail: dict) -> dict:
        aid = new_id("apr")
        db.execute("INSERT INTO approvals(id,kind,title,detail,created_at) VALUES(?,?,?,?,?)",
                   (aid, kind, title, json.dumps(detail), now()))
        db.event("ApprovalRequested", payload={"approval_id": aid, "kind": kind, "title": title})
        db.audit("approval.requested", detail={"approval_id": aid, "kind": kind})
        return db.one("SELECT * FROM approvals WHERE id=?", (aid,))

    def enforce_hooks(event: str, text: str) -> None:
        for hook in db.all("SELECT * FROM hooks WHERE event=? AND enabled=1", (event,)):
            if hook["action"] == "log":
                db.event("HookFired", payload={"event": event, "hook_id": hook["id"]})
            elif hook["action"] == "block_pattern" and hook.get("pattern"):
                try:
                    matched = re.search(hook["pattern"], text, re.MULTILINE) is not None
                except re.error:
                    matched = False
                if matched:
                    db.event("HookBlocked", payload={"event": event, "hook_id": hook["id"],
                                                     "pattern": hook["pattern"]})
                    raise HTTPException(403, {"error": "blocked by hook", "event": event,
                                              "pattern": hook["pattern"]})

    @app.get("/health")
    def health(): return {"status": "ok", "version": __version__}

    @app.get("/api/providers")
    def providers(): return list_providers()

    ROUTING_STRATEGIES = ("priority", "cheapest", "capability", "fastest", "context", "balanced")
    @app.get("/api/settings")
    def get_settings():
        return {"auto_failover": db.setting("auto_failover", "true") == "true",
                "routing_strategy": db.setting("routing_strategy", "priority"),
                "require_auth": os.environ.get("EASYDEV_REQUIRE_AUTH") == "1"}
    @app.patch("/api/settings")
    def patch_settings(body: SettingsIn):
        if body.auto_failover is not None:
            db.set_setting("auto_failover", "true" if body.auto_failover else "false")
        if body.routing_strategy is not None:
            if body.routing_strategy not in ROUTING_STRATEGIES:
                raise HTTPException(422, f"routing_strategy must be one of {ROUTING_STRATEGIES}")
            db.set_setting("routing_strategy", body.routing_strategy)
        return get_settings()

    # ----- accounts -----
    @app.get("/api/accounts")
    def list_accounts(): return [pub_account(r) for r in db.all("SELECT * FROM accounts ORDER BY priority, created_at")]
    @app.post("/api/accounts", status_code=201)
    def create_account(body: AccountIn):
        if body.provider_id not in BY_ID:
            raise HTTPException(422, f"unknown provider_id: {body.provider_id}")
        if body.auth_type not in ("api_key", "oauth", "none"):
            raise HTTPException(422, "auth_type must be api_key|oauth|none")
        aid = new_id("acc")
        base = body.base_url or BY_ID[body.provider_id].base_url or None
        try:
            validate_base_url(base, body.provider_id)
        except ValueError as e:
            raise HTTPException(422, f"SSRF guard: {e}")
        db.execute("INSERT INTO accounts(id,provider_id,label,auth_type,base_url,secret_enc,priority,enabled,"
                   "cost_per_1k,capability_score,context_window,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                   (aid, body.provider_id, body.label, body.auth_type, base, encrypt(body.api_key),
                    body.priority, int(body.enabled), body.cost_per_1k, body.capability_score,
                    body.context_window, now()))
        db.audit("account.connected", detail={"account_id": aid, "provider_id": body.provider_id})
        db.event("AccountConnected", account_id=aid, payload={"provider_id": body.provider_id})
        return pub_account(db.one("SELECT * FROM accounts WHERE id=?", (aid,)))
    @app.post("/api/accounts/{aid}/test")
    async def test_acc(aid: str):
        r = db.one("SELECT * FROM accounts WHERE id=?", (aid,))
        if not r: raise HTTPException(404, "account not found")
        result = await test_account(r)
        latency = result.get("latency_ms")
        db.execute("UPDATE accounts SET status=?, health=?, last_success_at=CASE WHEN ? THEN ? ELSE last_success_at END,"
                   " avg_latency_ms=CASE WHEN ? IS NOT NULL THEN COALESCE((avg_latency_ms + ?)/2, ?) ELSE avg_latency_ms END WHERE id=?",
                   ("connected" if result["ok"] else "error", "healthy" if result["ok"] else "unhealthy",
                    int(result["ok"]), now(), latency, latency, latency, aid))
        return result
    @app.patch("/api/accounts/{aid}")
    def patch_account(aid: str, body: AccountPatch):
        r = db.one("SELECT * FROM accounts WHERE id=?", (aid,))
        if not r: raise HTTPException(404, "account not found")
        for field in ("label", "priority", "cost_per_1k", "capability_score", "context_window"):
            if getattr(body, field) is not None:
                db.execute(f"UPDATE accounts SET {field}=? WHERE id=?", (getattr(body, field), aid))
        if body.enabled is not None:
            db.execute("UPDATE accounts SET enabled=? WHERE id=?", (int(body.enabled), aid))
        return pub_account(db.one("SELECT * FROM accounts WHERE id=?", (aid,)))
    @app.delete("/api/accounts/{aid}")
    def delete_account(aid: str):
        if not db.one("SELECT id FROM accounts WHERE id=?", (aid,)): raise HTTPException(404, "account not found")
        db.execute("DELETE FROM accounts WHERE id=?", (aid,)); return {"deleted": aid}

    # ----- agents -----
    @app.get("/api/agents")
    def list_agents(): return [pub_agent(db, r) for r in db.all("SELECT * FROM agents ORDER BY builtin DESC, created_at")]
    @app.post("/api/agents", status_code=201)
    def create_agent(body: AgentIn):
        aid = new_id("agt")
        db.execute("INSERT INTO agents(id,name,instructions,account_id,model,enabled,created_at) VALUES(?,?,?,?,?,?,?)",
                   (aid, body.name, body.instructions, body.account_id, body.model, int(body.enabled), now()))
        db.event("AgentCreated", agent_id=aid, payload={"name": body.name})
        return pub_agent(db, db.one("SELECT * FROM agents WHERE id=?", (aid,)))
    @app.patch("/api/agents/{aid}")
    def patch_agent(aid: str, body: AgentPatch):
        if not db.one("SELECT id FROM agents WHERE id=?", (aid,)): raise HTTPException(404, "agent not found")
        for field in ("account_id", "model", "instructions"):
            if getattr(body, field) is not None:
                db.execute(f"UPDATE agents SET {field}=? WHERE id=?", (getattr(body, field), aid))
        if body.enabled is not None:
            db.execute("UPDATE agents SET enabled=? WHERE id=?", (int(body.enabled), aid))
        return pub_agent(db, db.one("SELECT * FROM agents WHERE id=?", (aid,)))

    # ----- tasks / orchestration -----
    @app.get("/api/tasks")
    def list_tasks(): return [pub_task(r) for r in db.all("SELECT * FROM tasks ORDER BY created_at DESC")]
    @app.post("/api/tasks", status_code=201)
    def create_task(body: TaskIn):
        for dep in body.depends_on:
            if not db.one("SELECT id FROM tasks WHERE id=?", (dep,)):
                raise HTTPException(422, f"depends_on task not found: {dep}")
        tid = new_id("tsk")
        db.execute("INSERT INTO tasks(id,title,description,assigned_agent_id,context,priority,depends_on,project_id,created_at,updated_at)"
                   " VALUES(?,?,?,?,?,?,?,?,?,?)", (tid, body.title, body.description, body.assigned_agent_id,
                   body.context, body.priority, json.dumps(body.depends_on), body.project_id, now(), now()))
        db.event("TaskCreated", task_id=tid, agent_id=body.assigned_agent_id, payload={"title": body.title})
        return pub_task(db.one("SELECT * FROM tasks WHERE id=?", (tid,)))
    @app.post("/api/tasks/{tid}/delegate", status_code=201)
    def delegate(tid: str, body: DelegateIn):
        parent = db.one("SELECT * FROM tasks WHERE id=?", (tid,))
        if not parent: raise HTTPException(404, "task not found")
        if not db.one("SELECT id FROM agents WHERE id=?", (body.to_agent_id,)): raise HTTPException(404, "agent not found")
        if parent["depth"] + 1 > MAX_DELEGATION_DEPTH:
            raise HTTPException(409, f"max delegation depth {MAX_DELEGATION_DEPTH} exceeded")
        child = new_id("tsk")
        db.execute("INSERT INTO tasks(id,title,description,assigned_agent_id,parent_task_id,depth,context,created_at,updated_at)"
                   " VALUES(?,?,?,?,?,?,?,?,?)", (child, parent["title"], body.note or parent["description"],
                   body.to_agent_id, tid, parent["depth"] + 1, parent["context"], now(), now()))
        db.execute("INSERT INTO messages(id,from_agent_id,to_agent_id,task_id,kind,body,created_at) VALUES(?,?,?,?,?,?,?)",
                   (new_id("msg"), parent["assigned_agent_id"], body.to_agent_id, child, "delegation",
                    body.note or f"Delegated: {parent['title']}", now()))
        db.event("TaskDelegated", task_id=child, agent_id=body.to_agent_id,
                 payload={"parent_task_id": tid, "depth": parent["depth"] + 1})
        return pub_task(db.one("SELECT * FROM tasks WHERE id=?", (child,)))
    @app.post("/api/tasks/{tid}/run")
    async def run_task(tid: str, body: RunIn | None = None):
        body = body or RunIn()
        task = db.one("SELECT * FROM tasks WHERE id=?", (tid,))
        if not task: raise HTTPException(404, "task not found")
        if task["status"] in ("paused", "cancelled"):
            raise HTTPException(409, f"task is {task['status']}; resume or retry it before running")
        for dep_id in json.loads(task.get("depends_on") or "[]"):
            dep = db.one("SELECT * FROM tasks WHERE id=?", (dep_id,))
            if not dep or dep["status"] != "completed":
                raise HTTPException(409, {"error": "dependency not completed", "depends_on": dep_id,
                                          "dependency_status": dep["status"] if dep else "missing"})
        agent = db.one("SELECT * FROM agents WHERE id=?", (task["assigned_agent_id"],)) if task["assigned_agent_id"] else None
        if agent is None:
            agent = db.one("SELECT * FROM agents WHERE slug='project-manager'") or db.one("SELECT * FROM agents LIMIT 1")
        events: list[dict] = []
        candidates = [r for r in db.all("SELECT * FROM accounts WHERE enabled=1")
                      if BY_ID.get(r["provider_id"]) and BY_ID[r["provider_id"]].kind == "ai"]
        candidates = sort_accounts(candidates, db.setting("routing_strategy", "priority"),
                                   agent.get("account_id") if agent else None)
        if db.setting("auto_failover", "true") != "true":
            candidates = candidates[:1]
        if not candidates:
            ev = db.event("TaskFailed", task_id=tid, payload={"reason": "no enabled AI account connected"})
            db.execute("UPDATE tasks SET status='failed', updated_at=? WHERE id=?", (now(), tid))
            return {"status": "failed", "account_id": None, "output": "No enabled AI account connected.", "events": [ev]}
        # --- agent tools (guarded workspace access) ---
        root = workspace_root(body.root)
        def tool_executor(name: str, args: dict) -> str:
            if name == "read_file":
                target = resolve_inside(root, str(args.get("path", "")))
                if not target.is_file(): return f"error: file not found: {args.get('path')}"
                return target.read_text(errors="replace")[:8000]
            if name == "write_file":
                path, content = str(args.get("path", "")), str(args.get("content", ""))
                enforce_hooks("before_file_write", f"{path}\n{content}")
                if body.tool_mode == "propose":
                    change = _propose_change(path, content, root, agent["id"] if agent else None)
                    return f"proposed file change {change['id']} for {path} (awaiting approval)"
                target = resolve_inside(root, path)
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(content)
                db.event("FileModified", task_id=tid, agent_id=agent["id"] if agent else None,
                         payload={"path": path, "via": "agent_tool"})
                return f"wrote {len(content.encode())} bytes to {path}"
            if name == "list_files":
                base = resolve_inside(root, str(args.get("path") or "."))
                if not base.is_dir(): return f"error: not a directory: {args.get('path')}"
                names = []
                for entry in sorted(base.rglob("*")):
                    rel = entry.relative_to(Path(root).resolve())
                    if any(part in (".git", "node_modules", "__pycache__") for part in rel.parts): continue
                    names.append(str(rel) + ("/" if entry.is_dir() else ""))
                    if len(names) >= 200: break
                return "\n".join(names) or "(empty)"
            if name == "search_code":
                pattern = str(args.get("pattern", ""))
                hits = []
                for entry in sorted(Path(root).resolve().rglob("*")):
                    if not entry.is_file() or entry.stat().st_size > 512_000: continue
                    if any(part in (".git", "node_modules", "__pycache__") for part in entry.parts): continue
                    try: text = entry.read_text(errors="strict")
                    except Exception: continue
                    for i, line in enumerate(text.splitlines(), 1):
                        if pattern in line:
                            hits.append(f"{entry.relative_to(Path(root).resolve())}:{i}: {line.strip()[:160]}")
                            if len(hits) >= 50: return "\n".join(hits)
                return "\n".join(hits) or "no matches"
            if name == "run_command":
                command = str(args.get("command", ""))
                enforce_hooks("before_terminal", command)
                reason = dangerous_reason(command)
                if reason:
                    approval = _make_approval("terminal_command", f"Agent command: {command}",
                                              {"command": command, "reason": reason, "task_id": tid})
                    return f"blocked: dangerous command requires approval (approval {approval['id']})"
                proc = subprocess.run(command, shell=True, cwd=root, capture_output=True, text=True, timeout=60)
                db.event("CommandExecuted", task_id=tid, payload={"command": command,
                         "returncode": proc.returncode, "via": "agent_tool"})
                return f"exit={proc.returncode}\n{proc.stdout[-4000:]}{proc.stderr[-2000:]}"
            return f"error: unknown tool {name}"
        def on_tool(name: str, args: dict, result: str) -> None:
            events.append(db.event("AgentToolCalled", task_id=tid, agent_id=agent["id"] if agent else None,
                                   payload={"tool": name, "args": {k: str(v)[:200] for k, v in args.items()}}))
            mid = new_id("msg")
            db.execute("INSERT INTO messages(id,from_agent_id,to_agent_id,task_id,kind,body,created_at) VALUES(?,?,?,?,?,?,?)",
                       (mid, agent["id"] if agent else None, None, tid, "tool_call",
                        f"{name}({json.dumps(args)[:300]}) -> {result[:300]}", now()))
        db.execute("UPDATE tasks SET status='running', updated_at=? WHERE id=?", (now(), tid))
        events.append(db.event("AgentStarted", task_id=tid, agent_id=agent["id"] if agent else None))
        events.append(db.event("TaskStarted", task_id=tid, agent_id=agent["id"] if agent else None))
        last_error = ""
        for i, account in enumerate(candidates):
            try:
                outcome = await run_agent_loop(account, agent or {}, task, tool_executor=tool_executor,
                                               max_steps=max(1, min(body.max_steps, 25)), on_tool=on_tool)
            except ProviderError as e:
                last_error = f"{e.kind}: {e.detail}"
                status = "rate_limited" if e.kind in ("rate_limit", "quota") else "error"
                db.execute("UPDATE accounts SET status=?, health='unhealthy' WHERE id=?", (status, account["id"]))
                db.execute("INSERT INTO usage_records(id,account_id,agent_id,task_id,provider_id,status,created_at)"
                           " VALUES(?,?,?,?,?,?,?)", (new_id("use"), account["id"],
                           agent["id"] if agent else None, tid, account["provider_id"], e.kind, now()))
                events.append(db.event("AccountRateLimited" if e.kind in ("rate_limit", "quota") else "AccountUnavailable",
                                       task_id=tid, account_id=account["id"],
                                       payload={"kind": e.kind, "detail": e.detail}))
                if e.kind in FAILOVER_KINDS and i + 1 < len(candidates):
                    events.append(db.event("ModelFallbackStarted", task_id=tid, account_id=candidates[i + 1]["id"],
                                           payload={"from_account_id": account["id"], "reason": e.kind,
                                                    "context_preserved_chars": len(task.get("context") or "")}))
                    continue
                break
            output = outcome["output"]
            usage = outcome.get("usage") or {}
            latency = outcome.get("latency_ms")
            db.execute("UPDATE accounts SET status='connected', health='healthy', last_success_at=?,"
                       " avg_latency_ms=CASE WHEN ? IS NOT NULL THEN COALESCE((avg_latency_ms + ?)/2, ?) ELSE avg_latency_ms END"
                       " WHERE id=?", (now(), latency, latency, latency, account["id"]))
            db.execute("INSERT INTO usage_records(id,account_id,agent_id,task_id,provider_id,model,prompt_tokens,"
                       "completion_tokens,total_tokens,latency_ms,status,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                       (new_id("use"), account["id"], agent["id"] if agent else None, tid, account["provider_id"],
                        (agent or {}).get("model"), usage.get("prompt_tokens"), usage.get("completion_tokens"),
                        (usage.get("prompt_tokens") or 0) + (usage.get("completion_tokens") or 0) or None,
                        latency, "ok", now()))
            db.execute("UPDATE tasks SET status='completed', output=?, account_id=?, updated_at=? WHERE id=?",
                       (output, account["id"], now(), tid))
            if i > 0:
                events.append(db.event("ModelFallbackCompleted", task_id=tid, account_id=account["id"]))
            events.append(db.event("TaskCompleted", task_id=tid, agent_id=agent["id"] if agent else None,
                                   account_id=account["id"],
                                   payload={"steps": outcome.get("steps"),
                                            "tool_calls": [c["name"] for c in outcome.get("tool_calls_made", [])]}))
            db.audit("task.completed", detail={"task_id": tid, "account_id": account["id"]})
            return {"status": "completed", "account_id": account["id"], "output": output, "events": events,
                    "tool_calls": outcome.get("tool_calls_made", []), "usage": usage}
        db.execute("UPDATE tasks SET status='failed', output=?, updated_at=? WHERE id=?", (last_error, now(), tid))
        events.append(db.event("TaskFailed", task_id=tid, payload={"error": last_error}))
        return {"status": "failed", "account_id": None, "output": last_error, "events": events}

    # ----- messages / events -----
    @app.get("/api/messages")
    def list_messages(task_id: str | None = None):
        if task_id: return db.all("SELECT * FROM messages WHERE task_id=? ORDER BY created_at", (task_id,))
        return db.all("SELECT * FROM messages ORDER BY created_at DESC LIMIT 200")
    @app.post("/api/messages", status_code=201)
    def create_message(body: MessageIn):
        for aid in (body.from_agent_id, body.to_agent_id):
            if aid and not db.one("SELECT id FROM agents WHERE id=?", (aid,)):
                raise HTTPException(404, f"agent not found: {aid}")
        mid = new_id("msg")
        db.execute("INSERT INTO messages(id,from_agent_id,to_agent_id,task_id,kind,body,created_at) VALUES(?,?,?,?,?,?,?)",
                   (mid, body.from_agent_id, body.to_agent_id, body.task_id, body.kind, body.body, now()))
        db.event("AgentMessageSent", task_id=body.task_id, agent_id=body.from_agent_id,
                 payload={"to_agent_id": body.to_agent_id, "kind": body.kind})
        return db.one("SELECT * FROM messages WHERE id=?", (mid,))
    @app.get("/api/events")
    def list_events(limit: int = 100):
        return [pub_event(r) for r in db.all("SELECT * FROM events ORDER BY created_at DESC, rowid DESC LIMIT ?", (min(limit, 500),))]
    @app.websocket("/ws/events")
    async def ws_events(ws: WebSocket):
        await ws.accept()
        seen: set[str] = set()
        try:
            while True:
                rows = db.all("SELECT * FROM events ORDER BY created_at ASC, rowid ASC LIMIT 500")
                for r in rows:
                    if r["id"] not in seen:
                        seen.add(r["id"]); await ws.send_json(pub_event(r))
                await asyncio.sleep(0.5)
        except WebSocketDisconnect:
            return

    # ----- integrations: GitHub / GitLab / Cloudflare (real verify calls) -----
    @app.get("/api/integrations")
    def list_integrations(): return [pub_integration(r) for r in db.all("SELECT * FROM integrations ORDER BY created_at")]
    @app.post("/api/integrations", status_code=201)
    def create_integration(body: IntegrationIn):
        if body.kind not in ("github", "gitlab", "cloudflare"):
            raise HTTPException(422, "kind must be github|gitlab|cloudflare")
        iid = new_id("int")
        db.execute("INSERT INTO integrations(id,kind,label,token_enc,base_url,external_account_id,created_at) VALUES(?,?,?,?,?,?,?)",
                   (iid, body.kind, body.label, encrypt(body.token), body.base_url, body.external_account_id, now()))
        db.event("IntegrationConnected", payload={"kind": body.kind, "integration_id": iid})
        return pub_integration(db.one("SELECT * FROM integrations WHERE id=?", (iid,)))
    @app.post("/api/integrations/{iid}/test")
    async def test_integration(iid: str):
        from .crypto import decrypt
        r = db.one("SELECT * FROM integrations WHERE id=?", (iid,))
        if not r: raise HTTPException(404, "integration not found")
        token = decrypt(r.get("token_enc"))
        if not token:
            return {"ok": False, "detail": "no token stored for this integration"}
        kind, base = r["kind"], (r.get("base_url") or "").rstrip("/")
        if kind == "github":
            url, headers = f"{base or 'https://api.github.com'}/user", {"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json"}
        elif kind == "gitlab":
            url, headers = f"{base or 'https://gitlab.com'}/api/v4/user", {"PRIVATE-TOKEN": token}
        else:
            url, headers = f"{base or 'https://api.cloudflare.com'}/client/v4/user/tokens/verify", {"Authorization": f"Bearer {token}"}
        try:
            async with httpx.AsyncClient(timeout=20) as client:
                resp = await client.get(url, headers=headers)
        except Exception as e:
            return {"ok": False, "detail": f"connection failed: {e}"}
        ok = resp.status_code == 200
        identity = None
        if ok:
            try:
                data = resp.json()
                identity = data.get("login") or data.get("username") or (data.get("result") or {}).get("status")
            except Exception:
                identity = None
        db.execute("UPDATE integrations SET status=? WHERE id=?", ("connected" if ok else "error", iid))
        return {"ok": ok, "detail": f"{kind} verify returned HTTP {resp.status_code}", "identity": identity}

    # ----- skills / MCP -----
    @app.get("/api/skills")
    def list_skills(): return [pub_skill(r) for r in db.all("SELECT * FROM skills ORDER BY created_at")]
    @app.get("/api/skills/catalog")
    def skills_catalog():
        installed = {r["catalog_id"] for r in db.all("SELECT catalog_id FROM skills WHERE catalog_id IS NOT NULL")}
        return [{**entry, "installed": entry["catalog_id"] in installed} for entry in SKILLS_CATALOG]
    @app.post("/api/skills/install", status_code=201)
    def install_skill(body: SkillInstallIn):
        if body.catalog_id:
            entry = CATALOG_BY_ID.get(body.catalog_id)
            if not entry: raise HTTPException(404, f"catalog skill not found: {body.catalog_id}")
            existing = db.one("SELECT * FROM skills WHERE catalog_id=?", (body.catalog_id,))
            if existing: return pub_skill(existing)
            sid = new_id("skl")
            db.execute("INSERT INTO skills(id,name,description,content,source,catalog_id,created_at) VALUES(?,?,?,?,?,?,?)",
                       (sid, entry["name"], entry["description"], entry["content"], "catalog", body.catalog_id, now()))
        elif body.content:
            sid = new_id("skl")
            db.execute("INSERT INTO skills(id,name,description,content,source,created_at) VALUES(?,?,?,?,?,?)",
                       (sid, body.name or "Untitled skill", body.description, body.content, "custom", now()))
        else:
            raise HTTPException(422, "provide catalog_id or name+content")
        db.event("SkillInstalled", payload={"skill_id": sid, "catalog_id": body.catalog_id})
        return pub_skill(db.one("SELECT * FROM skills WHERE id=?", (sid,)))
    @app.patch("/api/skills/{sid}")
    def patch_skill(sid: str, body: SkillPatch):
        if not db.one("SELECT id FROM skills WHERE id=?", (sid,)): raise HTTPException(404, "skill not found")
        if body.enabled is not None:
            db.execute("UPDATE skills SET enabled=? WHERE id=?", (int(body.enabled), sid))
        return pub_skill(db.one("SELECT * FROM skills WHERE id=?", (sid,)))
    @app.delete("/api/skills/{sid}")
    def delete_skill(sid: str):
        if not db.one("SELECT id FROM skills WHERE id=?", (sid,)): raise HTTPException(404, "skill not found")
        db.execute("DELETE FROM agent_skills WHERE skill_id=?", (sid,))
        db.execute("DELETE FROM skills WHERE id=?", (sid,))
        return {"deleted": sid}
    @app.post("/api/skills", status_code=201)
    def create_skill(body: SkillIn):
        name, desc = body.name, body.description
        m = re.match(r"^---\s*\n(.*?)\n---", body.content, re.S)
        if m:
            for line in m.group(1).splitlines():
                if line.lower().startswith("name:") and not name: name = line.split(":", 1)[1].strip()
                if line.lower().startswith("description:") and not desc: desc = line.split(":", 1)[1].strip()
        sid = new_id("skl")
        db.execute("INSERT INTO skills(id,name,description,content,source,created_at) VALUES(?,?,?,?,?,?)",
                   (sid, name or "Untitled skill", desc, body.content, body.source, now()))
        return db.one("SELECT * FROM skills WHERE id=?", (sid,))
    @app.post("/api/skills/{sid}/assign")
    def assign_skill(sid: str, body: AssignIn):
        if not db.one("SELECT id FROM skills WHERE id=?", (sid,)): raise HTTPException(404, "skill not found")
        if not db.one("SELECT id FROM agents WHERE id=?", (body.agent_id,)): raise HTTPException(404, "agent not found")
        db.execute("INSERT OR IGNORE INTO agent_skills(agent_id,skill_id) VALUES(?,?)", (body.agent_id, sid))
        return {"skill_id": sid, "agent_id": body.agent_id, "assigned": True}
    @app.get("/api/mcp-servers")
    def list_mcp():
        return [{**r, "args": json.loads(r["args"]), "enabled": bool(r["enabled"]),
                 "permission_granted": bool(r["permission_granted"])} for r in db.all("SELECT * FROM mcp_servers ORDER BY created_at")]
    @app.post("/api/mcp-servers", status_code=201)
    def create_mcp(body: McpIn):
        if body.enabled and not body.permission_granted:
            raise HTTPException(403, "enabling an MCP server requires explicit permission_granted=true (third-party code)")
        mid = new_id("mcp")
        db.execute("INSERT INTO mcp_servers(id,name,command,args,enabled,permission_granted,created_at) VALUES(?,?,?,?,?,?,?)",
                   (mid, body.name, body.command, json.dumps(body.args), int(body.enabled), int(body.permission_granted), now()))
        return [m for m in list_mcp() if m["id"] == mid][0]
    def _mcp_server_or_403(mid: str) -> dict:
        r = db.one("SELECT * FROM mcp_servers WHERE id=?", (mid,))
        if not r: raise HTTPException(404, "mcp server not found")
        if not r["permission_granted"] or not r["enabled"]:
            raise HTTPException(403, "MCP execution requires permission_granted=true and enabled=true "
                                     "(third-party code is never auto-enabled)")
        return r
    @app.post("/api/mcp-servers/{mid}/tools")
    def mcp_list_tools(mid: str):
        r = _mcp_server_or_403(mid)
        try:
            result = mcp_tools(r["command"], json.loads(r["args"]))
        except McpError as e:
            db.event("McpError", payload={"server_id": mid, "detail": e.detail})
            raise HTTPException(e.status, e.detail)
        db.event("McpToolsListed", payload={"server_id": mid, "tool_count": len(result["tools"])})
        return result
    @app.post("/api/mcp-servers/{mid}/call")
    def mcp_call_tool(mid: str, body: McpCallIn):
        r = _mcp_server_or_403(mid)
        try:
            result = mcp_call(r["command"], json.loads(r["args"]), body.tool, body.arguments)
        except McpError as e:
            db.event("McpError", payload={"server_id": mid, "tool": body.tool, "detail": e.detail})
            raise HTTPException(e.status, e.detail)
        db.event("McpToolCalled", payload={"server_id": mid, "tool": body.tool})
        return {"tool": body.tool, "result": result}

    # ----- workspace files -----
    @app.get("/api/workspace/tree")
    def tree(root: str | None = None):
        root_p = Path(workspace_root(root)).expanduser().resolve()
        if not root_p.is_dir(): raise HTTPException(404, f"workspace root not found: {root_p}")
        entries = []
        for p in sorted(root_p.rglob("*")):
            rel = p.relative_to(root_p)
            if any(part in (".git", "node_modules", "__pycache__", ".venv") for part in rel.parts): continue
            if len(rel.parts) > 6 or len(entries) >= 1000: continue
            entries.append({"path": str(rel), "type": "dir" if p.is_dir() else "file",
                            "size": p.stat().st_size if p.is_file() else None})
        return {"root": str(root_p), "entries": entries}
    @app.get("/api/workspace/file")
    def read_file(path: str, root: str | None = None):
        try: target = resolve_inside(workspace_root(root), path)
        except PathTraversalError as e: raise HTTPException(403, str(e))
        if not target.is_file(): raise HTTPException(404, "file not found")
        return {"path": path, "content": target.read_text(errors="replace")}
    @app.post("/api/workspace/file")
    def write_file(body: FileIn):
        enforce_hooks("before_file_write", f"{body.path}\n{body.content}")
        try: target = resolve_inside(workspace_root(body.root), body.path)
        except PathTraversalError as e: raise HTTPException(403, str(e))
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(body.content)
        db.event("FileModified", payload={"path": body.path})
        return {"path": body.path, "bytes": len(body.content.encode())}

    # ----- terminal -----
    @app.post("/api/terminal/run")
    def terminal_run(body: TerminalIn):
        enforce_hooks("before_terminal", body.command)
        reason = dangerous_reason(body.command)
        if reason and not body.approved:
            approval = _make_approval("terminal_command", f"Terminal command: {body.command}",
                                      {"command": body.command, "reason": reason})
            raise HTTPException(403, {"error": "dangerous command requires explicit approval",
                                      "reason": reason, "requires_approval": True,
                                      "approval_id": approval["id"]})
        cwd = body.cwd or workspace_root()
        if not Path(cwd).is_dir(): raise HTTPException(404, f"cwd not found: {cwd}")
        try:
            proc = subprocess.run(body.command, shell=True, cwd=cwd, capture_output=True, text=True, timeout=30)
            out, err, code = proc.stdout[-8000:], proc.stderr[-8000:], proc.returncode
        except subprocess.TimeoutExpired as e:
            out, err, code = (e.stdout or b"").decode(errors="replace")[-8000:] if isinstance(e.stdout, bytes) else "", "timeout after 30s", 124
        db.event("CommandExecuted", payload={"command": body.command, "returncode": code, "approved": body.approved})
        return {"command": body.command, "stdout": out, "stderr": err, "returncode": code}

    # ----- SSH server profiles (credentials encrypted, never returned) -----
    @app.get("/api/ssh-servers")
    def list_ssh(): return [pub_ssh(r) for r in db.all("SELECT * FROM ssh_servers ORDER BY created_at")]
    @app.post("/api/ssh-servers", status_code=201)
    def create_ssh(body: SshIn):
        sid = new_id("ssh")
        secret = json.dumps({"password": body.password, "private_key": body.private_key}) \
            if (body.password or body.private_key) else None
        db.execute("INSERT INTO ssh_servers(id,label,host,port,username,allowed_paths,secret_enc,created_at) VALUES(?,?,?,?,?,?,?,?)",
                   (sid, body.label, body.host, body.port, body.username, json.dumps(body.allowed_paths), encrypt(secret), now()))
        db.event("SshServerAdded", payload={"host": body.host, "allowed_paths": body.allowed_paths})
        return pub_ssh(db.one("SELECT * FROM ssh_servers WHERE id=?", (sid,)))
    @app.post("/api/ssh-servers/{sid}/exec")
    def ssh_exec_route(sid: str, body: SshExecIn):
        from .crypto import decrypt
        r = db.one("SELECT * FROM ssh_servers WHERE id=?", (sid,))
        if not r: raise HTTPException(404, "ssh server not found")
        # Policy is enforced before any network connection is attempted.
        try:
            ssh_policy_check(body.command, json.loads(r["allowed_paths"]), body.approved)
        except SshPolicyError as e:
            db.event("ApprovalRequested", payload={"ssh_server_id": sid, "command": body.command, "reason": str(e)})
            raise HTTPException(403, {"error": str(e), "requires_approval": True})
        secret = decrypt(r.get("secret_enc"))
        credentials = json.loads(secret) if secret else {}
        try:
            result = ssh_exec(r, body.command, credentials)
        except Exception as e:
            db.event("SshCommandFailed", payload={"ssh_server_id": sid, "command": body.command, "error": str(e)})
            raise HTTPException(502, f"SSH execution failed: {e}")
        db.event("SshCommandExecuted", payload={"ssh_server_id": sid, "command": body.command,
                                                "returncode": result["returncode"], "approved": body.approved})
        return {"command": body.command, **result}


    # ----- task lifecycle -----
    def _task_transition(tid: str, allowed: tuple, new_status: str, event: str):
        task = db.one("SELECT * FROM tasks WHERE id=?", (tid,))
        if not task: raise HTTPException(404, "task not found")
        if task["status"] not in allowed:
            raise HTTPException(409, f"cannot move task from {task['status']} to {new_status}")
        db.execute("UPDATE tasks SET status=?, updated_at=? WHERE id=?", (new_status, now(), tid))
        db.event(event, task_id=tid, payload={"from": task["status"], "to": new_status})
        return pub_task(db.one("SELECT * FROM tasks WHERE id=?", (tid,)))
    @app.post("/api/tasks/{tid}/pause")
    def pause_task(tid: str): return _task_transition(tid, ("pending", "running"), "paused", "TaskPaused")
    @app.post("/api/tasks/{tid}/resume")
    def resume_task(tid: str): return _task_transition(tid, ("paused",), "pending", "TaskResumed")
    @app.post("/api/tasks/{tid}/cancel")
    def cancel_task(tid: str): return _task_transition(tid, ("pending", "running", "paused"), "cancelled", "TaskCancelled")
    @app.post("/api/tasks/{tid}/retry")
    def retry_task(tid: str):
        task = _task_transition(tid, ("failed", "cancelled"), "pending", "TaskRetried")
        db.execute("UPDATE tasks SET output=NULL, updated_at=? WHERE id=?", (now(), tid))
        return pub_task(db.one("SELECT * FROM tasks WHERE id=?", (tid,)))

    # ----- hooks / rules -----
    @app.get("/api/hooks")
    def list_hooks(): return [pub_hook(r) for r in db.all("SELECT * FROM hooks ORDER BY created_at")]
    @app.post("/api/hooks", status_code=201)
    def create_hook(body: HookIn):
        if body.event not in ("before_terminal", "before_file_write", "before_task", "after_task"):
            raise HTTPException(422, "event must be before_terminal|before_file_write|before_task|after_task")
        if body.action not in ("log", "block_pattern"):
            raise HTTPException(422, "action must be log|block_pattern")
        if body.action == "block_pattern":
            if not body.pattern: raise HTTPException(422, "block_pattern hooks require a pattern")
            try: re.compile(body.pattern)
            except re.error as e: raise HTTPException(422, f"invalid regex pattern: {e}")
        hid = new_id("hok")
        db.execute("INSERT INTO hooks(id,event,action,pattern,enabled,created_at) VALUES(?,?,?,?,?,?)",
                   (hid, body.event, body.action, body.pattern, int(body.enabled), now()))
        return pub_hook(db.one("SELECT * FROM hooks WHERE id=?", (hid,)))
    @app.get("/api/hooks/presets")
    def hook_presets():
        installed = {(r["event"], r["action"], r["pattern"]) for r in db.all("SELECT * FROM hooks")}
        return [{**h, "installed": (h["event"], h["action"], h["pattern"]) in installed}
                for h in HOOK_PRESETS]
    @app.post("/api/hooks/install-preset", status_code=201)
    def install_hook_preset(body: dict):
        preset = HOOK_PRESETS_BY_ID.get(str(body.get("preset_id", "")))
        if not preset: raise HTTPException(404, "hook preset not found")
        existing = db.one("SELECT * FROM hooks WHERE event=? AND action=? AND pattern IS ?",
                          (preset["event"], preset["action"], preset["pattern"]))
        if existing: return pub_hook(existing)
        hid = new_id("hok")
        db.execute("INSERT INTO hooks(id,event,action,pattern,enabled,created_at) VALUES(?,?,?,?,?,?)",
                   (hid, preset["event"], preset["action"], preset["pattern"], 1, now()))
        return pub_hook(db.one("SELECT * FROM hooks WHERE id=?", (hid,)))
    @app.delete("/api/hooks/{hid}")
    def delete_hook(hid: str):
        if not db.one("SELECT id FROM hooks WHERE id=?", (hid,)): raise HTTPException(404, "hook not found")
        db.execute("DELETE FROM hooks WHERE id=?", (hid,)); return {"deleted": hid}

    # ----- memory layers (project isolation) -----
    @app.get("/api/memory")
    def list_memory(scope: str | None = None, project_id: str | None = None):
        rows = db.all("SELECT * FROM memory ORDER BY created_at DESC LIMIT 200")
        if project_id:
            rows = [r for r in rows if r["project_id"] == project_id or r["scope"] == "user"]
        if scope:
            rows = [r for r in rows if r["scope"] == scope]
        return [pub_memory(r) for r in rows]
    @app.post("/api/memory", status_code=201)
    def create_memory(body: MemoryIn):
        if body.scope not in ("user", "project", "agent", "task", "team"):
            raise HTTPException(422, "scope must be user|project|agent|task|team")
        mid = new_id("mem")
        db.execute("INSERT INTO memory(id,scope,project_id,agent_id,title,content,tags,created_at) VALUES(?,?,?,?,?,?,?,?)",
                   (mid, body.scope, body.project_id, body.agent_id, body.title, body.content,
                    json.dumps(body.tags), now()))
        return pub_memory(db.one("SELECT * FROM memory WHERE id=?", (mid,)))
    @app.get("/api/memory/search")
    def search_memory(q: str = "", scope: str | None = None, project_id: str | None = None):
        like = f"%{q}%"
        rows = db.all("SELECT * FROM memory WHERE title LIKE ? OR content LIKE ? OR tags LIKE ?"
                      " ORDER BY created_at DESC LIMIT 200", (like, like, like))
        # Project isolation: a project search sees only that project + user scope,
        # never another project's private memory.
        if project_id:
            rows = [r for r in rows if r["project_id"] == project_id or r["scope"] == "user"]
        if scope:
            rows = [r for r in rows if r["scope"] == scope]
        return [pub_memory(r) for r in rows]
    @app.delete("/api/memory/{mid}")
    def delete_memory(mid: str):
        if not db.one("SELECT id FROM memory WHERE id=?", (mid,)): raise HTTPException(404, "memory not found")
        db.execute("DELETE FROM memory WHERE id=?", (mid,)); return {"deleted": mid}

    # ----- analytics -----
    @app.get("/api/analytics")
    def analytics():
        def counts(sql):
            return {r["k"]: r["c"] for r in db.all(sql)}
        return {
            "tasks_by_status": counts("SELECT status AS k, COUNT(*) AS c FROM tasks GROUP BY status"),
            "events_by_type": counts("SELECT type AS k, COUNT(*) AS c FROM events GROUP BY type"),
            "accounts_by_provider": counts("SELECT provider_id AS k, COUNT(*) AS c FROM accounts GROUP BY provider_id"),
            "agents": db.one("SELECT COUNT(*) AS c FROM agents")["c"],
            "failovers": db.one("SELECT COUNT(*) AS c FROM events WHERE type='ModelFallbackStarted'")["c"],
            "messages": db.one("SELECT COUNT(*) AS c FROM messages")["c"],
        }

    # ----- workflows -----
    @app.get("/api/workflows")
    def list_workflows():
        return [pub_workflow(r) for r in db.all("SELECT * FROM workflows ORDER BY builtin DESC, created_at")]
    @app.post("/api/workflows", status_code=201)
    def create_workflow(body: WorkflowIn):
        for step in body.steps:
            if not isinstance(step, dict) or "title" not in step:
                raise HTTPException(422, "each step needs at least a title (and optional agent_role)")
        wid = new_id("wfl")
        db.execute("INSERT INTO workflows(id,name,steps,created_at) VALUES(?,?,?,?)",
                   (wid, body.name, json.dumps(body.steps), now()))
        return pub_workflow(db.one("SELECT * FROM workflows WHERE id=?", (wid,)))
    @app.post("/api/workflows/{wid}/run")
    async def run_workflow(wid: str, body: WorkflowRunIn):
        wf = db.one("SELECT * FROM workflows WHERE id=?", (wid,))
        if not wf: raise HTTPException(404, "workflow not found")
        steps = json.loads(wf["steps"] or "[]")
        # Create the full chain first, each task depending on the previous one.
        task_ids, prev = [], None
        for step in steps:
            agent = db.one("SELECT * FROM agents WHERE slug=?", (step.get("agent_role"),)) \
                or db.one("SELECT * FROM agents WHERE id=?", (step.get("agent_role"),))
            tid = new_id("tsk")
            db.execute("INSERT INTO tasks(id,title,description,assigned_agent_id,context,depends_on,created_at,updated_at)"
                       " VALUES(?,?,?,?,?,?,?,?)",
                       (tid, f"{step['title']}: {body.goal}", body.goal,
                        agent["id"] if agent else None, f"Goal: {body.goal}",
                        json.dumps([prev] if prev else []), now(), now()))
            db.event("TaskCreated", task_id=tid, payload={"workflow_id": wid, "step": step["title"]})
            task_ids.append((step, tid)); prev = tid
        results, context = [], f"Goal: {body.goal}"
        for step, tid in task_ids:
            db.execute("UPDATE tasks SET context=?, updated_at=? WHERE id=?", (context, now(), tid))
            try:
                outcome = await run_task(tid)
            except HTTPException as e:
                results.append({"task_id": tid, "step": step["title"], "status": "blocked",
                                "output": str(e.detail), "account_id": None})
                break
            results.append({"task_id": tid, "step": step["title"], "status": outcome["status"],
                            "output": outcome["output"], "account_id": outcome["account_id"]})
            if outcome["status"] != "completed":
                break
            context += f"\n\n[{step['title']}] {outcome['output']}"
        db.event("WorkflowRunCompleted", payload={"workflow_id": wid,
                 "completed_steps": sum(1 for r in results if r["status"] == "completed")})
        return {"workflow_id": wid, "goal": body.goal, "results": results}

    # ----- git -----
    def _git_root(root: str | None) -> Path:
        root_p = Path(root or workspace_root()).expanduser().resolve()
        env_root = os.environ.get("EASYDEV_WORKSPACE_ROOT")
        if env_root:
            # When a workspace root is configured, git access is confined to it.
            try:
                resolve_inside(env_root, str(root_p))
            except PathTraversalError as e:
                raise HTTPException(403, str(e))
        if not root_p.is_dir():
            raise HTTPException(404, f"git root not found: {root_p}")
        code, _, _ = git_run(root_p, "rev-parse", "--is-inside-work-tree")
        if code != 0:
            raise HTTPException(422, f"not a git repository: {root_p}")
        return root_p
    @app.get("/api/git/status")
    def git_status(root: str | None = None):
        root_p = _git_root(root)
        code, out, err = git_run(root_p, "status", "--porcelain=v1", "-b")
        if code != 0: raise HTTPException(502, err.strip() or "git status failed")
        lines = out.splitlines()
        branch = lines[0].removeprefix("## ").strip() if lines and lines[0].startswith("##") else None
        entries = [{"status": line[:2], "path": line[3:]} for line in lines[1:] if len(line) > 3]
        return {"root": str(root_p), "branch": branch, "clean": not entries, "entries": entries}
    @app.get("/api/git/log")
    def git_log(root: str | None = None, limit: int = 20):
        root_p = _git_root(root)
        code, out, err = git_run(root_p, "log", f"-{max(1, min(limit, 100))}",
                                 "--pretty=format:%H%x1f%s%x1f%an%x1f%aI")
        if code != 0:
            return {"root": str(root_p), "commits": []}  # empty repo: honest empty log
        commits = []
        for line in out.splitlines():
            parts = line.split("\x1f")
            if len(parts) == 4:
                commits.append({"sha": parts[0], "subject": parts[1], "author": parts[2], "date": parts[3]})
        return {"root": str(root_p), "commits": commits}
    @app.get("/api/git/diff")
    def git_diff(root: str | None = None):
        root_p = _git_root(root)
        _, unstaged, _ = git_run(root_p, "diff")
        _, staged, _ = git_run(root_p, "diff", "--cached")
        return {"root": str(root_p), "diff": (staged + unstaged)[:50000]}
    @app.post("/api/git/commit")
    def git_commit(body: GitCommitIn):
        if not body.approved:
            approval = _make_approval("git_commit", f"Git commit: {body.message}",
                                      {"message": body.message, "root": body.root})
            raise HTTPException(403, {"error": "git commit requires explicit approval",
                                      "requires_approval": True, "approval_id": approval["id"]})
        root_p = _git_root(body.root)
        git_run(root_p, "add", "-A")
        code, out, err = git_run(root_p, "commit", "-m", body.message)
        if code != 0:
            raise HTTPException(409, (out + err).strip()[:500] or "git commit failed (nothing to commit?)")
        _, sha, _ = git_run(root_p, "rev-parse", "HEAD")
        db.event("GitCommitCreated", payload={"root": str(root_p), "sha": sha.strip(), "message": body.message})
        return {"root": str(root_p), "sha": sha.strip(), "message": body.message}

    # ----- generic OAuth (authorization code + PKCE, official endpoints) -----
    @app.get("/api/oauth/{provider}/start")
    def oauth_start(provider: str, client_id: str, redirect_uri: str, scope: str | None = None):
        if provider not in OAUTH_PROVIDERS:
            raise HTTPException(404, f"OAuth not configured for provider: {provider} "
                                     f"(supported: {sorted(OAUTH_PROVIDERS)})")
        return oauth_authorize_url(provider, client_id, redirect_uri, scope)
    @app.post("/api/oauth/{provider}/exchange", status_code=201)
    async def oauth_exchange(provider: str, body: OAuthExchangeIn):
        cfg = OAUTH_PROVIDERS.get(provider)
        if not cfg:
            raise HTTPException(404, f"OAuth not configured for provider: {provider}")
        form = {"grant_type": "authorization_code", "code": body.code,
                "code_verifier": body.code_verifier, "client_id": body.client_id,
                "redirect_uri": body.redirect_uri}
        if body.client_secret:
            form["client_secret"] = body.client_secret
        try:
            async with httpx.AsyncClient(timeout=30) as client:
                resp = await client.post(cfg["token_url"], data=form,
                                         headers={"Accept": "application/json"})
        except Exception as e:
            raise HTTPException(502, f"OAuth token exchange connection failed: {e}")
        try:
            data = resp.json()
        except Exception:
            data = {}
        access_token = data.get("access_token")
        if resp.status_code != 200 or not access_token:
            # Surface the provider's real error; never fake a connected account.
            detail = data.get("error_description") or data.get("error") or resp.text[:300]
            raise HTTPException(502, f"OAuth token exchange failed (HTTP {resp.status_code}): {detail}")
        provider_id = cfg["provider_id"]
        aid = new_id("acc")
        db.execute("INSERT INTO accounts(id,provider_id,label,auth_type,base_url,secret_enc,priority,enabled,status,health,created_at)"
                   " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                   (aid, provider_id, body.label or f"{provider} OAuth", "oauth",
                    BY_ID[provider_id].base_url or None, encrypt(access_token), 100, 1,
                    "connected", "healthy", now()))
        db.event("AccountConnected", account_id=aid, payload={"provider_id": provider_id, "via": "oauth_pkce"})
        account = pub_account(db.one("SELECT * FROM accounts WHERE id=?", (aid,)))
        return {**account, "token_type": data.get("token_type"), "scope": data.get("scope")}

    # ----- auth (app login; separate from AI provider authentication) -----
    def _pub_user(r: dict) -> dict:
        return {"id": r["id"], "email": r["email"], "name": r["name"], "created_at": r["created_at"]}
    def _start_session(user: dict) -> dict:
        token = secrets.token_urlsafe(32)
        db.execute("INSERT INTO sessions(id,user_id,token_hash,created_at) VALUES(?,?,?,?)",
                   (new_id("ses"), user["id"], hashlib.sha256(token.encode()).hexdigest(), now()))
        return {"token": token, "user": _pub_user(user)}
    @app.post("/api/auth/register", status_code=201)
    def auth_register(body: AuthIn):
        email = body.email.strip().lower()
        if "@" not in email or len(body.password) < 8:
            raise HTTPException(422, "valid email and a password of at least 8 characters are required")
        if db.one("SELECT id FROM users WHERE email=?", (email,)):
            raise HTTPException(409, "an account with this email already exists")
        uid = new_id("usr")
        db.execute("INSERT INTO users(id,email,name,password_hash,created_at) VALUES(?,?,?,?,?)",
                   (uid, email, body.name, _hash_password(body.password), now()))
        db.audit("auth.register", actor=uid, detail={"email": email})
        return _start_session(db.one("SELECT * FROM users WHERE id=?", (uid,)))
    @app.post("/api/auth/login")
    def auth_login(body: AuthIn):
        user = db.one("SELECT * FROM users WHERE email=?", (body.email.strip().lower(),))
        if not user or not _check_password(body.password, user["password_hash"]):
            raise HTTPException(401, "invalid email or password")
        db.audit("auth.login", actor=user["id"])
        return _start_session(user)
    @app.get("/api/auth/me")
    def auth_me(request: Request):
        user = _session_user(request)
        if not user:
            raise HTTPException(401, "authentication required")
        return _pub_user(user)
    @app.post("/api/auth/logout")
    def auth_logout(request: Request):
        token = request.headers.get("authorization", "").removeprefix("Bearer ").strip()
        if token:
            db.execute("DELETE FROM sessions WHERE token_hash=?",
                       (hashlib.sha256(token.encode()).hexdigest(),))
        return {"logged_out": True}

    # ----- workspaces / projects -----
    @app.get("/api/workspaces")
    def list_workspaces(): return db.all("SELECT * FROM workspaces ORDER BY created_at")
    @app.post("/api/workspaces", status_code=201)
    def create_workspace(body: WorkspaceIn):
        wid = new_id("wsp")
        db.execute("INSERT INTO workspaces(id,name,created_at) VALUES(?,?,?)", (wid, body.name, now()))
        return db.one("SELECT * FROM workspaces WHERE id=?", (wid,))
    @app.delete("/api/workspaces/{wid}")
    def delete_workspace(wid: str):
        if not db.one("SELECT id FROM workspaces WHERE id=?", (wid,)): raise HTTPException(404, "workspace not found")
        db.execute("DELETE FROM workspaces WHERE id=?", (wid,)); return {"deleted": wid}
    @app.get("/api/projects")
    def list_projects(workspace_id: str | None = None):
        rows = db.all("SELECT * FROM projects ORDER BY created_at DESC")
        return [r for r in rows if not workspace_id or r["workspace_id"] == workspace_id]
    @app.post("/api/projects", status_code=201)
    def create_project(body: ProjectIn):
        if body.workspace_id and not db.one("SELECT id FROM workspaces WHERE id=?", (body.workspace_id,)):
            raise HTTPException(404, "workspace not found")
        pid = new_id("prj")
        db.execute("INSERT INTO projects(id,workspace_id,name,path,repo_url,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                   (pid, body.workspace_id, body.name, body.path, body.repo_url, now(), now()))
        db.event("ProjectCreated", project_id=pid, payload={"name": body.name})
        return db.one("SELECT * FROM projects WHERE id=?", (pid,))
    @app.get("/api/projects/{pid}")
    def get_project(pid: str):
        row = db.one("SELECT * FROM projects WHERE id=?", (pid,))
        if not row: raise HTTPException(404, "project not found")
        return row
    @app.patch("/api/projects/{pid}")
    def patch_project(pid: str, body: ProjectPatch):
        if not db.one("SELECT id FROM projects WHERE id=?", (pid,)): raise HTTPException(404, "project not found")
        for field in ("name", "path", "repo_url"):
            if getattr(body, field) is not None:
                db.execute(f"UPDATE projects SET {field}=?, updated_at=? WHERE id=?", (getattr(body, field), now(), pid))
        return db.one("SELECT * FROM projects WHERE id=?", (pid,))
    @app.delete("/api/projects/{pid}")
    def delete_project(pid: str):
        if not db.one("SELECT id FROM projects WHERE id=?", (pid,)): raise HTTPException(404, "project not found")
        db.execute("DELETE FROM projects WHERE id=?", (pid,)); return {"deleted": pid}
    @app.post("/api/projects/{pid}/clone")
    def clone_project(pid: str):
        project = db.one("SELECT * FROM projects WHERE id=?", (pid,))
        if not project: raise HTTPException(404, "project not found")
        if not project.get("repo_url"):
            raise HTTPException(422, "project has no repo_url to clone")
        slug = re.sub(r"[^A-Za-z0-9_.-]+", "-", project["name"]).strip("-") or pid
        dest = resolve_inside(workspace_root(), f"projects/{slug}")
        if dest.exists() and any(dest.iterdir()):
            raise HTTPException(409, f"destination already exists: {dest}")
        dest.parent.mkdir(parents=True, exist_ok=True)
        proc = subprocess.run(["git", "clone", "--depth", "1", project["repo_url"], str(dest)],
                              capture_output=True, text=True, timeout=180)
        if proc.returncode != 0:
            raise HTTPException(502, f"git clone failed: {(proc.stderr or proc.stdout)[:400]}")
        db.execute("UPDATE projects SET path=?, updated_at=? WHERE id=?", (str(dest), now(), pid))
        db.event("ProjectCloned", project_id=pid, payload={"path": str(dest)})
        return db.one("SELECT * FROM projects WHERE id=?", (pid,))

    # ----- approvals -----
    def _pub_approval(r: dict) -> dict:
        return {**r, "detail": json.loads(r.get("detail") or "{}")}
    @app.get("/api/approvals")
    def list_approvals(status: str | None = None):
        rows = db.all("SELECT * FROM approvals ORDER BY created_at DESC LIMIT 200")
        return [_pub_approval(r) for r in rows if not status or r["status"] == status]
    @app.post("/api/approvals", status_code=201)
    def create_approval(body: ApprovalIn):
        return _pub_approval(_make_approval(body.kind, body.title, body.detail))
    def _decide_approval(aid: str, decision: str):
        row = db.one("SELECT * FROM approvals WHERE id=?", (aid,))
        if not row: raise HTTPException(404, "approval not found")
        if row["status"] != "pending":
            raise HTTPException(409, f"approval already {row['status']}")
        db.execute("UPDATE approvals SET status=?, decided_at=? WHERE id=?", (decision, now(), aid))
        db.event("ApprovalGranted" if decision == "approved" else "ApprovalRejected",
                 payload={"approval_id": aid, "kind": row["kind"]})
        db.audit(f"approval.{decision}", detail={"approval_id": aid, "kind": row["kind"]})
        return _pub_approval(db.one("SELECT * FROM approvals WHERE id=?", (aid,)))
    @app.post("/api/approvals/{aid}/approve")
    def approve_approval(aid: str): return _decide_approval(aid, "approved")
    @app.post("/api/approvals/{aid}/reject")
    def reject_approval(aid: str): return _decide_approval(aid, "rejected")

    # ----- file changes: propose / apply / reject / revert -----
    def _propose_change(path: str, content: str, root: str | None, agent_id: str | None) -> dict:
        enforce_hooks("before_file_write", f"{path}\n{content}")
        try:
            target = resolve_inside(workspace_root(root), path)
        except PathTraversalError as e:
            raise HTTPException(403, str(e))
        old = target.read_text(errors="replace") if target.is_file() else None
        diff = "".join(difflib.unified_diff((old or "").splitlines(keepends=True),
                                            content.splitlines(keepends=True),
                                            fromfile=f"a/{path}", tofile=f"b/{path}"))
        cid = new_id("chg")
        db.execute("INSERT INTO file_changes(id,path,root,old_content,new_content,diff,status,agent_id,created_at,updated_at)"
                   " VALUES(?,?,?,?,?,?,?,?,?,?)",
                   (cid, path, root, old, content, diff, "proposed", agent_id, now(), now()))
        db.event("FileChangeProposed", agent_id=agent_id, payload={"change_id": cid, "path": path})
        return db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
    @app.post("/api/workspace/propose", status_code=201)
    def propose_file_change(body: ProposeIn):
        return _propose_change(body.path, body.content, body.root, body.agent_id)
    @app.get("/api/file-changes")
    def list_file_changes(status: str | None = None):
        rows = db.all("SELECT * FROM file_changes ORDER BY created_at DESC LIMIT 200")
        return [r for r in rows if not status or r["status"] == status]
    @app.post("/api/file-changes/{cid}/apply")
    def apply_file_change(cid: str, body: ApplyIn | None = None):
        body = body or ApplyIn()
        change = db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
        if not change: raise HTTPException(404, "file change not found")
        if change["status"] != "proposed":
            raise HTTPException(409, f"file change is {change['status']}, not proposed")
        if not body.approved:
            approval = _make_approval("file_change", f"Apply change to {change['path']}",
                                      {"change_id": cid, "path": change["path"]})
            return JSONResponse({"status": "pending_approval", "approval_id": approval["id"],
                                 "change_id": cid}, status_code=202)
        try:
            target = resolve_inside(workspace_root(change.get("root")), change["path"])
        except PathTraversalError as e:
            raise HTTPException(403, str(e))
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(change["new_content"])
        db.execute("UPDATE file_changes SET status='applied', updated_at=? WHERE id=?", (now(), cid))
        db.event("FileModified", agent_id=change.get("agent_id"),
                 payload={"path": change["path"], "change_id": cid, "via": "file_change_apply"})
        db.audit("file_change.applied", detail={"change_id": cid, "path": change["path"]})
        return db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
    @app.post("/api/file-changes/{cid}/reject")
    def reject_file_change(cid: str):
        change = db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
        if not change: raise HTTPException(404, "file change not found")
        if change["status"] != "proposed":
            raise HTTPException(409, f"file change is {change['status']}, not proposed")
        db.execute("UPDATE file_changes SET status='rejected', updated_at=? WHERE id=?", (now(), cid))
        return db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
    @app.post("/api/file-changes/{cid}/revert")
    def revert_file_change(cid: str):
        change = db.one("SELECT * FROM file_changes WHERE id=?", (cid,))
        if not change: raise HTTPException(404, "file change not found")
        if change["status"] != "applied":
            raise HTTPException(409, f"only applied changes can be reverted (status: {change['status']})")
        try:
            target = resolve_inside(workspace_root(change.get("root")), change["path"])
        except PathTraversalError as e:
            raise HTTPException(403, str(e))
        if change.get("old_content") is None:
            target.unlink(missing_ok=True)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(change["old_content"])
        db.execute("UPDATE file_changes SET status='reverted', updated_at=? WHERE id=?", (now(), cid))
        db.event("FileChangeReverted", payload={"change_id": cid, "path": change["path"]})
        return db.one("SELECT * FROM file_changes WHERE id=?", (cid,))

    # ----- usage + audit -----
    @app.get("/api/usage")
    def list_usage(limit: int = 100):
        rows = db.all("SELECT * FROM usage_records ORDER BY created_at DESC LIMIT ?", (min(limit, 500),))
        totals = db.one("SELECT COALESCE(SUM(prompt_tokens),0) AS prompt_tokens,"
                        " COALESCE(SUM(completion_tokens),0) AS completion_tokens,"
                        " COALESCE(SUM(total_tokens),0) AS total_tokens, COUNT(*) AS runs FROM usage_records")
        return {"records": rows, "totals": totals}
    @app.get("/api/audit-logs")
    def list_audit_logs(limit: int = 100):
        return [{**r, "detail": json.loads(r.get("detail") or "{}")}
                for r in db.all("SELECT * FROM audit_logs ORDER BY created_at DESC LIMIT ?", (min(limit, 500),))]

    # Optional routers from parallel workstreams (integrations / execution ops).
    try:
        from .integrations_ops import router as _integrations_router
        app.include_router(_integrations_router)
    except Exception:
        pass
    try:
        from .execution_ops import router as _execution_router
        app.include_router(_execution_router)
    except Exception:
        pass
    from .coding_runtime import router as _coding_router
    app.include_router(_coding_router)

    return app

app = create_app()
