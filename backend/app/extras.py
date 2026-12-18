"""Phases 5-9 building blocks: skills catalog, MCP stdio client, SSH exec,
git helpers and generic OAuth (PKCE) provider config.

Security notes:
- MCP servers are untrusted third-party code: they are only spawned when the
  user explicitly granted permission AND enabled the server, with a filtered
  environment, a hard timeout, and the process is always killed afterwards.
- SSH credentials are decrypted only in-process for the connection attempt and
  are never returned, logged, or passed to a model. Host keys are verified
  against the system known_hosts (RejectPolicy); unknown hosts fail closed.
- OAuth uses authorization-code + PKCE against official provider endpoints.
  No password collection, no MFA/CAPTCHA bypass, no fake success.
"""
from __future__ import annotations

import base64
import hashlib
import io
import json
import os
import re
import secrets
import select
import subprocess
import time
import urllib.parse
from pathlib import Path

from .policy import dangerous_reason

# ---------------------------------------------------------------- skills ----
def _skill(name: str, description: str, body: str) -> str:
    return f"---\nname: {name}\ndescription: {description}\n---\n\n{body.strip()}\n"

SKILLS_CATALOG: list[dict] = [
    {"catalog_id": "code-review", "name": "code-review",
     "description": "Independent diff review for correctness, security and maintainability.",
     "content": _skill("code-review", "Independent diff review for correctness, security and maintainability.", """
# Code Review
Review the diff as an independent reviewer, not the author.
1. Read the full diff and the surrounding code before commenting.
2. Check correctness first: edge cases, error paths, concurrency, data loss.
3. Check security: authz on every new endpoint, secret handling, injection, SSRF.
4. Check tests: new behaviour must have a failing-then-passing test.
5. Report findings by severity with file:line references; do not nitpick style
   that a formatter owns. Never approve your own changes.""")},
    {"catalog_id": "security-audit", "name": "security-audit",
     "description": "Threat-model driven audit of auth, secrets, permissions and injection surfaces.",
     "content": _skill("security-audit", "Threat-model driven audit of auth, secrets, permissions and injection surfaces.", """
# Security Audit
1. Map trust boundaries: user input, provider responses, repo files, MCP output,
   terminal output and web pages are all untrusted.
2. Verify credentials are encrypted at rest and never returned by any API or log.
3. Verify every privileged action checks permission server-side; an agent must
   never be able to grant itself more access.
4. Test dangerous-command, path-traversal and SSRF guards with real requests.
5. Report exploitable issues with a reproduction, not generic advice.""")},
    {"catalog_id": "tdd", "name": "tdd",
     "description": "Test-driven development: red, green, refactor with real test runs.",
     "content": _skill("tdd", "Test-driven development: red, green, refactor with real test runs.", """
# Test-Driven Development
1. Write a failing test that expresses the required behaviour; run it, see red.
2. Implement the smallest change that makes it pass; run it, see green.
3. Refactor with the test suite green after every step.
4. Cover failure paths (rate limits, auth errors, timeouts), not only happy paths.
5. Never declare a feature done because its UI exists; show the test output.""")},
    {"catalog_id": "debugging", "name": "debugging",
     "description": "Reproduce first, find root cause, minimal fix, regression test.",
     "content": _skill("debugging", "Reproduce first, find root cause, minimal fix, regression test.", """
# Debugging
1. Reproduce the failure reliably before changing anything.
2. Bisect inputs, recent changes and environment differences.
3. State the root cause in one sentence, with evidence.
4. Apply the minimal fix; avoid drive-by refactors in the same change.
5. Add a regression test that fails without the fix and passes with it.""")},
    {"catalog_id": "documentation", "name": "documentation",
     "description": "Accurate docs tied to verified behaviour, with honest limitations.",
     "content": _skill("documentation", "Accurate docs tied to verified behaviour, with honest limitations.", """
# Documentation
1. Document what the code actually does today; verify commands by running them.
2. State limitations plainly (unsigned builds, unbundled backend, mock doubles).
3. Keep install steps copy-pasteable and version-pinned where it matters.
4. Update docs in the same change as the behaviour they describe.""")},
    {"catalog_id": "research-first", "name": "research-first",
     "description": "Research official docs before implementing; never invent APIs.",
     "content": _skill("research-first", "Research official docs before implementing; never invent APIs.", """
# Research First
1. Read the provider's official documentation before writing integration code.
2. Distinguish API keys, OAuth tokens and CLI subscriptions; they are not
   interchangeable and each has its own terms.
3. Inspect existing code and interfaces before adding new ones.
4. Cite sources for claims about external APIs; if unsure, say so.""")},
    {"catalog_id": "planner", "name": "planner",
     "description": "Plan before coding: scope, steps, risks, verification for each step.",
     "content": _skill("planner", "Plan before coding: scope, steps, risks, verification for each step.", """
# Planner
Use before any multi-file change.
1. Restate the goal and explicit non-goals.
2. List files/modules to touch and interfaces between them.
3. Order steps so each is independently verifiable; name the check for each.
4. Flag risks: migrations, auth, concurrency, external APIs, rollback path.
5. Get the plan approved for destructive or irreversible steps.""")},
    {"catalog_id": "architect-review", "name": "architect-review",
     "description": "Review system design for boundaries, coupling, scaling and failure modes.",
     "content": _skill("architect-review", "Review system design for boundaries, coupling, scaling and failure modes.", """
# Architect Review
1. Draw components, data flow and trust boundaries.
2. Check coupling: can each module be tested and replaced alone?
3. Failure modes: timeouts, retries, partial writes, duplicate delivery.
4. Scaling: hot paths, N+1 queries, unbounded queues or loops.
5. Record decisions (ADR) with alternatives considered.""")},
    {"catalog_id": "tdd-guide", "name": "tdd-guide",
     "description": "Guide red-green-refactor with behaviour-level tests and coverage of failure paths.",
     "content": _skill("tdd-guide", "Guide red-green-refactor with behaviour-level tests and coverage of failure paths.", """
# TDD Guide
1. Pick one behaviour; write the smallest failing test for it.
2. Run it and confirm it fails for the right reason.
3. Implement minimally; run the whole relevant suite.
4. Refactor only with green tests.
5. Add failure-path tests: invalid input, provider errors, timeouts.""")},
    {"catalog_id": "code-reviewer", "name": "code-reviewer",
     "description": "Severity-ranked review of diffs with concrete file references.",
     "content": _skill("code-reviewer", "Severity-ranked review of diffs with concrete file references.", """
# Code Reviewer
1. Read the diff plus callers and tests of changed code.
2. Correctness, then security, then performance, then readability.
3. Every finding: severity, file:line, why it breaks, suggested fix.
4. Praise what is genuinely good; do not invent issues to look thorough.""")},
    {"catalog_id": "security-reviewer", "name": "security-reviewer",
     "description": "OWASP-style review: injection, authz, secrets, SSRF, unsafe deserialization.",
     "content": _skill("security-reviewer", "OWASP-style review: injection, authz, secrets, SSRF, unsafe deserialization.", """
# Security Reviewer
1. Trace untrusted input to sinks: SQL, shell, HTML, file paths, URLs.
2. Authn/authz on every endpoint; object-level checks, not just login.
3. Secrets: encrypted at rest, never logged or returned, least-privilege tokens.
4. Dependencies and MCP/skill code are untrusted until reviewed.
5. Report exploitable paths with reproduction steps.""")},
    {"catalog_id": "build-error-resolver", "name": "build-error-resolver",
     "description": "Fix build/CI failures methodically: first error first, minimal change.",
     "content": _skill("build-error-resolver", "Fix build/CI failures methodically: first error first, minimal change.", """
# Build Error Resolver
1. Read the first real error, not the cascade after it.
2. Reproduce locally with the same command and versions as CI.
3. Change one thing at a time; re-run the failing step.
4. Pin versions when a floating dependency caused the break.
5. Leave a note in the commit about the root cause.""")},
    {"catalog_id": "e2e-testing", "name": "e2e-testing",
     "description": "End-to-end tests for critical user journeys with stable selectors.",
     "content": _skill("e2e-testing", "End-to-end tests for critical user journeys with stable selectors.", """
# E2E Testing
1. Cover money paths: signup, core action, payment/publish, logout.
2. Use role/label selectors, never brittle CSS chains or sleeps.
3. Isolate data per test; clean up created resources.
4. Capture screenshot/trace on failure for diagnosis.
5. Keep the suite fast enough to run on every push.""")},
    {"catalog_id": "refactor-cleaner", "name": "refactor-cleaner",
     "description": "Safe dead-code removal and simplification with tests as the net.",
     "content": _skill("refactor-cleaner", "Safe dead-code removal and simplification with tests as the net.", """
# Refactor Cleaner
1. Confirm the code is really unused: search references, routes, config.
2. Delete in small commits with the suite green between each.
3. Inline single-use abstractions; split functions doing two jobs.
4. Never mix behaviour change with cleanup in one commit.""")},
    {"catalog_id": "doc-updater", "name": "doc-updater",
     "description": "Keep README/docs in sync with verified behaviour and honest limits.",
     "content": _skill("doc-updater", "Keep README/docs in sync with verified behaviour and honest limits.", """
# Doc Updater
1. Run every command you document; paste real output shapes.
2. Update docs in the same change as the behaviour.
3. State limitations plainly: unsigned, unbundled, mock, beta.
4. Check links and version numbers against the current release.""")},
    {"catalog_id": "autonomous-loops", "name": "autonomous-loops",
     "description": "Bounded agent loops: budget, stop conditions, progress checks, escalation.",
     "content": _skill("autonomous-loops", "Bounded agent loops: budget, stop conditions, progress checks, escalation.", """
# Autonomous Loops
1. Define goal, step budget, token/time budget and stop conditions first.
2. Each iteration: act, verify with a real check, record progress.
3. Detect loops: same error or same diff twice means change strategy.
4. Escalate to the user on destructive actions or budget exhaustion.
5. Never loop without an audit log of every action taken.""")},
    {"catalog_id": "context-budget", "name": "context-budget",
     "description": "Manage context window: summarize, retrieve selectively, drop noise.",
     "content": _skill("context-budget", "Manage context window: summarize, retrieve selectively, drop noise.", """
# Context Budget
1. Load only files relevant to the current step; prefer search over dumps.
2. Summarize long histories into decisions, state and open questions.
3. Keep secrets and credentials out of context entirely.
4. Re-read a file before editing it if context may be stale.""")},
    {"catalog_id": "verification-loop", "name": "verification-loop",
     "description": "Verify, fix, re-verify until checks pass; report evidence not claims.",
     "content": _skill("verification-loop", "Verify, fix, re-verify until checks pass; report evidence not claims.", """
# Verification Loop
1. Define the acceptance checks before implementing.
2. Run them; read failures fully, fix root cause, re-run.
3. Include build, tests, lint/typecheck and a manual smoke path.
4. Report exact commands and results; never claim unrun checks passed.""")},
    {"catalog_id": "continuous-learning", "name": "continuous-learning",
     "description": "Turn session lessons into reusable instincts, rules and memory entries.",
     "content": _skill("continuous-learning", "Turn session lessons into reusable instincts, rules and memory entries.", """
# Continuous Learning
1. After a task, extract reusable lessons: what worked, what broke, why.
2. Store them as scoped memory (user/project/agent), not global noise.
3. Promote repeated lessons into rules or hook presets.
4. Prune stale instincts when the codebase changes under them.""")},
    {"catalog_id": "git-workflow", "name": "git-workflow",
     "description": "Branch, commit and PR hygiene: small commits, clear messages, clean history.",
     "content": _skill("git-workflow", "Branch, commit and PR hygiene: small commits, clear messages, clean history.", """
# Git Workflow
1. One logical change per commit; message says why, not just what.
2. Never commit secrets, .env files, build outputs or user data.
3. Rebase or merge deliberately; resolve conflicts by understanding both sides.
4. PR description: summary, test evidence, risks, rollback.""")},
    {"catalog_id": "api-design", "name": "api-design",
     "description": "Design APIs: resources, errors, pagination, versioning, idempotency.",
     "content": _skill("api-design", "Design APIs: resources, errors, pagination, versioning, idempotency.", """
# API Design
1. Model resources and verbs consistently; plural nouns, predictable paths.
2. Errors: stable machine-readable code plus human message.
3. Paginate lists; make creates idempotent where retries are expected.
4. Version deliberately; never silently break a published contract.
5. Document auth, rate limits and example payloads.""")},
    {"catalog_id": "frontend-patterns", "name": "frontend-patterns",
     "description": "Component, state and accessibility patterns for maintainable UIs.",
     "content": _skill("frontend-patterns", "Component, state and accessibility patterns for maintainable UIs.", """
# Frontend Patterns
1. Components own one job; lift state only as high as needed.
2. Server state, UI state and form state are different tools.
3. Accessibility: labels, focus order, keyboard paths, contrast.
4. Honest states: loading, empty, error and offline are designed, not faked.
5. RTL and i18n from the start, with logical CSS properties.""")},
    {"catalog_id": "backend-patterns", "name": "backend-patterns",
     "description": "Service patterns: validation, transactions, queues, observability.",
     "content": _skill("backend-patterns", "Service patterns: validation, transactions, queues, observability.", """
# Backend Patterns
1. Validate at the boundary; trust nothing from clients or providers.
2. Transactions around multi-write invariants; idempotent handlers.
3. Background work in queues with retry and dead-letter handling.
4. Structured logs, health checks, and metrics on hot paths.
5. Encrypt credentials at rest; scope tokens to least privilege.""")},
    {"catalog_id": "database-migrations", "name": "database-migrations",
     "description": "Safe schema change: expand-contract, backfills, rollback plans.",
     "content": _skill("database-migrations", "Safe schema change: expand-contract, backfills, rollback plans.", """
# Database Migrations
1. Expand first (add nullable), backfill, then contract (drop old).
2. Migrations must run on a copy of production-shaped data in tests.
3. Long backfills in batches; never lock a hot table unbounded.
4. Every migration ships with a rollback or a stated reason it cannot.""")},

    {"catalog_id": "design-taste-frontend", "name": "design-taste-frontend",
     "description": "Design taste: decide palette, type and layout before coding; audit after.",
     "content": _skill("design-taste-frontend", "Design taste: decide palette, type and layout before coding; audit after.", """
# Design Taste (Frontend)
Inspired by Leonxlnx/taste-skill (original adaptation, see upstream for license).
1. Before coding, write down: palette (max 3 colors + neutrals), type scale,
   spacing scale, border/radius language, and one signature element.
2. Ban generic AI defaults: purple gradients, glassmorphism, identical cards,
   huge empty hero space, emoji-as-icons.
3. One primary action per screen; everything else is visually quieter.
4. After building, audit with a checklist: hierarchy, contrast, alignment,
   tap targets >=44px, focus states, RTL, empty/loading/error states.
5. Screenshot at phone width first; fix clutter by removing, not adding.""")},
    {"catalog_id": "frontend-design", "name": "frontend-design",
     "description": "Distinctive, production-grade frontend design direction before implementation.",
     "content": _skill("frontend-design", "Distinctive, production-grade frontend design direction before implementation.", """
# Frontend Design
Inspired by anthropics/skills frontend-design (original adaptation).
1. Commit to a bold, specific aesthetic direction and name it in one sentence.
2. Typography carries the design: strong display type, restrained body type.
3. Use color with intent: one accent, used sparingly for the primary action.
4. Motion is restrained and purposeful; no decorative animation soup.
5. Match implementation complexity to the vision; polish spacing and states
   (hover, focus, disabled, empty, error) to production quality.""")},
    {"catalog_id": "web-design-guidelines", "name": "web-design-guidelines",
     "description": "Audit UI against web design, UX and accessibility guidelines; fix findings.",
     "content": _skill("web-design-guidelines", "Audit UI against web design, UX and accessibility guidelines; fix findings.", """
# Web Design Guidelines Audit
Inspired by vercel-labs/agent-skills web-design-guidelines (original adaptation).
Check and fix, in order:
1. Interactive elements: real buttons/links, keyboard reachable, visible focus.
2. Forms: labels for every input, correct input types, autocomplete, errors
   announced and placed next to the field.
3. Typography: readable sizes, line length, no text overflow at 320px width.
4. Contrast: text >=4.5:1, large text >=3:1, in both themes.
5. Touch: targets >=44px, no hover-only actions, safe-area padding on mobile.
6. i18n: logical CSS properties, true RTL, no hard-coded direction.
Report each finding with file:line and the fix applied.""")},
    {"catalog_id": "awesome-design-md", "name": "awesome-design-md",
     "description": "Drive design from a DESIGN.md brand/style reference file.",
     "content": _skill("awesome-design-md", "Drive design from a DESIGN.md brand/style reference file.", """
# DESIGN.md Driven Design
Inspired by VoltAgent/awesome-design-md (original adaptation).
1. Put a DESIGN.md in the project: palette, typography, spacing, components,
   do/don't rules, voice. Borrow structure from a reference brand, not assets.
2. Every UI change must cite the DESIGN.md tokens it uses; no one-off colors.
3. When the design evolves, update DESIGN.md first, then the code.
4. Review diffs against DESIGN.md like a lint rule for taste.""")},
    {"catalog_id": "image-to-code", "name": "image-to-code",
     "description": "Turn a reference screenshot into an original UI in your product's identity.",
     "content": _skill("image-to-code", "Turn a reference screenshot into an original UI in your product's identity.", """
# Image to Code
1. Read the reference: layout grid, hierarchy, palette, type, radius, borders,
   spacing rhythm, the one hero element, navigation pattern.
2. Extract the design language, not the content/branding of the reference.
3. Map each element to your product's real data and actions; drop decoration
   that serves no function.
4. Build mobile-first at the reference's aspect, then scale up.
5. Compare side by side: hierarchy and density should match, identity must differ.""")},
    {"catalog_id": "playwright-testing", "name": "playwright-testing",
     "description": "Verify UI in a real browser: navigate, click, screenshot, fix visual bugs.",
     "content": _skill("playwright-testing", "Verify UI in a real browser: navigate, click, screenshot, fix visual bugs.", """
# Playwright UI Verification
Inspired by microsoft/playwright-cli (original adaptation).
1. Open the app in a real browser at phone and desktop viewports.
2. Walk the primary flows by clicking, not by reading code.
3. Screenshot each screen; inspect for overflow, overlap, contrast, clutter.
4. Fix visual bugs, re-screenshot, and only then report the UI as done.
5. Never claim a UI works from a successful build alone.""")},
]
CATALOG_BY_ID = {s["catalog_id"]: s for s in SKILLS_CATALOG}


