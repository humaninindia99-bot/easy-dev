"""Integrations ops (GitHub/GitLab/Cloudflare) + execution ops tests.

Upstream APIs are mocked with httpx.MockTransport via the _client() factory;
no real network or credentials are used.
"""
import json
import time

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app import execution_ops, integrations_ops
from app.crypto import encrypt
from app.db import DB, new_id, now


@pytest.fixture()
def env(tmp_path, monkeypatch):
    monkeypatch.setenv("EASYDEV_WORKSPACE_ROOT", str(tmp_path))
    db = DB(str(tmp_path / "ops.db"))
    ids = {}
    for kind in ("github", "gitlab", "cloudflare"):
        iid = new_id("int")
        db.execute(
            "INSERT INTO integrations(id,kind,label,token_enc,base_url,"
            "external_account_id,created_at) VALUES(?,?,?,?,?,?,?)",
            (iid, kind, f"{kind} test", encrypt(f"{kind}-secret-token"),
             None, "cf-account-1" if kind == "cloudflare" else None, now()))
        ids[kind] = iid
    sid = new_id("ssh")
    db.execute(
        "INSERT INTO ssh_servers(id,label,host,port,username,allowed_paths,"
        "secret_enc,created_at) VALUES(?,?,?,?,?,?,?,?)",
        (sid, "prod", "example.invalid", 22, "deploy",
         json.dumps(["/opt/app"]), encrypt(json.dumps({"password": "x"})), now()))
    ids["ssh"] = sid

    app = FastAPI()
    app.state.db = db
    app.include_router(integrations_ops.router)
    app.include_router(execution_ops.router)
    with TestClient(app) as client:
        yield client, ids, db


def mock_upstream(monkeypatch, handler):
    monkeypatch.setattr(
        integrations_ops, "_client",
        lambda: httpx.AsyncClient(transport=httpx.MockTransport(handler)))


def test_github_repos_and_create_pull(env, monkeypatch):
    client, ids, _db = env
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["auth"] = request.headers.get("authorization")
        if request.url.path == "/user/repos":
            return httpx.Response(200, json=[{"full_name": "me/easy-dev"}])
        if request.url.path == "/repos/me/easy-dev/pulls" and request.method == "POST":
            body = json.loads(request.content)
            assert body["head"] == "feature" and body["base"] == "main"
            return httpx.Response(201, json={"number": 7, "title": body["title"]})
        if request.url.path == "/repos/me/easy-dev/actions/runs":
            return httpx.Response(200, json={"workflow_runs": [{"id": 1}]})
        return httpx.Response(404, json={"message": "not found"})

    mock_upstream(monkeypatch, handler)
    iid = ids["github"]
    r = client.get(f"/api/integrations/{iid}/github/repos")
    assert r.status_code == 200 and r.json()[0]["full_name"] == "me/easy-dev"
    assert seen["auth"] == "Bearer github-secret-token"
    assert "github-secret-token" not in r.text

    r = client.post(f"/api/integrations/{iid}/github/repos/me/easy-dev/pulls",
                    json={"title": "feat", "head": "feature"})
    assert r.status_code == 201 and r.json()["number"] == 7

    r = client.get(f"/api/integrations/{iid}/github/actions",
                   params={"owner": "me", "repo": "easy-dev"})
    assert r.status_code == 200 and r.json()["workflow_runs"][0]["id"] == 1
    # owner/repo are required for the actions listing
    assert client.get(f"/api/integrations/{iid}/github/actions").status_code == 422


def test_upstream_error_surfaced_and_kind_mismatch(env, monkeypatch):
    client, ids, _db = env
    mock_upstream(monkeypatch, lambda req: httpx.Response(
        403, json={"message": "API rate limit exceeded"}))
    r = client.get(f"/api/integrations/{ids['github']}/github/repos")
    assert r.status_code == 403
    assert "rate limit" in r.text
    # GitHub routes on a GitLab integration are rejected before any call
    r = client.get(f"/api/integrations/{ids['gitlab']}/github/repos")
    assert r.status_code == 422
    assert client.get("/api/integrations/int_missing/github/repos").status_code == 404


