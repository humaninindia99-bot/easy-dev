from __future__ import annotations
import json, time
from typing import Any, Callable

import httpx
from .crypto import decrypt
from .policy import classify_error, classify_status, validate_base_url
from .providers import BY_ID

class ProviderError(Exception):
    def __init__(self, kind: str, detail: str):
        super().__init__(detail); self.kind = kind; self.detail = detail

FAILOVER_KINDS = ("rate_limit", "quota", "auth", "outage", "server_error", "timeout", "model_unavailable")

def _is_mock(account: dict) -> bool:
    return (account.get("base_url") or "").startswith("mock://") or (decrypt(account.get("secret_enc")) or "").startswith("mock-")

def mock_behaviour(account: dict) -> str:
    blob = f"{account.get('base_url') or ''} {decrypt(account.get('secret_enc')) or ''}"
    for token, kind in [("rate-limit", "rate_limit"), ("quota", "quota"), ("auth-fail", "auth"),
                        ("outage", "outage"), ("mock-tools", "tools")]:
        if token in blob:
            return kind
    return "ok"

# ---------- routing ----------
def sort_accounts(candidates: list[dict], strategy: str = "priority",
                  agent_account_id: str | None = None) -> list[dict]:
    """Order candidate accounts by routing strategy. The agent's pinned account
    wins only under priority/balanced; explicit strategies are honoured as-is."""
    rows = list(candidates)
    if strategy == "cheapest":
        rows.sort(key=lambda r: (r.get("cost_per_1k") is None, r.get("cost_per_1k") or 0, r.get("priority", 100)))
    elif strategy == "capability":
        rows.sort(key=lambda r: (-(r.get("capability_score") or 0), r.get("priority", 100)))
    elif strategy == "fastest":
        rows.sort(key=lambda r: (r.get("avg_latency_ms") is None, r.get("avg_latency_ms") or 0, r.get("priority", 100)))
    elif strategy == "context":
        rows.sort(key=lambda r: (-(r.get("context_window") or 0), r.get("priority", 100)))
    elif strategy == "balanced":
        def score(r):
            return (-(r.get("capability_score") or 0) / 10.0
                    + (r.get("cost_per_1k") or 0) * 2
                    + (r.get("avg_latency_ms") or 1000) / 1000.0
                    + (r.get("priority", 100)) / 100.0)
        rows.sort(key=score)
        if agent_account_id:
            rows.sort(key=lambda r: 0 if r["id"] == agent_account_id else 1)
    else:  # priority
        rows.sort(key=lambda r: (r.get("priority", 100), r.get("created_at", "")))
        if agent_account_id:
            rows.sort(key=lambda r: 0 if r["id"] == agent_account_id else 1)
    return rows

# ---------- native provider translation (Anthropic / Gemini) ----------
def anthropic_payload(model: str, system: str, messages: list[dict], tools: list[dict] | None = None) -> dict:
    converted = []
    for m in messages:
        if m["role"] == "system":
            continue
        if m["role"] == "tool":
            converted.append({"role": "user", "content": [
                {"type": "tool_result", "tool_use_id": m.get("tool_call_id", ""), "content": str(m.get("content", ""))}]})
        elif m.get("tool_calls"):
            blocks = [{"type": "text", "text": m.get("content") or ""}] if m.get("content") else []
            for tc in m["tool_calls"]:
                blocks.append({"type": "tool_use", "id": tc["id"], "name": tc["name"], "input": tc.get("args") or {}})
            converted.append({"role": "assistant", "content": blocks})
        else:
            converted.append({"role": m["role"], "content": str(m.get("content", ""))})
    payload: dict[str, Any] = {"model": model, "max_tokens": 4096, "system": system, "messages": converted}
    if tools:
        payload["tools"] = [{"name": t["function"]["name"], "description": t["function"].get("description", ""),
                             "input_schema": t["function"]["parameters"]} for t in tools]
    return payload

def parse_anthropic_response(data: dict) -> dict:
    text, tool_calls = [], []
    for block in data.get("content", []):
        if block.get("type") == "text":
            text.append(block.get("text", ""))
        elif block.get("type") == "tool_use":
            tool_calls.append({"id": block.get("id", ""), "name": block.get("name", ""),
                               "args": block.get("input") or {}})
    usage = data.get("usage") or {}
    return {"content": "".join(text), "tool_calls": tool_calls,
            "usage": {"prompt_tokens": usage.get("input_tokens"),
                      "completion_tokens": usage.get("output_tokens")}}

