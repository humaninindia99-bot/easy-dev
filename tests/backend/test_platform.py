import os, subprocess
import pytest
from fastapi.testclient import TestClient
from app.main import create_app
from app.orchestrator import (anthropic_payload, gemini_payload, parse_anthropic_response,
                              parse_gemini_response, sort_accounts)
from app.policy import classify_error, validate_base_url

def mk_account(client, label, key, priority=100, provider="openai", **kw):
    r = client.post("/api/accounts", json={"provider_id": provider, "label": label,
                    "auth_type": "api_key", "base_url": "mock://ok", "api_key": key,
                    "priority": priority, **kw})
    assert r.status_code == 201, r.text
    return r.json()

def test_auth_flow(client):
    r = client.post("/api/auth/register", json={"email": "a@b.com", "password": "secret123", "name": "A"})
    assert r.status_code == 201, r.text
    token = r.json()["token"]
    assert client.post("/api/auth/register", json={"email": "a@b.com", "password": "secret123"}).status_code == 409
    assert client.post("/api/auth/login", json={"email": "a@b.com", "password": "wrong-pass"}).status_code == 401
    me = client.get("/api/auth/me", headers={"Authorization": f"Bearer {token}"})
    assert me.status_code == 200 and me.json()["email"] == "a@b.com"
    assert client.get("/api/auth/me").status_code == 401
    login = client.post("/api/auth/login", json={"email": "a@b.com", "password": "secret123"})
    assert login.status_code == 200 and login.json()["token"]
    assert client.post("/api/auth/logout", headers={"Authorization": f"Bearer {token}"}).status_code == 200
    assert client.get("/api/auth/me", headers={"Authorization": f"Bearer {token}"}).status_code == 401
    # password never stored in plaintext
    db = client.app_ref.state.db
    row = db.one("SELECT password_hash FROM users WHERE email='a@b.com'")
    assert "secret123" not in row["password_hash"] and row["password_hash"].startswith("pbkdf2_sha256$")

def test_require_auth_gate(tmp_path, monkeypatch):
    monkeypatch.setenv("EASYDEV_REQUIRE_AUTH", "1")
    app = create_app(str(tmp_path / "auth.db"))
    with TestClient(app) as c:
        assert c.post("/api/workspaces", json={"name": "W"}).status_code == 401
        token = c.post("/api/auth/register", json={"email": "x@y.com", "password": "secret123"}).json()["token"]
        r = c.post("/api/workspaces", json={"name": "W"}, headers={"Authorization": f"Bearer {token}"})
        assert r.status_code == 201

def test_workspaces_projects_and_clone(client, tmp_path, monkeypatch):
    monkeypatch.setenv("EASYDEV_WORKSPACE_ROOT", str(tmp_path / "wsroot"))
    ws = client.post("/api/workspaces", json={"name": "Main"}).json()
    src = tmp_path / "src"; src.mkdir()
    subprocess.run(["git", "init", "-q", "-b", "main"], cwd=src, check=True)
    (src / "README.md").write_text("hello\n")
    subprocess.run(["git", "add", "-A"], cwd=src, check=True)
    subprocess.run(["git", "-c", "user.email=t@t", "-c", "user.name=T", "commit", "-qm", "init"], cwd=src, check=True)
    proj = client.post("/api/projects", json={"workspace_id": ws["id"], "name": "Demo",
                                              "repo_url": str(src)}).json()
    assert client.get(f"/api/projects/{proj['id']}").json()["name"] == "Demo"
    cloned = client.post(f"/api/projects/{proj['id']}/clone")
    assert cloned.status_code == 200, cloned.text
    assert (tmp_path / "wsroot" / "projects" / "Demo" / "README.md").read_text() == "hello\n"
    assert client.post(f"/api/projects/{proj['id']}/clone").status_code == 409

