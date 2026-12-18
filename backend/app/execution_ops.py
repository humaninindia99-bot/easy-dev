"""Terminal sessions and SSH remote browsing.

Terminal: real shell subprocesses with a pollable output buffer. Input lines
pass the dangerous-command policy (explicit approval required) and are
audited in the events table. Sessions run in their own process group so
DELETE kills the whole tree; no unrestricted host access is granted beyond
the backend user's own privileges, and cwd is confined to
EASYDEV_WORKSPACE_ROOT when that env is set.

SSH ls: paramiko SFTP directory listing, fail-closed host-key policy
(system known_hosts + RejectPolicy, same as ssh_exec), allowed_paths
enforced before connecting. Credentials are decrypted server-side only.
"""
from __future__ import annotations

import io
import json
import os
import posixpath
import shutil
import signal
import stat as stat_mod
import subprocess
import threading
from pathlib import Path

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel

from .crypto import decrypt
from .db import DB, new_id, now
from .policy import PathTraversalError, dangerous_reason, resolve_inside

router = APIRouter(tags=["execution-ops"])

_MAX_BUFFER = 200_000  # chars kept per session
_sessions: dict[str, "TerminalSession"] = {}
_lock = threading.Lock()


def _db(request: Request) -> DB:
    db = getattr(request.app.state, "db", None)
    return db if db is not None else DB()


def _audit(db: DB, type_: str, payload: dict) -> None:
    try:
        db.event(type_, payload=payload)
    except Exception:
        pass


class TerminalSession:
    def __init__(self, cwd: str, shell: str):
        self.id = new_id("term")
        self.cwd = cwd
        self.created_at = now()
        self._buf: list[str] = []
        self._buf_len = 0
        self._offset_base = 0  # chars dropped from the front
        self._cond = threading.Condition()
        self.proc = subprocess.Popen(
            [shell], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, cwd=cwd, bufsize=0,
            start_new_session=True,
            env={**os.environ, "TERM": "dumb", "PS1": "easydev$ "})
        self._reader = threading.Thread(target=self._read_loop, daemon=True)
        self._reader.start()

    def _read_loop(self) -> None:
        assert self.proc.stdout is not None
        try:
            while True:
                # os.read returns whatever is available; buffered .read(n)
                # would block until n bytes or EOF on a pipe.
                raw = os.read(self.proc.stdout.fileno(), 4096)
                if not raw:
                    break
                chunk = raw.decode(errors="replace")
                with self._cond:
                    self._buf.append(chunk)
                    self._buf_len += len(chunk)
                    while self._buf_len > _MAX_BUFFER and len(self._buf) > 1:
                        dropped = self._buf.pop(0)
                        self._buf_len -= len(dropped)
                        self._offset_base += len(dropped)
                    self._cond.notify_all()
        except Exception:
            pass
        with self._cond:
            self._cond.notify_all()

    @property
    def status(self) -> str:
        return "running" if self.proc.poll() is None else "exited"

    def output_since(self, offset: int) -> tuple[str, int]:
        with self._cond:
            text = "".join(self._buf)
            start = max(0, offset - self._offset_base)
            return text[start:], self._offset_base + len(text)

    def write(self, data: str) -> None:
        if self.proc.poll() is not None or self.proc.stdin is None:
            raise HTTPException(409, "terminal session has exited")
        self.proc.stdin.write(data.encode())
        self.proc.stdin.flush()

    def kill(self) -> None:
        if self.proc.poll() is not None:
            return
        try:
            os.killpg(os.getpgid(self.proc.pid), signal.SIGTERM)
        except Exception:
            self.proc.terminate()
        try:
            self.proc.wait(timeout=3)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(os.getpgid(self.proc.pid), signal.SIGKILL)
            except Exception:
                self.proc.kill()
            self.proc.wait(timeout=3)

    def public(self) -> dict:
        return {"id": self.id, "cwd": self.cwd, "pid": self.proc.pid,
                "status": self.status, "exit_code": self.proc.poll(),
                "created_at": self.created_at}


class TerminalIn(BaseModel):
    cwd: str | None = None
    shell: str | None = None


class TerminalInputIn(BaseModel):
    data: str
    approved: bool = False


def _session(tid: str) -> TerminalSession:
    with _lock:
        session = _sessions.get(tid)
    if not session:
        raise HTTPException(404, "terminal session not found")
    return session


@router.post("/api/terminals", status_code=201)
def create_terminal(request: Request, body: TerminalIn):
    root = os.environ.get("EASYDEV_WORKSPACE_ROOT") or str(Path.cwd())
    try:
        cwd = resolve_inside(root, body.cwd) if body.cwd else Path(root).resolve()
    except PathTraversalError as e:
        raise HTTPException(403, str(e)) from e
    if not cwd.is_dir():
        raise HTTPException(404, f"cwd not found: {cwd}")
    shell = body.shell or shutil.which("bash") or shutil.which("sh")
    if not shell or not Path(shell).is_file():
        raise HTTPException(422, f"shell not found: {shell}")
    session = TerminalSession(str(cwd), shell)
    with _lock:
        _sessions[session.id] = session
    _audit(_db(request), "TerminalStarted",
           {"terminal_id": session.id, "cwd": str(cwd)})
    return session.public()