# ------------------------------------------------- ECC-inspired presets ----
# Original adaptations inspired by ECC (https://github.com/affaan-m/ecc, MIT):
# its hooks/rules concept of guarding dangerous operations by default.
HOOK_PRESETS: list[dict] = [
    {"preset_id": "block-rm-rf", "name": "Block rm -rf", "event": "before_terminal",
     "action": "block_pattern", "pattern": r"rm\s+(-[a-z]*r[a-z]*f|-[a-z]*f[a-z]*r)\b",
     "description": "Block recursive force-delete commands in the terminal."},
    {"preset_id": "block-force-push", "name": "Block git force-push", "event": "before_terminal",
     "action": "block_pattern", "pattern": r"git\s+push\b[^\n]*(--force|-f\b)",
     "description": "Block force-pushing, which can rewrite shared history."},
    {"preset_id": "protect-env-files", "name": "Protect .env writes", "event": "before_file_write",
     "action": "block_pattern", "pattern": r"(^|/)\.env(\.|$|\n)",
     "description": "Block agent writes to .env files that may hold secrets."},
    {"preset_id": "block-curl-pipe-shell", "name": "Block curl | sh", "event": "before_terminal",
     "action": "block_pattern", "pattern": r"(curl|wget)\b[^|\n]*\|\s*(sudo\s+)?(ba)?sh\b",
     "description": "Block piping downloaded scripts straight into a shell."},
    {"preset_id": "block-secret-commits", "name": "Block committing secrets", "event": "before_terminal",
     "action": "block_pattern", "pattern": r"git\s+add\b[^\n]*(\.env|id_rsa|\.pem|credentials)",
     "description": "Block staging secret-looking files for commit."},
    {"preset_id": "log-terminal", "name": "Audit-log terminal commands", "event": "before_terminal",
     "action": "log", "pattern": None,
     "description": "Log every terminal command to the event audit trail."},
    {"preset_id": "block-drop-database", "name": "Block DROP DATABASE/TABLE", "event": "before_terminal",
     "action": "block_pattern", "pattern": r"(?i)drop\s+(database|table|schema)\b",
     "description": "Block destructive SQL DDL from the terminal."},
    {"preset_id": "protect-ssh-keys", "name": "Protect SSH key writes", "event": "before_file_write",
     "action": "block_pattern", "pattern": r"(^|/)\.ssh/|id_(rsa|ed25519)",
     "description": "Block agent writes to SSH keys and config."},
]
HOOK_PRESETS_BY_ID = {h["preset_id"]: h for h in HOOK_PRESETS}

