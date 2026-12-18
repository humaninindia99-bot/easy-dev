"""GitHub / GitLab / Cloudflare operations via stored integration tokens.

Real calls to the official APIs; upstream errors are surfaced with their
status, never converted into fake success. Tokens are decrypted server-side
only and never returned or logged.

Base URLs are overridable for tests / self-hosted instances:
  EASYDEV_GITHUB_API      (default https://api.github.com)
  EASYDEV_GITLAB_API      (default https://gitlab.com/api/v4)
  EASYDEV_CLOUDFLARE_API  (default https://api.cloudflare.com/client/v4)
An integration's stored base_url is used when no env override is set
(GitLab/Cloudflare base_url may be a host; the API path is appended).

Tests may monkeypatch ``_client`` to inject an httpx.MockTransport.
"""
from __future__ import annotations

import os
import re
from typing import Any
from urllib.parse import quote

import httpx
from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel

from .crypto import decrypt
from .db import DB

router = APIRouter(tags=["integrations-ops"])

_NAME_RE = re.compile(r"^[A-Za-z0-9_.\-]+$")


def _client() -> httpx.AsyncClient:
    """Factory so tests can monkeypatch in a MockTransport client."""
    return httpx.AsyncClient(timeout=20)


def _db(request: Request) -> DB:
    db = getattr(request.app.state, "db", None)
    return db if db is not None else DB()


def _integration(request: Request, iid: str, kind: str) -> tuple[DB, dict, str]:
    db = _db(request)
    row = db.one("SELECT * FROM integrations WHERE id=?", (iid,))
    if not row:
        raise HTTPException(404, "integration not found")
    if row["kind"] != kind:
        raise HTTPException(422, f"integration is {row['kind']}, not {kind}")
    token = decrypt(row.get("token_enc"))
    if not token:
        raise HTTPException(409, "no usable token stored for this integration")
    return db, row, token


def _base(row: dict, env: str, default: str, suffix: str = "") -> str:
    override = os.environ.get(env, "").strip()
    if override:
        return override.rstrip("/")
    stored = (row.get("base_url") or "").strip().rstrip("/")
    if stored:
        if suffix and not stored.endswith(suffix):
            stored += suffix
        return stored
    return default


async def _call(method: str, url: str, headers: dict, *,
                json_body: Any = None, params: dict | None = None) -> Any:
    try:
        async with _client() as client:
            resp = await client.request(method, url, headers=headers,
                                        json=json_body, params=params)
    except httpx.HTTPError as e:
        raise HTTPException(502, {"error": f"upstream connection failed: {e}"}) from e
    if resp.status_code >= 400:
        detail: Any
        try:
            detail = resp.json()
        except Exception:
            detail = resp.text[:500]
        raise HTTPException(resp.status_code,
                            {"error": "upstream API error", "upstream": detail})
    if resp.status_code == 204 or not resp.content:
        return {"ok": True, "status": resp.status_code}
    try:
        return resp.json()
    except Exception:
        return {"ok": True, "status": resp.status_code, "body": resp.text[:2000]}


def _audit(db: DB, kind: str, iid: str, operation: str, **extra: Any) -> None:
    try:
        db.event("IntegrationOperation",
                 payload={"kind": kind, "integration_id": iid,
                          "operation": operation, **extra})
    except Exception:
        pass  # audit must never break the operation itself


def _check_name(value: str, what: str) -> str:
    if not _NAME_RE.match(value or ""):
        raise HTTPException(422, f"invalid {what}: {value!r}")
    return value


# ------------------------------------------------------------------ GitHub --
def _gh(request: Request, iid: str) -> tuple[DB, str, dict]:
    db, row, token = _integration(request, iid, "github")
    base = _base(row, "EASYDEV_GITHUB_API", "https://api.github.com")
    headers = {"Authorization": f"Bearer {token}",
               "Accept": "application/vnd.github+json",
               "X-GitHub-Api-Version": "2022-11-28"}
    return db, base, headers


class PullIn(BaseModel):
    title: str
    head: str
    base: str = "main"
    body: str = ""


class IssueIn(BaseModel):
    title: str
    body: str = ""
    labels: list[str] = []


@router.get("/api/integrations/{iid}/github/repos")
async def gh_repos(request: Request, iid: str, per_page: int = 100):
    _db_, base, headers = _gh(request, iid)
    return await _call("GET", f"{base}/user/repos", headers,
                       params={"per_page": min(per_page, 100), "sort": "updated"})


def _repo_path(owner: str, repo: str) -> str:
    return f"{_check_name(owner, 'owner')}/{_check_name(repo, 'repo')}"


@router.get("/api/integrations/{iid}/github/repos/{owner}/{repo}/branches")
async def gh_branches(request: Request, iid: str, owner: str, repo: str):
    _db_, base, headers = _gh(request, iid)
    return await _call("GET", f"{base}/repos/{_repo_path(owner, repo)}/branches",
                       headers, params={"per_page": 100})