def test_approvals_flow(client):
    appr = client.post("/api/approvals", json={"kind": "deploy", "title": "Deploy prod"}).json()
    assert appr["status"] == "pending"
    assert client.post(f"/api/approvals/{appr['id']}/approve").json()["status"] == "approved"
    assert client.post(f"/api/approvals/{appr['id']}/reject").status_code == 409
    appr2 = client.post("/api/approvals", json={"kind": "deploy", "title": "Deploy again"}).json()
    assert client.post(f"/api/approvals/{appr2['id']}/reject").json()["status"] == "rejected"
    # dangerous terminal command creates a pending approval
    r = client.post("/api/terminal/run", json={"command": "sudo rm -rf /", "approved": False})
    assert r.status_code == 403
    pending = client.get("/api/approvals", params={"status": "pending"}).json()
    assert any(a["kind"] == "terminal_command" for a in pending)

def test_file_change_propose_apply_revert(client, tmp_path, monkeypatch):
    root = tmp_path / "proj"; root.mkdir()
    (root / "a.txt").write_text("old\n")
    monkeypatch.setenv("EASYDEV_WORKSPACE_ROOT", str(root))
    change = client.post("/api/workspace/propose",
                         json={"path": "a.txt", "content": "new\n", "root": str(root)}).json()
    assert change["status"] == "proposed" and "-old" in change["diff"] and "+new" in change["diff"]
    assert (root / "a.txt").read_text() == "old\n"  # not applied yet
    pending = client.post(f"/api/file-changes/{change['id']}/apply", json={"approved": False})
    assert pending.status_code == 202 and pending.json()["approval_id"]
    applied = client.post(f"/api/file-changes/{change['id']}/apply", json={"approved": True})
    assert applied.json()["status"] == "applied" and (root / "a.txt").read_text() == "new\n"
    reverted = client.post(f"/api/file-changes/{change['id']}/revert")
    assert reverted.json()["status"] == "reverted" and (root / "a.txt").read_text() == "old\n"
    # reject path
    change2 = client.post("/api/workspace/propose",
                          json={"path": "b.txt", "content": "x", "root": str(root)}).json()
    assert client.post(f"/api/file-changes/{change2['id']}/reject").json()["status"] == "rejected"
    assert not (root / "b.txt").exists()

def test_agent_tool_loop_modifies_real_file(client, tmp_path, monkeypatch):
    root = tmp_path / "agentws"; root.mkdir()
    monkeypatch.setenv("EASYDEV_WORKSPACE_ROOT", str(root))
    mk_account(client, "Tools", "mock-tools", priority=1)
    task = client.post("/api/tasks", json={"title": "Write report", "description": "do it"}).json()
    r = client.post(f"/api/tasks/{task['id']}/run", json={"max_steps": 8, "root": str(root)})
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["status"] == "completed"
    assert [c["name"] for c in body["tool_calls"]] == ["list_files", "write_file", "read_file"]
    assert "Write report" in (root / "agent-output.txt").read_text()
    events = client.get("/api/events").json()
    assert any(e["type"] == "AgentToolCalled" for e in events)
    usage = client.get("/api/usage").json()
    assert usage["totals"]["runs"] >= 1 and usage["records"][0]["status"] == "ok"
    assert client.get("/api/audit-logs").json()

def test_routing_strategy_selection(client):
    expensive = mk_account(client, "Expensive", "mock-ok", priority=1, cost_per_1k=10.0)
    cheap = mk_account(client, "Cheap", "mock-ok", priority=50, cost_per_1k=0.1)
    assert client.patch("/api/settings", json={"routing_strategy": "cheapest"}).json()["routing_strategy"] == "cheapest"
    task = client.post("/api/tasks", json={"title": "Route me"}).json()
    r = client.post(f"/api/tasks/{task['id']}/run", json={}).json()
    assert r["account_id"] == cheap["id"]
    # unit: capability + context ordering
    rows = [{"id": "a", "priority": 1, "capability_score": 10, "context_window": 1000},
            {"id": "b", "priority": 9, "capability_score": 90, "context_window": 999000}]
    assert sort_accounts(rows, "capability")[0]["id"] == "b"
    assert sort_accounts(rows, "context")[0]["id"] == "b"
    assert client.patch("/api/settings", json={"routing_strategy": "bogus"}).status_code == 422

