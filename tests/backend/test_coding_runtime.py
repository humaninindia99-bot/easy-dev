"""Acceptance tests for the coding-agent runtime (CONTRACT4).

Scripted mock-tools provider (clearly labelled test double) drives the real
session/tool loop against a real temp project: analyze, modify, test, fix.
"""
import json, subprocess
from pathlib import Path

from fastapi.testclient import TestClient
from app.main import create_app

def mk_account(client, label, key, priority=1, provider="openai"):
    r = client.post("/api/accounts", json={
        "provider_id": provider, "label": label, "auth_type": "api_key",
        "base_url": "mock://ok", "api_key": key, "priority": priority})
    assert r.status_code == 201, r.text
    return r.json()

def git_init(root: Path):
    subprocess.run(["git", "init", "-q", "-b", "main"], cwd=root, check=True)
    subprocess.run(["git", "add", "-A"], cwd=root, check=True)
    subprocess.run(["git", "-c", "user.email=t@t", "-c", "user.name=t",
                    "commit", "-qm", "init"], cwd=root, check=True)

def make_project(tmp_path):
    root = tmp_path / "proj"; (root / "tests").mkdir(parents=True)
    (root / "calc.py").write_text("def add(a, b):\n    return a - b  # BUG\n")
    (root / "README.md").write_text("# Demo\nTODO: fix add\n")
    (root / "tests" / "test_calc.py").write_text(
        "from calc import add\n\ndef test_add():\n    assert add(2, 3) == 5\n")
    git_init(root)
    return root

def new_session(client, root, **kw):
    r = client.post("/api/sessions", json={"title": "Fix calc", "root": str(root),
                                           "permission_mode": "auto", **kw})
    assert r.status_code == 201, r.text
    return r.json()

def send(client, sid, content, **kw):
    r = client.post(f"/api/sessions/{sid}/message", json={"content": content, **kw})
    assert r.status_code == 200, r.text
    return r.json()

def test_acceptance_analyze_modify_test_fix_diff(client, tmp_path):
    root = make_project(tmp_path)
    mk_account(client, "Tools", "mock-tools", priority=1)
    s = new_session(client, root)
    # 1) analyze: read + search + git status via default mock script
    out = send(client, s["id"], "Analyze this project and find the bug")
    names = [c["name"] for c in out["tool_calls"]]
    assert names == ["list_directory", "search_text", "git_status"], names
    assert "calc.py" in out["tool_calls"][0]["result_summary"]
    # 2) run tests -> failing
    out = send(client, s["id"], 'Run tests [[tool:test_runner {}]]')
    assert "exit=1" in out["tool_calls"][0]["result_summary"] or \
           "failed" in out["tool_calls"][0]["result_summary"]
    # 3) modify two files via tools (edit_file + write_file), then re-test
    fix = ('Fix it '
           '[[tool:read_file {"path": "calc.py"}]] '
           '[[tool:edit_file {"path": "calc.py", "old_string": "return a - b  # BUG", '
           '"new_string": "return a + b"}]] '
           '[[tool:write_file {"path": "NOTES.md", "content": "add() fixed\\n"}]] '
           '[[tool:test_runner {}]]')
    out = send(client, s["id"], fix)
    assert [c["name"] for c in out["tool_calls"]] == \
        ["read_file", "edit_file", "write_file", "test_runner"]
    assert "1 passed" in out["tool_calls"][-1]["result_summary"]
    assert set(out["modified_files"]) == {"calc.py", "NOTES.md"}
    assert "return a + b" in out["diff"] and "NOTES.md" in out["diff"]
    assert (root / "calc.py").read_text().count("a + b") == 1
    # messages persisted with tool calls/results
    msgs = client.get(f"/api/sessions/{s['id']}/messages").json()
    assert [m["role"] for m in msgs] == ["user", "assistant"] * 3
    assert msgs[-1]["tool_calls"] and msgs[-1]["tool_results"]
    assert msgs[-1]["account_id"] == out["account_id"]

def test_session_persists_across_restart(tmp_path):
    root = make_project(tmp_path)
    db_path = str(tmp_path / "restart.db")
    with TestClient(create_app(db_path)) as c:
        mk_account(c, "Tools", "mock-tools")
        s = new_session(c, root)
        send(c, s["id"], "Analyze the project")
        sid = s["id"]
    with TestClient(create_app(db_path)) as c2:  # simulated restart, same DB
        sessions = c2.get("/api/sessions").json()
        assert [x["id"] for x in sessions] == [sid]
        msgs = c2.get(f"/api/sessions/{sid}/messages").json()
        assert len(msgs) == 2 and msgs[1]["tool_calls"]
        out = send(c2, sid, "Analyze again")  # resume works
        assert out["tool_calls"]