@router.get("/api/terminals")
def list_terminals():
    with _lock:
        return [s.public() for s in _sessions.values()]


@router.get("/api/terminals/{tid}/output")
def terminal_output(tid: str, since: int = 0):
    session = _session(tid)
    text, next_offset = session.output_since(max(0, since))
    return {"id": tid, "output": text, "next_offset": next_offset,
            "status": session.status, "exit_code": session.proc.poll()}


@router.post("/api/terminals/{tid}/input")
def terminal_input(request: Request, tid: str, body: TerminalInputIn):
    session = _session(tid)
    for line in body.data.splitlines():
        reason = dangerous_reason(line)
        if reason and not body.approved:
            _audit(_db(request), "ApprovalRequested",
                   {"terminal_id": tid, "command": line, "reason": reason})
            raise HTTPException(403, {
                "error": "dangerous command requires explicit approval",
                "reason": reason, "requires_approval": True})
    data = body.data if body.data.endswith("\n") else body.data + "\n"
    session.write(data)
    _audit(_db(request), "CommandExecuted",
           {"terminal_id": tid, "command": body.data.strip()[:500],
            "approved": body.approved})
    return {"id": tid, "status": session.status}


@router.delete("/api/terminals/{tid}")
def delete_terminal(request: Request, tid: str):
    session = _session(tid)
    session.kill()
    with _lock:
        _sessions.pop(tid, None)
    _audit(_db(request), "TerminalStopped", {"terminal_id": tid})
    return {"id": tid, "status": "stopped", "exit_code": session.proc.poll()}


# ---------------------------------------------------------------- SSH ls --
class SshLsIn(BaseModel):
    path: str | None = None


def _ssh_path_allowed(path: str, allowed_paths: list[str]) -> str:
    """Normalize and enforce allowed_paths. Raises HTTPException(403)."""
    normalized = posixpath.normpath(path)
    if not allowed_paths:
        return normalized
    for allowed in allowed_paths:
        base = posixpath.normpath(allowed)
        if normalized == base or normalized.startswith(base.rstrip("/") + "/"):
            return normalized
    raise HTTPException(403, {
        "error": f"path {normalized} is outside allowed_paths {allowed_paths}",
        "requires_approval": True})


def _sftp_list(server: dict, credentials: dict, path: str) -> list[dict]:
    """Real SFTP listing via paramiko; fail closed on unknown host keys."""
    try:
        import paramiko
    except ImportError as e:
        raise RuntimeError(
            "paramiko is not installed on the backend; SSH browsing unavailable") from e
    client = paramiko.SSHClient()
    client.load_system_host_keys()
    client.set_missing_host_key_policy(paramiko.RejectPolicy())
    kwargs: dict = {"hostname": server["host"], "port": int(server["port"]),
                    "username": server["username"], "timeout": 15,
                    "banner_timeout": 15, "auth_timeout": 15,
                    "look_for_keys": False, "allow_agent": False}
    if credentials.get("private_key"):
        pkey = None
        for cls in (paramiko.Ed25519Key, paramiko.ECDSAKey, paramiko.RSAKey):
            try:
                pkey = cls.from_private_key(io.StringIO(credentials["private_key"]))
                break
            except Exception:
                continue
        if pkey is None:
            raise RuntimeError("stored SSH private key could not be parsed")
        kwargs["pkey"] = pkey
    if credentials.get("password"):
        kwargs["password"] = credentials["password"]
    try:
        client.connect(**kwargs)
        sftp = client.open_sftp()
        try:
            attrs = sftp.listdir_attr(path)
        finally:
            sftp.close()
    finally:
        client.close()
    entries = []
    for attr in attrs:
        mode = attr.st_mode or 0
        entries.append({
            "name": attr.filename,
            "type": "dir" if stat_mod.S_ISDIR(mode) else "file",
            "size": attr.st_size,
            "modified_at": attr.st_mtime,
        })
    return sorted(entries, key=lambda e: (e["type"] != "dir", e["name"].lower()))


@router.post("/api/ssh-servers/{sid}/ls")
def ssh_ls(request: Request, sid: str, body: SshLsIn):
    db = _db(request)
    row = db.one("SELECT * FROM ssh_servers WHERE id=?", (sid,))
    if not row:
        raise HTTPException(404, "ssh server not found")
    allowed_paths = json.loads(row["allowed_paths"] or "[]")
    path = body.path or (allowed_paths[0] if allowed_paths else ".")
    # Policy is enforced before any network connection is attempted.
    path = _ssh_path_allowed(path, allowed_paths)
    secret = decrypt(row.get("secret_enc"))
    credentials = json.loads(secret) if secret else {}
    try:
        entries = _sftp_list(row, credentials, path)
    except HTTPException:
        raise
    except Exception as e:
        _audit(db, "SshBrowseFailed",
               {"ssh_server_id": sid, "path": path, "error": str(e)})
        raise HTTPException(502, f"SSH browse failed: {e}") from e
    _audit(db, "SshBrowsed", {"ssh_server_id": sid, "path": path,
                              "entries": len(entries)})
    return {"path": path, "entries": entries}