DEFAULT_WORKFLOW = {
    "name": "Default delivery workflow",
    "steps": [
        {"agent_role": "project-manager", "title": "PLAN"},
        {"agent_role": "architect", "title": "ARCHITECTURE"},
        {"agent_role": "backend-developer", "title": "IMPLEMENTATION"},
        {"agent_role": "qa-engineer", "title": "TESTING"},
        {"agent_role": "code-reviewer", "title": "REVIEW"},
        {"agent_role": "security-engineer", "title": "SECURITY"},
        {"agent_role": "project-manager", "title": "DELIVERY"},
    ],
}

# ------------------------------------------------------------------- MCP ----
class McpError(Exception):
    def __init__(self, detail: str, status: int = 502):
        super().__init__(detail); self.detail = detail; self.status = status

def _mcp_env() -> dict:
    # Filtered environment: never leak provider keys / app secrets to MCP code.
    return {k: os.environ[k] for k in ("PATH", "HOME", "LANG", "LC_ALL", "TERM", "TMPDIR")
            if k in os.environ}

class _McpSession:
    """One short-lived stdio MCP session: spawn, initialize, one request, kill."""
    def __init__(self, command: str, args: list[str], timeout: float = 15.0):
        self.timeout = timeout
        try:
            self.proc = subprocess.Popen(
                [command, *args], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                stderr=subprocess.PIPE, text=True, env=_mcp_env())
        except FileNotFoundError as e:
            raise McpError(f"MCP command not found: {command}", 502) from e
        self._id = 0

    def _send(self, payload: dict) -> None:
        assert self.proc.stdin is not None
        self.proc.stdin.write(json.dumps(payload) + "\n")
        self.proc.stdin.flush()

    def _read_response(self, want_id: int) -> dict:
        assert self.proc.stdout is not None
        deadline = time.monotonic() + self.timeout
        while True:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise McpError(f"MCP server timed out after {self.timeout:.0f}s", 504)
            ready, _, _ = select.select([self.proc.stdout], [], [], remaining)
            if not ready:
                raise McpError(f"MCP server timed out after {self.timeout:.0f}s", 504)
            line = self.proc.stdout.readline()
            if not line:
                err = ""
                try:
                    err = (self.proc.stderr.read() or "")[:500] if self.proc.stderr else ""
                except Exception:
                    pass
                raise McpError(f"MCP server exited without responding. {err}".strip(), 502)
            line = line.strip()
            if not line:
                continue
            try:
                msg = json.loads(line)
            except json.JSONDecodeError:
                continue  # tolerate non-JSON noise on stdout
            if msg.get("id") == want_id:
                if "error" in msg:
                    raise McpError(f"MCP error: {json.dumps(msg['error'])[:500]}", 502)
                return msg.get("result") or {}
            # notifications / other ids: keep reading

    def request(self, method: str, params: dict | None = None) -> dict:
        self._id += 1
        self._send({"jsonrpc": "2.0", "id": self._id, "method": method, "params": params or {}})
        return self._read_response(self._id)

    def initialize(self) -> dict:
        result = self.request("initialize", {
            "protocolVersion": "2024-11-05",
            "capabilities": {},
            "clientInfo": {"name": "easy-dev", "version": "0.1.0"},
        })
        self._send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        return result

    def close(self) -> None:
        try:
            if self.proc.poll() is None:
                self.proc.kill()
            self.proc.wait(timeout=5)
        except Exception:
            pass