def test_startup_recovery(tmp_path):
    db_path = str(tmp_path / "recover.db")
    app = create_app(db_path)
    with TestClient(app) as c:
        task = c.post("/api/tasks", json={"title": "Long job"}).json()
        app.state.db.execute("UPDATE tasks SET status='running' WHERE id=?", (task["id"],))
    app2 = create_app(db_path)  # simulated restart
    with TestClient(app2) as c:
        tasks = {t["id"]: t for t in c.get("/api/tasks").json()}
        assert tasks[task["id"]]["status"] == "paused"
        assert any(e["type"] == "TaskRecovered" for e in c.get("/api/events").json())
        assert c.post(f"/api/tasks/{task['id']}/resume").json()["status"] == "pending"

def test_ssrf_guard(client):
    with pytest.raises(ValueError):
        validate_base_url("http://169.254.169.254/latest/meta-data", "openai")
    with pytest.raises(ValueError):
        validate_base_url("http://192.168.1.10:8000/v1", "openai")
    assert validate_base_url("http://localhost:11434/v1", "ollama")
    r = client.post("/api/accounts", json={"provider_id": "openai", "label": "Evil",
                    "base_url": "http://10.0.0.5/v1", "api_key": "k"})
    assert r.status_code == 422
    ok = client.post("/api/accounts", json={"provider_id": "ollama", "label": "Local",
                     "auth_type": "none", "base_url": "http://localhost:11434/v1"})
    assert ok.status_code == 201

def test_failover_classification():
    assert classify_error(429, body="insufficient_quota") == "quota"
    assert classify_error(429) == "rate_limit"
    assert classify_error(404, body="model not found") == "model_unavailable"
    assert classify_error(400, body="context length exceeded") == "context_exceeded"
    assert classify_error(503) == "server_error"
    assert classify_error(401) == "auth"

def test_anthropic_gemini_translation():
    messages = [{"role": "user", "content": "hi"},
                {"role": "assistant", "content": "", "tool_calls": [{"id": "t1", "name": "read_file", "args": {"path": "a.py"}}]},
                {"role": "tool", "tool_call_id": "t1", "name": "read_file", "content": "code"}]
    from app.orchestrator import TOOL_DEFINITIONS
    payload = anthropic_payload("claude-sonnet-4-5", "sys", messages, TOOL_DEFINITIONS)
    assert payload["system"] == "sys" and payload["tools"][0]["input_schema"]["type"] == "object"
    assert payload["messages"][1]["content"][0]["type"] == "tool_use"
    assert payload["messages"][2]["content"][0]["type"] == "tool_result"
    parsed = parse_anthropic_response({"content": [{"type": "text", "text": "done"},
                                       {"type": "tool_use", "id": "t2", "name": "write_file", "input": {"path": "x"}}],
                                       "usage": {"input_tokens": 5, "output_tokens": 7}})
    assert parsed["content"] == "done" and parsed["tool_calls"][0]["name"] == "write_file"
    assert parsed["usage"] == {"prompt_tokens": 5, "completion_tokens": 7}
    g = gemini_payload("sys", messages, TOOL_DEFINITIONS)
    assert g["systemInstruction"]["parts"][0]["text"] == "sys"
    assert g["contents"][1]["parts"][0]["functionCall"]["name"] == "read_file"
    assert g["tools"][0]["functionDeclarations"][0]["name"] == "read_file"
    gp = parse_gemini_response({"candidates": [{"content": {"parts": [{"text": "ok"},
                                {"functionCall": {"name": "list_files", "args": {}}}]}}],
                                "usageMetadata": {"promptTokenCount": 3, "candidatesTokenCount": 4}})
    assert gp["content"] == "ok" and gp["tool_calls"][0]["name"] == "list_files"
    assert gp["usage"]["prompt_tokens"] == 3

def test_rate_limit_middleware(tmp_path, monkeypatch):
    monkeypatch.setenv("EASYDEV_RATE_LIMIT_PER_MIN", "5")
    app = create_app(str(tmp_path / "rl.db"))
    with TestClient(app) as c:
        codes = [c.get("/health").status_code for _ in range(8)]
    assert 429 in codes

def test_thirteen_agents_and_migrations(client):
    agents = client.get("/api/agents").json()
    assert len(agents) == 13
    assert any(a["slug"] == "ai-infrastructure-engineer" for a in agents)
    db = client.app_ref.state.db
    assert db.one("SELECT version FROM schema_migrations")