def gemini_payload(system: str, messages: list[dict], tools: list[dict] | None = None) -> dict:
    contents = []
    for m in messages:
        if m["role"] == "system":
            continue
        if m["role"] == "tool":
            contents.append({"role": "user", "parts": [
                {"functionResponse": {"name": m.get("name", "tool"),
                                      "response": {"result": str(m.get("content", ""))}}}]})
        elif m.get("tool_calls"):
            parts = [{"text": m["content"]}] if m.get("content") else []
            for tc in m["tool_calls"]:
                parts.append({"functionCall": {"name": tc["name"], "args": tc.get("args") or {}}})
            contents.append({"role": "model", "parts": parts})
        else:
            contents.append({"role": "model" if m["role"] == "assistant" else "user",
                             "parts": [{"text": str(m.get("content", ""))}]})
    payload: dict[str, Any] = {"systemInstruction": {"parts": [{"text": system}]}, "contents": contents}
    if tools:
        payload["tools"] = [{"functionDeclarations": [
            {"name": t["function"]["name"], "description": t["function"].get("description", ""),
             "parameters": t["function"]["parameters"]} for t in tools]}]
    return payload

def parse_gemini_response(data: dict) -> dict:
    text, tool_calls = [], []
    candidates = data.get("candidates") or []
    parts = ((candidates[0].get("content") or {}).get("parts") or []) if candidates else []
    for i, part in enumerate(parts):
        if "text" in part:
            text.append(part["text"])
        elif "functionCall" in part:
            fc = part["functionCall"]
            tool_calls.append({"id": f"gemini-{i}", "name": fc.get("name", ""), "args": fc.get("args") or {}})
    usage = data.get("usageMetadata") or {}
    return {"content": "".join(text), "tool_calls": tool_calls,
            "usage": {"prompt_tokens": usage.get("promptTokenCount"),
                      "completion_tokens": usage.get("candidatesTokenCount")}}

TOOL_DEFINITIONS = [
    {"type": "function", "function": {"name": "read_file", "description": "Read a workspace file",
     "parameters": {"type": "object", "properties": {"path": {"type": "string"}}, "required": ["path"]}}},
    {"type": "function", "function": {"name": "write_file", "description": "Write a workspace file",
     "parameters": {"type": "object", "properties": {"path": {"type": "string"}, "content": {"type": "string"}},
                    "required": ["path", "content"]}}},
    {"type": "function", "function": {"name": "list_files", "description": "List workspace files",
     "parameters": {"type": "object", "properties": {"path": {"type": "string"}}}}},
    {"type": "function", "function": {"name": "run_command", "description": "Run a shell command in the workspace (approval policy applies)",
     "parameters": {"type": "object", "properties": {"command": {"type": "string"}}, "required": ["command"]}}},
    {"type": "function", "function": {"name": "search_code", "description": "Search workspace code for a pattern",
     "parameters": {"type": "object", "properties": {"pattern": {"type": "string"}}, "required": ["pattern"]}}},
]