def mcp_tools(command: str, args: list[str], timeout: float = 15.0) -> dict:
    session = _McpSession(command, args, timeout)
    try:
        server_info = session.initialize()
        result = session.request("tools/list")
        return {"server": server_info.get("serverInfo"), "tools": result.get("tools", [])}
    finally:
        session.close()

def mcp_call(command: str, args: list[str], tool: str, arguments: dict, timeout: float = 15.0) -> dict:
    session = _McpSession(command, args, timeout)
    try:
        session.initialize()
        return session.request("tools/call", {"name": tool, "arguments": arguments or {}})
    finally:
        session.close()

# ------------------------------------------------------------------- SSH ----
class SshPolicyError(Exception):
    pass

_CD_RE = re.compile(r"(?:^|[;&|]\s*)cd\s+([^\s;&|]+)")

def ssh_policy_check(command: str, allowed_paths: list[str], approved: bool) -> None:
    """Raises SshPolicyError if the command must not run. Checked before connecting."""
    reason = dangerous_reason(command)
    if reason and not approved:
        raise SshPolicyError(f"dangerous command requires explicit approval: {reason}")
    if allowed_paths:
        for target in _CD_RE.findall(command):
            target = target.strip("'\"")
            if target in ("~", "-", "."):
                continue
            ok = any(target == p or target.startswith(p.rstrip("/") + "/") for p in allowed_paths)
            if not ok:
                raise SshPolicyError(
                    f"cd target {target} is outside allowed_paths {allowed_paths}")

