from __future__ import annotations
import re
from pathlib import Path

DANGEROUS = [
    r"\brm\s+(-[a-z]*r[a-z]*f|-[a-z]*f[a-z]*r)\b.*\s(/|~|\*)",
    r"\bsudo\b", r"\bmkfs\b", r"\bdd\s+.*of=/dev/", r"\b(shutdown|reboot|halt|poweroff)\b",
    r"chmod\s+-R\s+777", r"(curl|wget)\b.*\|\s*(sh|bash)", r">\s*/dev/(sd|nvme|hd)",
    r":\(\)\s*\{", r"git\s+push\b.*--force", r"\bDROP\s+(TABLE|DATABASE)\b",
    r"\bkill(all)?\s+-9\s+-1\b", r"\b(useradd|userdel|passwd)\b",
]
_compiled = [re.compile(p, re.IGNORECASE) for p in DANGEROUS]

def dangerous_reason(command: str) -> str | None:
    for rx in _compiled:
        if rx.search(command):
            return f"matches dangerous-command policy: {rx.pattern}"
    return None

class PathTraversalError(ValueError):
    pass

def resolve_inside(root: str | Path, rel: str | Path) -> Path:
    root_p = Path(root).expanduser().resolve()
    target = (root_p / rel).resolve() if not Path(rel).is_absolute() else Path(rel).resolve()
    if target != root_p and root_p not in target.parents:
        raise PathTraversalError(f"path escapes workspace root: {rel}")
    return target

def classify_status(status: int | None, exc: Exception | None = None) -> str:
    """rate_limit | auth | outage | unknown"""
    if status == 429:
        return "rate_limit"
    if status in (401, 403):
        return "auth"
    if status is not None and status >= 500:
        return "outage"
    if exc is not None:
        name = type(exc).__name__.lower()
        if "timeout" in name or "connect" in name:
            return "outage"
    return "unknown"

# --- expanded failure classification + SSRF guard ---
import ipaddress, os
from urllib.parse import urlparse

def classify_error(status: int | None, exc: Exception | None = None, body: str = "") -> str:
    """quota|rate_limit|auth|model_unavailable|context_exceeded|timeout|server_error|outage|unknown"""
    text = (body or "").lower()
    if status == 429:
        return "quota" if any(k in text for k in ("quota", "insufficient", "billing", "exhausted")) else "rate_limit"
    if status in (401, 403):
        return "auth"
    if status == 404 and "model" in text:
        return "model_unavailable"
    if status in (400, 413, 422) and any(k in text for k in ("context", "too long", "max_tokens", "token limit")):
        return "context_exceeded"
    if status in (408, 504):
        return "timeout"
    if status is not None and status >= 500:
        return "server_error"
    if exc is not None:
        name = type(exc).__name__.lower()
        if "timeout" in name:
            return "timeout"
        if "connect" in name:
            return "outage"
    return "unknown"

LOCAL_PROVIDERS = {"ollama", "lm-studio"}

def validate_base_url(url: str | None, provider_id: str = "") -> str | None:
    """SSRF guard for user-supplied provider base URLs. Returns url or raises ValueError.
    Localhost is allowed only for local providers (Ollama/LM Studio) or when
    EASYDEV_ALLOW_PRIVATE_ENDPOINTS=1. Cloud metadata endpoints are always blocked."""
    if not url:
        return url
    if url.startswith("mock://"):
        return url
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https"):
        raise ValueError(f"base_url scheme must be http/https: {url}")
    host = (parsed.hostname or "").lower()
    if not host:
        raise ValueError(f"base_url has no host: {url}")
    if host in ("metadata.google.internal", "169.254.169.254", "fd00:ec2::254"):
        raise ValueError("base_url points at a cloud metadata endpoint (blocked)")
    allow_private = os.environ.get("EASYDEV_ALLOW_PRIVATE_ENDPOINTS") == "1"
    is_local_name = host in ("localhost",) or host.endswith(".local") or host.endswith(".internal")
    ip = None
    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        pass
    is_private = is_local_name or (ip is not None and (ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved))
    if is_private and not allow_private and provider_id not in LOCAL_PROVIDERS:
        raise ValueError(
            "base_url points at a private/local address; only Ollama/LM Studio may use localhost "
            "(set EASYDEV_ALLOW_PRIVATE_ENDPOINTS=1 for a trusted LAN endpoint)")
    return url
