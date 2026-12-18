def mk_account(client, label, key, priority=100, provider="openai"):
    r = client.post("/api/accounts", json={"provider_id": provider, "label": label,
                    "auth_type": "api_key", "base_url": "mock://ok", "api_key": key, "priority": priority})
    assert r.status_code == 201, r.text
    return r.json()

def test_health_and_providers(client):
    assert client.get("/health").json()["status"] == "ok"
    ids = {p["id"] for p in client.get("/api/providers").json()}
    assert {"openai", "anthropic", "google-gemini", "openrouter", "ollama",
            "github", "gitlab", "cloudflare"} <= ids

def test_two_accounts_same_provider_and_secret_never_returned(client):
    a = mk_account(client, "OpenAI #1", "sk-secret-one")
    b = mk_account(client, "OpenAI #2", "sk-secret-two")
    assert a["id"] != b["id"]
    listed = client.get("/api/accounts").json()
    assert len([x for x in listed if x["provider_id"] == "openai"]) == 2
    blob = str(listed) + str(a)
    assert "sk-secret" not in blob and "secret_enc" not in blob
    # stored encrypted at rest, not plaintext
    row = client.app_ref.state.db.one("SELECT secret_enc FROM accounts WHERE id=?", (a["id"],))
    assert row["secret_enc"] and "sk-secret-one" not in row["secret_enc"]

def test_twelve_default_agents_and_messaging_delegation(client):
    agents = client.get("/api/agents").json()
    assert len(agents) == 13
    pm, backend = agents[0], agents[2]
    task = client.post("/api/tasks", json={"title": "Build auth", "assigned_agent_id": pm["id"],
                                           "context": "use JWT"}).json()
    msg = client.post("/api/messages", json={"from_agent_id": pm["id"], "to_agent_id": backend["id"],
                                             "task_id": task["id"], "body": "Please implement /login", "kind": "request"})
    assert msg.status_code == 201
    child = client.post(f"/api/tasks/{task['id']}/delegate",
                        json={"to_agent_id": backend["id"], "note": "Implement auth API"})
    assert child.status_code == 201 and child.json()["depth"] == 1
    assert child.json()["context"] == "use JWT"
    # delegation depth cap
    cur = child.json()
    for _ in range(4):
        cur = client.post(f"/api/tasks/{cur['id']}/delegate",
                          json={"to_agent_id": backend["id"], "note": "deeper"}).json()
    assert cur["depth"] == 5
    over = client.post(f"/api/tasks/{cur['id']}/delegate", json={"to_agent_id": backend["id"], "note": "too deep"})
    assert over.status_code == 409

def test_rate_limit_failover_to_second_account_resumes_task(client):
    limited = mk_account(client, "Claude limited", "mock-rate-limit", priority=1, provider="anthropic")
    backup = mk_account(client, "GPT backup", "mock-ok", priority=2, provider="openai")
    agent = client.get("/api/agents").json()[3]  # frontend
    client.patch(f"/api/agents/{agent['id']}", json={"account_id": limited["id"], "model": "claude-sonnet-4-5"})
    task = client.post("/api/tasks", json={"title": "Build login UI", "assigned_agent_id": agent["id"],
                                           "context": "half done: form exists"}).json()
    r = client.post(f"/api/tasks/{task['id']}/run")
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["status"] == "completed" and body["account_id"] == backup["id"]
    assert "Context preserved" in body["output"]
    types = [e["type"] for e in body["events"]]
    assert "AccountRateLimited" in types and "ModelFallbackStarted" in types and "TaskCompleted" in types
    accounts = {a["id"]: a for a in client.get("/api/accounts").json()}
    assert accounts[limited["id"]]["status"] == "rate_limited"
    assert any(e["type"] == "ModelFallbackCompleted" for e in client.get("/api/events").json())

def test_failover_disabled_does_not_switch(client):
    mk_account(client, "Limited", "mock-rate-limit", priority=1, provider="anthropic")
    mk_account(client, "Backup", "mock-ok", priority=2)
    client.patch("/api/settings", json={"auto_failover": False})
    task = client.post("/api/tasks", json={"title": "X"}).json()
    body = client.post(f"/api/tasks/{task['id']}/run").json()
    assert body["status"] == "failed" and "rate_limit" in body["output"]

def test_integration_token_encrypted_never_returned(client):
    r = client.post("/api/integrations", json={"kind": "github", "label": "my gh", "token": "ghp_supersecret"})
    assert r.status_code == 201 and "ghp_supersecret" not in r.text
    for kind in ("gitlab", "cloudflare"):
        rr = client.post("/api/integrations", json={"kind": kind, "label": kind, "token": f"{kind}-secret"})
        assert rr.status_code == 201 and f"{kind}-secret" not in rr.text
    row = client.app_ref.state.db.one("SELECT token_enc FROM integrations WHERE kind='github'")
    assert "ghp_supersecret" not in row["token_enc"]
    assert client.post("/api/integrations", json={"kind": "bitbucket", "label": "x"}).status_code == 422

def test_dangerous_command_rejected_and_safe_runs(client):
    bad = client.post("/api/terminal/run", json={"command": "sudo rm -rf /", "approved": False})
    assert bad.status_code == 403 and "approval" in bad.text
    ok = client.post("/api/terminal/run", json={"command": "echo easy-dev", "approved": False})
    assert ok.status_code == 200 and "easy-dev" in ok.json()["stdout"]

def test_workspace_traversal_rejected_and_roundtrip(client, tmp_path):
    root = str(tmp_path)
    w = client.post("/api/workspace/file", json={"path": "src/app.py", "content": "print(1)\n", "root": root})
    assert w.status_code == 200
    got = client.get("/api/workspace/file", params={"path": "src/app.py", "root": root})
    assert got.json()["content"] == "print(1)\n"
    assert client.get("/api/workspace/file", params={"path": "../escape.txt", "root": root}).status_code == 403
    assert client.post("/api/workspace/file",
                       json={"path": "../../escape.txt", "content": "x", "root": root}).status_code == 403
    tree = client.get("/api/workspace/tree", params={"root": root}).json()
    assert any(e["path"] == "src/app.py" for e in tree["entries"])

def test_skills_mcp_and_ssh(client):
    skill = client.post("/api/skills", json={"content": "---\nname: tdd\ndescription: Test first\n---\nWrite tests first."}).json()
    assert skill["name"] == "tdd"
    agent = client.get("/api/agents").json()[0]
    assert client.post(f"/api/skills/{skill['id']}/assign", json={"agent_id": agent["id"]}).status_code == 200
    assert skill["id"] in client.get("/api/agents").json()[0]["skill_ids"]
    denied = client.post("/api/mcp-servers", json={"name": "fs", "command": "npx", "args": ["-y", "srv"], "enabled": True})
    assert denied.status_code == 403
    allowed = client.post("/api/mcp-servers", json={"name": "fs", "command": "npx", "enabled": True, "permission_granted": True})
    assert allowed.status_code == 201
    ssh = client.post("/api/ssh-servers", json={"label": "prod", "host": "example.com", "username": "deploy",
                                                "allowed_paths": ["/opt/app"], "private_key": "PRIVATE-KEY-SECRET"})
    assert ssh.status_code == 201 and "PRIVATE-KEY-SECRET" not in ssh.text and ssh.json()["has_credentials"]