@router.get("/api/integrations/{iid}/github/repos/{owner}/{repo}/pulls")
async def gh_pulls(request: Request, iid: str, owner: str, repo: str, state: str = "open"):
    _db_, base, headers = _gh(request, iid)
    return await _call("GET", f"{base}/repos/{_repo_path(owner, repo)}/pulls",
                       headers, params={"state": state, "per_page": 100})


@router.post("/api/integrations/{iid}/github/repos/{owner}/{repo}/pulls", status_code=201)
async def gh_create_pull(request: Request, iid: str, owner: str, repo: str, body: PullIn):
    db, base, headers = _gh(request, iid)
    result = await _call("POST", f"{base}/repos/{_repo_path(owner, repo)}/pulls",
                         headers, json_body=body.model_dump())
    _audit(db, "github", iid, "create_pull_request", repo=f"{owner}/{repo}")
    return result


@router.get("/api/integrations/{iid}/github/repos/{owner}/{repo}/issues")
async def gh_issues(request: Request, iid: str, owner: str, repo: str, state: str = "open"):
    _db_, base, headers = _gh(request, iid)
    return await _call("GET", f"{base}/repos/{_repo_path(owner, repo)}/issues",
                       headers, params={"state": state, "per_page": 100})


@router.post("/api/integrations/{iid}/github/repos/{owner}/{repo}/issues", status_code=201)
async def gh_create_issue(request: Request, iid: str, owner: str, repo: str, body: IssueIn):
    db, base, headers = _gh(request, iid)
    payload: dict[str, Any] = {"title": body.title, "body": body.body}
    if body.labels:
        payload["labels"] = body.labels
    result = await _call("POST", f"{base}/repos/{_repo_path(owner, repo)}/issues",
                         headers, json_body=payload)
    _audit(db, "github", iid, "create_issue", repo=f"{owner}/{repo}")
    return result


@router.get("/api/integrations/{iid}/github/repos/{owner}/{repo}/commits")
async def gh_commits(request: Request, iid: str, owner: str, repo: str, per_page: int = 30):
    _db_, base, headers = _gh(request, iid)
    return await _call("GET", f"{base}/repos/{_repo_path(owner, repo)}/commits",
                       headers, params={"per_page": min(per_page, 100)})


@router.get("/api/integrations/{iid}/github/actions")
async def gh_actions(request: Request, iid: str, owner: str = "", repo: str = "",
                     per_page: int = 30):
    if not owner or not repo:
        raise HTTPException(422, "owner and repo query parameters are required")
    _db_, base, headers = _gh(request, iid)
    return await _call(
        "GET", f"{base}/repos/{_repo_path(owner, repo)}/actions/runs",
        headers, params={"per_page": min(per_page, 100)})


@router.get("/api/integrations/{iid}/github/repos/{owner}/{repo}/actions")
async def gh_repo_actions(request: Request, iid: str, owner: str, repo: str,
                          per_page: int = 30):
    _db_, base, headers = _gh(request, iid)
    return await _call(
        "GET", f"{base}/repos/{_repo_path(owner, repo)}/actions/runs",
        headers, params={"per_page": min(per_page, 100)})


# ------------------------------------------------------------------ GitLab --
def _gl(request: Request, iid: str) -> tuple[DB, str, dict]:
    db, row, token = _integration(request, iid, "gitlab")
    base = _base(row, "EASYDEV_GITLAB_API", "https://gitlab.com/api/v4", "/api/v4")
    return db, base, {"PRIVATE-TOKEN": token}


def _pid(project_id: str) -> str:
    return quote(project_id, safe="")


class MergeRequestIn(BaseModel):
    source_branch: str
    target_branch: str = "main"
    title: str
    description: str = ""


@router.get("/api/integrations/{iid}/gitlab/projects")
async def gl_projects(request: Request, iid: str, per_page: int = 100):
    _db_, base, headers = _gl(request, iid)
    return await _call("GET", f"{base}/projects", headers,
                       params={"membership": "true", "per_page": min(per_page, 100),
                               "order_by": "last_activity_at"})


@router.get("/api/integrations/{iid}/gitlab/projects/{project_id}/merge_requests")
async def gl_merge_requests(request: Request, iid: str, project_id: str, state: str = "opened"):
    _db_, base, headers = _gl(request, iid)
    return await _call("GET", f"{base}/projects/{_pid(project_id)}/merge_requests",
                       headers, params={"state": state, "per_page": 100})


@router.post("/api/integrations/{iid}/gitlab/projects/{project_id}/merge_requests",
             status_code=201)