async def test_account(account: dict) -> dict:
    provider = BY_ID.get(account["provider_id"])
    if _is_mock(account):
        kind = mock_behaviour(account)
        if kind not in ("ok", "tools"):
            return {"ok": False, "detail": f"mock provider simulated {kind}", "models": [], "latency_ms": 1.0}
        return {"ok": True, "detail": "mock provider reachable (test double, not a real provider)",
                "models": list(provider.models_hint) if provider else [], "latency_ms": 1.0}
    base = (account.get("base_url") or (provider.base_url if provider else "")).rstrip("/")
    if not base:
        return {"ok": False, "detail": "no base_url configured for this provider; set one from official docs", "models": []}
    try:
        validate_base_url(base, account["provider_id"])
    except ValueError as e:
        return {"ok": False, "detail": f"SSRF guard: {e}", "models": []}
    key = decrypt(account.get("secret_enc"))
    if account["provider_id"] == "anthropic" and "anthropic.com" in base:
        url = f"{base}/models"
        headers = {"x-api-key": key or "", "anthropic-version": "2023-06-01"}
    elif account["provider_id"] == "google-gemini" and "generativelanguage" in base:
        root = base.split("/v1beta")[0]
        url = f"{root}/v1beta/models"
        headers = {"x-goog-api-key": key or ""}
    else:
        url = f"{base}/models"
        headers = {"Authorization": f"Bearer {key}"} if key else {}
    started = time.monotonic()
    try:
        async with httpx.AsyncClient(timeout=20) as client:
            r = await client.get(url, headers=headers)
    except Exception as e:
        return {"ok": False, "detail": f"connection failed ({classify_error(None, e)}): {e}", "models": []}
    latency = (time.monotonic() - started) * 1000
    if r.status_code != 200:
        return {"ok": False, "detail": f"provider returned HTTP {r.status_code} ({classify_error(r.status_code, body=r.text)})",
                "models": [], "latency_ms": latency}
    try:
        data = r.json()
        items = data.get("data") or data.get("models") or []
        models = [(m.get("id") or m.get("name", "").removeprefix("models/")) for m in items]
        models = [m for m in models if m]
    except Exception:
        models = []
    return {"ok": True, "detail": "connection verified via model discovery", "models": models, "latency_ms": latency}

async def _provider_step(account: dict, model: str, system: str, messages: list[dict],
                         tools: list[dict] | None) -> dict:
    """One normalized provider call: {content, tool_calls, usage, latency_ms}."""
    provider = BY_ID.get(account["provider_id"])
    base = (account.get("base_url") or (provider.base_url if provider else "")).rstrip("/")
    if not base:
        raise ProviderError("auth", "no base_url configured for this account")
    try:
        validate_base_url(base, account["provider_id"])
    except ValueError as e:
        raise ProviderError("auth", f"SSRF guard: {e}") from e
    key = decrypt(account.get("secret_enc"))
    started = time.monotonic()
    try:
        async with httpx.AsyncClient(timeout=120) as client:
            if account["provider_id"] == "anthropic" and "anthropic.com" in base:
                r = await client.post(f"{base}/messages",
                                      headers={"x-api-key": key or "", "anthropic-version": "2023-06-01",
                                               "Content-Type": "application/json"},
                                      json=anthropic_payload(model, system, messages, tools))
                parser = parse_anthropic_response
            elif account["provider_id"] == "google-gemini" and "generativelanguage" in base and "/openai" not in base:
                root = base.split("/v1beta")[0]
                r = await client.post(f"{root}/v1beta/models/{model}:generateContent",
                                      headers={"x-goog-api-key": key or "", "Content-Type": "application/json"},
                                      json=gemini_payload(system, messages, tools))
                parser = parse_gemini_response
            else:
                headers = {"Content-Type": "application/json"}
                if key:
                    headers["Authorization"] = f"Bearer {key}"
                body: dict[str, Any] = {"model": model,
                                        "messages": [{"role": "system", "content": system}] + messages}
                if tools:
                    body["tools"] = tools
                r = await client.post(f"{base}/chat/completions", headers=headers, json=body)
                parser = None
    except ProviderError:
        raise
    except Exception as e:
        raise ProviderError(classify_error(None, e), f"request failed: {e}") from e
    latency = (time.monotonic() - started) * 1000
    if r.status_code != 200:
        raise ProviderError(classify_error(r.status_code, body=r.text),
                            f"provider HTTP {r.status_code}: {r.text[:300]}")
    try:
        data = r.json()
        if parser is not None:
            result = parser(data)
        else:
            msg = data["choices"][0]["message"]
            tool_calls = []
            for tc in msg.get("tool_calls") or []:
                fn = tc.get("function") or {}
                try:
                    args = json.loads(fn.get("arguments") or "{}")
                except Exception:
                    args = {}
                tool_calls.append({"id": tc.get("id", ""), "name": fn.get("name", ""), "args": args})
            usage = data.get("usage") or {}
            result = {"content": msg.get("content") or "", "tool_calls": tool_calls,
                      "usage": {"prompt_tokens": usage.get("prompt_tokens"),
                                "completion_tokens": usage.get("completion_tokens")}}
    except ProviderError:
        raise
    except Exception as e:
        raise ProviderError("unknown", f"unexpected provider response shape: {e}") from e
    result["latency_ms"] = latency
    return result

