# Security Policy

EASY DEV connects to users' AI accounts, source-code hosting, cloud
infrastructure, local files, terminals, and SSH servers. A security bug here
can expose credentials and production systems, so security is treated as a
first-class product requirement.

## Reporting a vulnerability

Please report vulnerabilities privately — do **not** open a public issue with
exploit details or real credentials.

- Preferred: GitHub **private vulnerability reporting** (Security tab →
  "Report a vulnerability") on this repository, if enabled.
- Include: affected version/commit, impact, reproduction steps, and any
  suggested fix. Redact all real tokens, keys, and personal data.
- If you accidentally committed a real secret anywhere, rotate/revoke it
  immediately at the provider first, then let us know.

We aim to acknowledge reports promptly and will credit reporters who wish to
be named once a fix is released. EASY DEV is early-stage software; there is
no bug-bounty program at this time.

## Supported versions

Only the latest `main` is supported during Phases 1–4. There are no stable
releases yet — do not deploy this to production or expose it to the internet
without your own hardening review.

## Security model (summary)

Full detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and
[docs/INTEGRATIONS.md](docs/INTEGRATIONS.md).

- **Credentials encrypted at rest** with Fernet (`EASYDEV_SECRET_KEY`).
  Secrets are never returned by the API, sent to frontend JavaScript, or
  written to logs. The development fallback key is clearly warned and must
  never be used outside local development.
- **Least privilege everywhere.** GitHub/GitLab/Cloudflare tokens should use
  the narrowest scopes that work (see docs/INTEGRATIONS.md). Agents only get
  the tools, paths, servers, and accounts a user explicitly assigns.
- **No permission self-escalation.** An agent cannot grant itself tools,
  accounts, paths, or approvals.
- **Approval-gated execution.** Dangerous terminal commands are denied unless
  explicitly approved; every execution writes an audit event. Destructive
  operations, production deploys, migrations, and service shutdowns require
  explicit approval. Agents never run unrestricted root commands silently.
- **Path safety.** Workspace file access is guarded against path traversal;
  SSH access is restricted to per-server, per-agent allowed paths, and SSH
  credentials are never exposed to the model.
- **Untrusted inputs.** Repository files, terminal output, web content, MCP
  responses, and third-party skills are treated as potentially malicious
  (prompt-injection and tool-output sanitisation are design requirements).
  Third-party MCP servers are untrusted code and run only with explicit
  permission.
- **No limit circumvention.** Failover moves work only between accounts the
  user connected. EASY DEV never creates accounts, bypasses MFA/CAPTCHA, or
  circumvents provider quotas or subscription terms.
- **Supply chain.** CI runs secret scanning (gitleaks) on every push/PR.
  Dependencies should be pinned/reviewed; report compromised dependencies
  through the same private channel.

## Operator responsibilities

- Set a strong, unique `EASYDEV_SECRET_KEY` and back it up securely — losing
  it means stored credentials cannot be decrypted.
- Run EASY DEV on a trusted network; put it behind your own authentication /
  reverse proxy before any remote exposure.
- Use least-privilege, expiring tokens for every integration, and revoke
  tokens you no longer use.
- Review agent actions in the audit/event log, especially terminal and SSH
  activity.