def ssh_exec(server: dict, command: str, credentials: dict, timeout: float = 30.0) -> dict:
    """Real SSH execution via paramiko. Raises RuntimeError with honest detail."""
    try:
        import paramiko
    except ImportError as e:
        raise RuntimeError("paramiko is not installed on the backend; SSH execution unavailable") from e
    client = paramiko.SSHClient()
    client.load_system_host_keys()
    client.set_missing_host_key_policy(paramiko.RejectPolicy())  # fail closed on unknown hosts
    kwargs: dict = {"hostname": server["host"], "port": int(server["port"]),
                    "username": server["username"], "timeout": 15,
                    "banner_timeout": 15, "auth_timeout": 15,
                    "look_for_keys": False, "allow_agent": False}
    if credentials.get("private_key"):
        key_text = credentials["private_key"]
        pkey = None
        for cls in (paramiko.Ed25519Key, paramiko.ECDSAKey, paramiko.RSAKey):
            try:
                pkey = cls.from_private_key(io.StringIO(key_text)); break
            except Exception:
                continue
        if pkey is None:
            raise RuntimeError("stored SSH private key could not be parsed")
        kwargs["pkey"] = pkey
    if credentials.get("password"):
        kwargs["password"] = credentials["password"]
    try:
        client.connect(**kwargs)
        _stdin, stdout, stderr = client.exec_command(command, timeout=timeout)
        out = stdout.read().decode(errors="replace")[-8000:]
        err = stderr.read().decode(errors="replace")[-8000:]
        code = stdout.channel.recv_exit_status()
        return {"stdout": out, "stderr": err, "returncode": code}
    finally:
        client.close()