def _mock_step(account: dict, model: str, task: dict) -> dict:
    kind = mock_behaviour(account)
    if kind not in ("ok", "tools"):
        raise ProviderError(kind, f"mock provider simulated {kind}")
    return {"content": (f"[mock:{account['provider_id']}/{model}] Completed '{task['title']}'. "
                        f"Context preserved ({len(task.get('context',''))} chars)."),
            "tool_calls": [], "usage": {"prompt_tokens": 10, "completion_tokens": 20}, "latency_ms": 1.0}

async def chat(account: dict, agent: dict, task: dict) -> str:
    result = await run_agent_loop(account, agent, task, tool_executor=None, max_steps=1)
    return result["output"]

async def run_agent_loop(account: dict, agent: dict, task: dict,
                         tool_executor: Callable[[str, dict], str] | None = None,
                         max_steps: int = 8, on_tool: Callable[[str, dict, str], None] | None = None) -> dict:
    """Agent loop with tool calling. Returns {output, usage, latency_ms, steps, tool_calls_made}.
    tool_executor(name, args) -> result string; exceptions become tool errors fed back to the model."""
    provider = BY_ID.get(account["provider_id"])
    model = agent.get("model") or (provider.models_hint[0] if provider and provider.models_hint else "default")
    system = agent.get("instructions") or "You are a software engineering agent."
    prompt = f"Task: {task['title']}\n{task.get('description','')}\nContext so far:\n{task.get('context','')}"
    messages: list[dict] = [{"role": "user", "content": prompt}]
    usage = {"prompt_tokens": 0, "completion_tokens": 0}
    total_latency, tool_calls_made = 0.0, []

    if _is_mock(account) and mock_behaviour(account) == "tools" and tool_executor is not None:
        # Scripted deterministic tool sequence (test double, clearly labelled).
        script = [("list_files", {"path": "."}),
                  ("write_file", {"path": "agent-output.txt",
                                  "content": f"Completed by agent: {task['title']}\n{task.get('description','')}\n"}),
                  ("read_file", {"path": "agent-output.txt"})]
        results = []
        for name, args in script[:max_steps]:
            try:
                result = tool_executor(name, args)
            except Exception as e:
                result = f"tool error: {e}"
            tool_calls_made.append({"name": name, "args": args, "result": str(result)[:500]})
            if on_tool:
                on_tool(name, args, str(result))
            results.append(f"{name}: {str(result)[:200]}")
        return {"output": f"[mock-tools:{account['provider_id']}/{model}] " + " | ".join(results),
                "usage": {"prompt_tokens": 30, "completion_tokens": 40},
                "latency_ms": 1.0, "steps": len(tool_calls_made), "tool_calls_made": tool_calls_made}

    for step in range(max(1, max_steps)):
        if _is_mock(account):
            result = _mock_step(account, model, task)
        else:
            result = await _provider_step(account, model, system, messages,
                                          TOOL_DEFINITIONS if tool_executor else None)
        total_latency += result.get("latency_ms") or 0
        for k in usage:
            if (result.get("usage") or {}).get(k):
                usage[k] += result["usage"][k]
        calls = result.get("tool_calls") or []
        if not calls or tool_executor is None:
            return {"output": result.get("content") or "", "usage": usage,
                    "latency_ms": total_latency, "steps": step + 1, "tool_calls_made": tool_calls_made}
        messages.append({"role": "assistant", "content": result.get("content") or "", "tool_calls": calls})
        for call in calls:
            try:
                tool_result = tool_executor(call["name"], call.get("args") or {})
            except Exception as e:
                tool_result = f"tool error: {e}"
            tool_calls_made.append({"name": call["name"], "args": call.get("args") or {},
                                    "result": str(tool_result)[:500]})
            if on_tool:
                on_tool(call["name"], call.get("args") or {}, str(tool_result))
            messages.append({"role": "tool", "tool_call_id": call.get("id", ""), "name": call["name"],
                             "content": str(tool_result)[:8000]})
    return {"output": f"Stopped: agent step budget ({max_steps}) exhausted.",
            "usage": usage, "latency_ms": total_latency, "steps": max_steps,
            "tool_calls_made": tool_calls_made}