def test_gitlab_projects_and_create_mr(env, monkeypatch):
    client, ids, _db = env
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen["token"] = request.headers.get("private-token")
        if request.url.path == "/api/v4/projects":
            return httpx.Response(200, json=[{"id": 42, "path_with_namespace": "me/app"}])
        if request.url.path == "/api/v4/projects/42/merge_requests":
            return httpx.Response(201, json={"iid": 3})
        return httpx.Response(404, json={"message": "404 Not found"})

    mock_upstream(monkeypatch, handler)
    iid = ids["gitlab"]
    r = client.get(f"/api/integrations/{iid}/gitlab/projects")
    assert r.status_code == 200 and r.json()[0]["id"] == 42
    assert seen["token"] == "gitlab-secret-token"
    r = client.post(f"/api/integrations/{iid}/gitlab/projects/42/merge_requests",
                    json={"source_branch": "feat", "title": "MR"})
    assert r.status_code == 201 and r.json()["iid"] == 3


def test_cloudflare_dns_delete_requires_approval(env, monkeypatch):
    client, ids, _db = env
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append((request.method, request.url.path))
        if request.url.path == "/client/v4/zones":
            return httpx.Response(200, json={"success": True, "result": [{"id": "zone1"}]})
        if request.method == "DELETE":
            return httpx.Response(200, json={"success": True, "result": {"id": "rec1"}})
        if request.url.path.endswith("/workers/scripts"):
            return httpx.Response(200, json={"success": True, "result": [{"id": "w1"}]})
        return httpx.Response(404, json={"success": False})

    mock_upstream(monkeypatch, handler)
    iid = ids["cloudflare"]
    r = client.get(f"/api/integrations/{iid}/cloudflare/zones")
    assert r.status_code == 200 and r.json()["result"][0]["id"] == "zone1"

    url = f"/api/integrations/{iid}/cloudflare/zones/zone1/dns_records/rec1"
    r = client.delete(url)
    assert r.status_code == 403 and r.json()["detail"]["requires_approval"] is True
    assert not any(m == "DELETE" for m, _ in calls)  # never reached upstream

    r = client.delete(url, params={"approved": "true"})
    assert r.status_code == 200 and r.json()["success"] is True

    # workers uses the stored external_account_id
    r = client.get(f"/api/integrations/{iid}/cloudflare/workers")
    assert r.status_code == 200
    assert ("GET", "/client/v4/accounts/cf-account-1/workers/scripts") in calls


def test_terminal_session_echo_and_policy(env):
    client, _ids, db = env
    r = client.post("/api/terminals", json={})
    assert r.status_code == 201
    tid = r.json()["id"]
    try:
        r = client.post(f"/api/terminals/{tid}/input",
                        json={"data": "echo easydev-hello"})
        assert r.status_code == 200
        out, offset = "", 0
        for _ in range(50):
            body = client.get(f"/api/terminals/{tid}/output",
                              params={"since": offset}).json()
            out += body["output"]
            offset = body["next_offset"]
            if "easydev-hello" in out:
                break
            time.sleep(0.1)
        assert "easydev-hello" in out

        # dangerous line is rejected without approval and never executed
        r = client.post(f"/api/terminals/{tid}/input",
                        json={"data": "sudo rm -rf /"})
        assert r.status_code == 403
        assert r.json()["detail"]["requires_approval"] is True
        events = db.all("SELECT type FROM events")
        assert any(e["type"] == "ApprovalRequested" for e in events)
        assert any(e["type"] == "CommandExecuted" for e in events)
    finally:
        r = client.delete(f"/api/terminals/{tid}")
        assert r.status_code == 200 and r.json()["status"] == "stopped"
    assert client.get(f"/api/terminals/{tid}/output").status_code == 404


def test_terminal_cwd_confined_to_workspace(env):
    client, _ids, _db = env
    r = client.post("/api/terminals", json={"cwd": "/etc"})
    assert r.status_code == 403


def test_ssh_ls_policy_rejection_and_fake_listing(env, monkeypatch):
    client, ids, _db = env
    sid = ids["ssh"]
    # outside allowed_paths: rejected before connecting
    r = client.post(f"/api/ssh-servers/{sid}/ls", json={"path": "/etc"})
    assert r.status_code == 403
    # traversal back out of the allowed tree is also rejected
    r = client.post(f"/api/ssh-servers/{sid}/ls", json={"path": "/opt/app/../../etc"})
    assert r.status_code == 403

    monkeypatch.setattr(
        execution_ops, "_sftp_list",
        lambda server, creds, path: [{"name": "main.py", "type": "file",
                                      "size": 10, "modified_at": 0}])
    r = client.post(f"/api/ssh-servers/{sid}/ls", json={"path": "/opt/app/src"})
    assert r.status_code == 200
    assert r.json()["entries"][0]["name"] == "main.py"
    assert "password" not in r.text