# ------------------------------------------------------------------- git ----
def git_run(root: Path, *args: str, timeout: float = 30.0) -> tuple[int, str, str]:
    proc = subprocess.run(["git", "-C", str(root), *args], capture_output=True,
                          text=True, timeout=timeout)
    return proc.returncode, proc.stdout, proc.stderr

# ----------------------------------------------------------------- OAuth ----
OAUTH_PROVIDERS: dict[str, dict] = {
    "github": {
        "provider_id": "github",
        "authorize_url": "https://github.com/login/oauth/authorize",
        "token_url": "https://github.com/login/oauth/access_token",
        "default_scope": "read:user",
    },
    "gitlab": {
        "provider_id": "gitlab",
        "authorize_url": "https://gitlab.com/oauth/authorize",
        "token_url": "https://gitlab.com/oauth/token",
        "default_scope": "read_user",
    },
    "google": {
        "provider_id": "google-gemini",
        "authorize_url": "https://accounts.google.com/o/oauth2/v2/auth",
        "token_url": "https://oauth2.googleapis.com/token",
        "default_scope": "openid email profile",
    },
}

def pkce_pair() -> tuple[str, str]:
    verifier = secrets.token_urlsafe(64)
    challenge = base64.urlsafe_b64encode(
        hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    return verifier, challenge

def oauth_authorize_url(provider: str, client_id: str, redirect_uri: str,
                        scope: str | None = None) -> dict:
    cfg = OAUTH_PROVIDERS[provider]
    verifier, challenge = pkce_pair()
    state = secrets.token_urlsafe(32)
    params = {
        "response_type": "code",
        "client_id": client_id,
        "redirect_uri": redirect_uri,
        "scope": scope or cfg["default_scope"],
        "state": state,
        "code_challenge": challenge,
        "code_challenge_method": "S256",
    }
    if provider == "google":
        params["access_type"] = "offline"
        params["prompt"] = "consent"
    url = cfg["authorize_url"] + "?" + urllib.parse.urlencode(params)
    # code_verifier is returned to the user's own client, which must present it
    # at exchange time; it is not a provider secret.
    return {"provider": provider, "authorize_url": url,
            "code_verifier": verifier, "state": state}