async def gl_create_merge_request(request: Request, iid: str, project_id: str,
                                  body: MergeRequestIn):
    db, base, headers = _gl(request, iid)
    result = await _call("POST", f"{base}/projects/{_pid(project_id)}/merge_requests",
                         headers, json_body=body.model_dump())
    _audit(db, "gitlab", iid, "create_merge_request", project_id=project_id)
    return result


@router.get("/api/integrations/{iid}/gitlab/projects/{project_id}/pipelines")
async def gl_pipelines(request: Request, iid: str, project_id: str):
    _db_, base, headers = _gl(request, iid)
    return await _call("GET", f"{base}/projects/{_pid(project_id)}/pipelines",
                       headers, params={"per_page": 50})


@router.get("/api/integrations/{iid}/gitlab/projects/{project_id}/branches")
async def gl_branches(request: Request, iid: str, project_id: str):
    _db_, base, headers = _gl(request, iid)
    return await _call("GET",
                       f"{base}/projects/{_pid(project_id)}/repository/branches",
                       headers, params={"per_page": 100})


# -------------------------------------------------------------- Cloudflare --
def _cf(request: Request, iid: str) -> tuple[DB, dict, str, dict]:
    db, row, token = _integration(request, iid, "cloudflare")
    base = _base(row, "EASYDEV_CLOUDFLARE_API",
                 "https://api.cloudflare.com/client/v4", "/client/v4")
    return db, row, base, {"Authorization": f"Bearer {token}"}


def _cf_account(row: dict, account_id: str = "") -> str:
    aid = account_id or (row.get("external_account_id") or "")
    if not aid:
        raise HTTPException(
            422, "account_id query parameter or stored external_account_id is required")
    return _check_name(aid, "account_id")


class DnsRecordIn(BaseModel):
    type: str
    name: str
    content: str
    ttl: int = 1  # 1 = automatic
    proxied: bool = False


@router.get("/api/integrations/{iid}/cloudflare/accounts")
async def cf_accounts(request: Request, iid: str):
    _db_, _row, base, headers = _cf(request, iid)
    return await _call("GET", f"{base}/accounts", headers, params={"per_page": 50})


@router.get("/api/integrations/{iid}/cloudflare/zones")
async def cf_zones(request: Request, iid: str, account_id: str = ""):
    _db_, row, base, headers = _cf(request, iid)
    params: dict[str, Any] = {"per_page": 50}
    aid = account_id or (row.get("external_account_id") or "")
    if aid:
        params["account.id"] = aid
    return await _call("GET", f"{base}/zones", headers, params=params)


@router.get("/api/integrations/{iid}/cloudflare/zones/{zone_id}/dns_records")
async def cf_dns_list(request: Request, iid: str, zone_id: str):
    _db_, _row, base, headers = _cf(request, iid)
    return await _call("GET", f"{base}/zones/{_check_name(zone_id, 'zone_id')}/dns_records",
                       headers, params={"per_page": 100})


@router.post("/api/integrations/{iid}/cloudflare/zones/{zone_id}/dns_records",
             status_code=201)
async def cf_dns_create(request: Request, iid: str, zone_id: str, body: DnsRecordIn):
    db, _row, base, headers = _cf(request, iid)
    result = await _call(
        "POST", f"{base}/zones/{_check_name(zone_id, 'zone_id')}/dns_records",
        headers, json_body=body.model_dump())
    _audit(db, "cloudflare", iid, "create_dns_record", zone_id=zone_id,
           record_type=body.type, name=body.name)
    return result


@router.delete("/api/integrations/{iid}/cloudflare/zones/{zone_id}/dns_records/{record_id}")
async def cf_dns_delete(request: Request, iid: str, zone_id: str, record_id: str,
                        approved: bool = False):
    db, _row, base, headers = _cf(request, iid)
    if not approved:
        _audit(db, "cloudflare", iid, "delete_dns_record_requires_approval",
               zone_id=zone_id, record_id=record_id)
        raise HTTPException(403, {"error": "deleting a DNS record requires explicit approval",
                                  "requires_approval": True})
    result = await _call(
        "DELETE",
        f"{base}/zones/{_check_name(zone_id, 'zone_id')}/dns_records/"
        f"{_check_name(record_id, 'record_id')}",
        headers)
    _audit(db, "cloudflare", iid, "delete_dns_record",
           zone_id=zone_id, record_id=record_id)
    return result


@router.get("/api/integrations/{iid}/cloudflare/workers")
async def cf_workers(request: Request, iid: str, account_id: str = ""):
    _db_, row, base, headers = _cf(request, iid)
    aid = _cf_account(row, account_id)
    return await _call("GET", f"{base}/accounts/{aid}/workers/scripts", headers)


@router.get("/api/integrations/{iid}/cloudflare/pages")
async def cf_pages(request: Request, iid: str, account_id: str = ""):
    _db_, row, base, headers = _cf(request, iid)
    aid = _cf_account(row, account_id)
    return await _call("GET", f"{base}/accounts/{aid}/pages/projects", headers)
