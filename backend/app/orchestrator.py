from __future__ import annotations
import httpx
from .crypto import decrypt
from .policy import classify_status
from .providers import BY_ID

class ProviderError(Exception):
    def __init__(self, kind: str, detail: str):
        super().__init__(detail); self.kind = kind; self.detail = detail

def _is_mock(account: dict) -> bool:
    return (account.get("base_url") or "").startswith("mock://") or (decrypt(account.get("secret_enc")) or "").startswith("mock-")

def mock_behaviour(account: dict) -> str:
    blob = f"{account.get('base_url') or ''} {decrypt(account.get('secret_enc')) or ''}"
    for token, kind in [("rate-limit", "rate_limit"), ("auth-fail", "auth"), ("outage", "outage")]:
        if token in blob:
            return kind
    return "ok"

async def test_account(account: dict) -> dict:
    """Real model discovery for OpenAI-compatible endpoints; explicit mock for tests. No fake success."""
    provider = BY_ID.get(account["provider_id"])
    if _is_mock(account):
        kind = mock_behaviour(account)
        if kind != "ok":
            return {"ok": False, "detail": f"mock provider simulated {kind}", "models": []}
        return {"ok": True, "detail": "mock provider reachable (test double, not a real provider)",
                "models": list(provider.models_hint) if provider else []}
    base = (account.get("base_url") or (provider.base_url if provider else "")).rstrip("/")
    if not base:
        return {"ok": False, "detail": "no base_url configured for this provider; set one from official docs", "models": []}
    key = decrypt(account.get("secret_enc"))
    headers = {"Authorization": f"Bearer {key}"} if key else {}
    try:
        async with httpx.AsyncClient(timeout=20) as client:
            r = await client.get(f"{base}/models", headers=headers)
    except Exception as e:  # network failure is reported, never faked
        return {"ok": False, "detail": f"connection failed ({classify_status(None, e)}): {e}", "models": []}
    if r.status_code != 200:
        return {"ok": False, "detail": f"provider returned HTTP {r.status_code} ({classify_status(r.status_code)})", "models": []}
    try:
        models = [m.get("id") for m in r.json().get("data", []) if m.get("id")]
    except Exception:
        models = []
    return {"ok": True, "detail": "connection verified via /models", "models": models}

async def chat(account: dict, agent: dict, task: dict) -> str:
    """One orchestrator step. Raises ProviderError with classified kind on failure."""
    provider = BY_ID.get(account["provider_id"])
    model = agent.get("model") or (provider.models_hint[0] if provider and provider.models_hint else "default")
    prompt = f"Task: {task['title']}\n{task.get('description','')}\nContext so far:\n{task.get('context','')}"
    if _is_mock(account):
        kind = mock_behaviour(account)
        if kind != "ok":
            raise ProviderError(kind, f"mock provider simulated {kind}")
        return (f"[mock:{account['provider_id']}/{model}] Completed '{task['title']}'. "
                f"Context preserved ({len(task.get('context',''))} chars).")
    base = (account.get("base_url") or (provider.base_url if provider else "")).rstrip("/")
    if not base:
        raise ProviderError("auth", "no base_url configured for this account")
    key = decrypt(account.get("secret_enc"))
    headers = {"Content-Type": "application/json"}
    if key:
        headers["Authorization"] = f"Bearer {key}"
    body = {"model": model, "messages": [
        {"role": "system", "content": agent.get("instructions") or "You are a software engineering agent."},
        {"role": "user", "content": prompt}]}
    try:
        async with httpx.AsyncClient(timeout=120) as client:
            r = await client.post(f"{base}/chat/completions", headers=headers, json=body)
    except Exception as e:
        raise ProviderError(classify_status(None, e), f"request failed: {e}") from e
    if r.status_code != 200:
        raise ProviderError(classify_status(r.status_code), f"provider HTTP {r.status_code}: {r.text[:300]}")
    try:
        return r.json()["choices"][0]["message"]["content"]
    except Exception as e:
        raise ProviderError("unknown", f"unexpected provider response shape: {e}") from e
