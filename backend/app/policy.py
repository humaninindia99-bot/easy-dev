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