def test_plan_mode_read_only_and_ask_mode_proposal(client, tmp_path):
    root = make_project(tmp_path)
    mk_account(client, "Tools", "mock-tools")
    s = new_session(client, root)
    out = send(client, s["id"],
               'Plan the fix [[tool:write_file {"path": "calc.py", "content": "x"}]]',
               plan_only=True)
    assert "plan mode is read-only" in out["tool_calls"][0]["result_summary"]
    assert "a - b" in (root / "calc.py").read_text()  # untouched
    # ask mode: write becomes proposal + approval, file untouched until applied
    out = send(client, s["id"],
               'Fix [[tool:edit_file {"path": "calc.py", "old_string": "return a - b  # BUG", '
               '"new_string": "return a + b"}]]', permission_mode="ask")
    assert "proposed change" in out["tool_calls"][0]["result_summary"]
    assert "a - b" in (root / "calc.py").read_text()
    changes = client.get("/api/file-changes?status=proposed").json()
    assert len(changes) == 1 and "a + b" in changes[0]["diff"]
    approvals = client.get("/api/approvals?status=pending").json()
    assert any(a["kind"] == "file_change" for a in approvals)
    applied = client.post(f"/api/file-changes/{changes[0]['id']}/apply", json={"approved": True})
    assert applied.json()["status"] == "applied"
    assert "a + b" in (root / "calc.py").read_text()

def test_conflict_detection_and_path_confinement(client, tmp_path):
    root = make_project(tmp_path)
    mk_account(client, "Tools", "mock-tools")
    s = new_session(client, root)
    send(client, s["id"], 'Read [[tool:read_file {"path": "calc.py"}]]')
    (root / "calc.py").write_text("def add(a, b):\n    return 0  # external edit\n")
    out = send(client, s["id"],
               'Write [[tool:write_file {"path": "calc.py", "content": "clobber"}]]')
    assert "409 conflict" in out["tool_calls"][0]["result_summary"]
    assert "external edit" in (root / "calc.py").read_text()
    out = send(client, s["id"],
               'Escape [[tool:read_file {"path": "../secret.txt"}]] '
               '[[tool:write_file {"path": "/tmp/evil.txt", "content": "x"}]]')
    assert all("403" in c["result_summary"] for c in out["tool_calls"])
    assert not Path("/tmp/evil.txt").exists()

def test_delegate_task_and_session_crud_search(client, tmp_path):
    root = make_project(tmp_path)
    mk_account(client, "Tools", "mock-tools")
    s = new_session(client, root)
    out = send(client, s["id"],
               'Delegate [[tool:delegate_task {"agent": "qa-engineer", '
               '"title": "Verify calc", "description": "Analyze the project tests"}]]')
    assert "delegated to QA Engineer" in out["tool_calls"][0]["result_summary"]
    tasks = client.get("/api/tasks").json()
    assert any(t["title"] == "Verify calc" and t["status"] == "completed" for t in tasks)
    # CRUD + search + archive
    assert client.get("/api/sessions?q=Fix").json()
    assert client.get("/api/sessions?q=Verify").json()  # child session searchable
    renamed = client.patch(f"/api/sessions/{s['id']}", json={"title": "Renamed"}).json()
    assert renamed["title"] == "Renamed"
    archived = client.patch(f"/api/sessions/{s['id']}", json={"status": "archived"}).json()
    assert archived["status"] == "archived"
    assert client.post(f"/api/sessions/{s['id']}/message",
                       json={"content": "hi"}).status_code == 409
    assert client.delete(f"/api/sessions/{s['id']}").json()["deleted"] == s["id"]
    assert client.get(f"/api/sessions/{s['id']}").status_code == 404

def test_failover_mid_session_and_skills_injected(client, tmp_path):
    root = make_project(tmp_path)
    limited = mk_account(client, "Limited", "mock-rate-limit", priority=1, provider="anthropic")
    backup = mk_account(client, "Backup", "mock-tools", priority=2)
    # assign a skill to the default coding agent; context injection must not break the loop
    skill = client.post("/api/skills/install", json={"catalog_id": "tdd-guide"}).json() \
        if client.get("/api/skills/catalog").json() else None
    agents = client.get("/api/agents").json()
    backend = next(a for a in agents if a["slug"] == "backend-developer")
    if skill:
        client.post(f"/api/skills/{skill['id']}/assign", json={"agent_id": backend["id"]})
    s = new_session(client, root, agent_id=backend["id"])
    out = send(client, s["id"], "Analyze this project")
    assert out["account_id"] == backup["id"]
    assert out["failovers"] and out["failovers"][0]["from_account_id"] == limited["id"]
    assert out["failovers"][0]["reason"] == "rate_limit"
    # session preserved: second message continues on the backup account
    out2 = send(client, s["id"], "Analyze again")
    assert out2["account_id"] == backup["id"] and not out2["failovers"]
    events = client.get("/api/events").json()
    assert any(e["type"] == "ModelFallbackCompleted" for e in events)

def test_streaming_sse_and_tool_validation(client, tmp_path):
    root = make_project(tmp_path)
    mk_account(client, "Tools", "mock-tools")
    s = new_session(client, root)
    r = client.post(f"/api/sessions/{s['id']}/message/stream",
                    json={"content": 'Go [[tool:read_file {"path": "calc.py"}]] '
                                     '[[tool:bogus_tool {}]] [[tool:read_file {}]]'})
    assert r.status_code == 200, r.text
    assert "text/event-stream" in r.headers["content-type"]
    assert "event: tool_call" in r.text and "event: tool_result" in r.text
    assert "event: done" in r.text and "unknown tool" in r.text
    assert "missing required argument" in r.text
