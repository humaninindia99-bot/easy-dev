# Service Integrations: GitHub, GitLab, Cloudflare

Beyond AI providers, EASY DEV connects the services your projects live on:

- **GitHub** — repositories, issues, pull requests, Actions builds.
- **GitLab** — projects, merge requests, CI (gitlab.com or self-managed).
- **Cloudflare** — DNS, Workers/Pages, and other account resources agents
  may need for deployment tasks.

Connections are made from **Integrations** in the UI. Tokens are encrypted
at rest (Fernet), verified against each provider's official API at connect
time, and never returned by the API or written to logs.

## How connection works

Two real paths, no simulated success: token-based connection (below) and
OAuth authorization-code flow with PKCE for GitHub, GitLab, and Google
(see "OAuth app setup"). Cloudflare remains API-token based.

| Service | Credential | Verification call |
|---|---|---|
| GitHub | Fine-grained PAT (recommended) or classic PAT | `GET https://api.github.com/user` |
| GitLab | Personal/project access token; custom base URL for self-managed | `GET {base_url}/api/v4/user` |
| Cloudflare | API token (recommended) | `GET https://api.cloudflare.com/client/v4/user/tokens/verify` |

Multiple accounts per service are supported (label each one). See
[PROVIDERS.md](PROVIDERS.md) for the auth principles.

## OAuth app setup (GitHub / GitLab / Google)

EASY DEV implements a generic OAuth 2.0 authorization-code flow with PKCE:

- `GET /api/oauth/{provider}/start?client_id=…&redirect_uri=…` returns the
  provider authorize URL (with PKCE `code_challenge` and `state`).
- `POST /api/oauth/{provider}/exchange` with
  `{code, code_verifier, client_id, client_secret?, redirect_uri}` exchanges
  the code at the provider's official token endpoint and stores the
  resulting account with encrypted credentials. Provider errors are
  surfaced as-is; success is never simulated.

**You must register your own OAuth app with each provider.** EASY DEV
bundles no client IDs or secrets — a shared bundled secret would not be a
secret. Registration, per provider:

### GitHub

1. GitHub → Settings → Developer settings → **OAuth Apps** → New OAuth App
   (or a GitHub App if you want installation-based repository selection).
2. Homepage URL: your EASY DEV URL. Authorization callback URL: the exact
   `redirect_uri` you will pass to `/start` (e.g.
   `http://localhost:8000/oauth/callback` for local development).
3. Copy the **Client ID**; generate a **Client secret** (GitHub's token
   exchange requires it even with PKCE).
4. Request only the scopes you need (e.g. `repo` is broad — prefer the
   narrowest set, or use a fine-grained PAT instead where possible).

### GitLab

1. GitLab → Preferences → **Applications** (or Admin/Group applications on
   self-managed instances) → Add new application.
2. Redirect URI: the exact `redirect_uri` you will pass to `/start`.
   Enable **Confidential** only if you will send a client secret; PKCE is
   supported for public clients.
3. Scopes: start with `read_api`; add `api` / `write_repository` only if
   agents must write. Copy the **Application ID** (client ID) and secret
   if confidential.

### Google

1. Google Cloud Console → APIs & Services → **Credentials** → Create
   OAuth client ID (Web application).
2. Authorized redirect URIs: add the exact `redirect_uri` you will pass to
   `/start`. Google requires HTTPS redirect URIs except for
   `http://localhost` development.
3. Copy the **Client ID** and **Client secret** (Google's web flow
   requires the secret at exchange time).
4. Configure the OAuth consent screen and only the scopes you need;
   unverified apps are limited to test users until Google verifies them.

### Cloudflare

Cloudflare connection stays **API-token based** in EASY DEV: create a
custom token as described under "Least-privilege scopes" below and connect
it from Integrations; it is verified via
`GET /client/v4/user/tokens/verify`. There is no Cloudflare OAuth flow in
EASY DEV today, and the Global API Key must not be used.

Keep client secrets out of git and chat; they are sent only to the
provider token endpoint during exchange and stored encrypted like other
credentials. Rotate/revoke them at the provider if they leak.

## Least-privilege scopes

Grant the narrowest access that does the job, prefer expiring tokens, and
widen only when a workflow genuinely needs it. Recommended starting points:

### GitHub — fine-grained personal access token

Scope the token to **only the repositories** EASY DEV should touch
(e.g. `easy-dev`), then:

| Permission | Access | Why |
|---|---|---|
| Metadata | Read (mandatory) | Repository discovery |
| Contents | Read & write | Read code, push commits/branches |
| Issues | Read & write | Create/triage issues (optional) |
| Pull requests | Read & write | Open/review PRs (optional) |
| Actions | Read | Inspect workflow runs (optional; write only if agents must re-run/dispatch workflows) |
| Workflows | Read & write | Only if agents must edit `.github/workflows/*` |

Avoid classic tokens with broad `repo` scope when fine-grained tokens work.
Never grant admin/organisation-wide access for routine agent work.

### GitLab — personal or project access token

Prefer a **project access token** scoped to the one project. Scopes:

| Scope | Why |
|---|---|
| `read_api` | Read project/MR/pipeline state (read-only start) |
| `api` | Full API access — only if agents must create MRs/issues or manage CI |
| `read_repository` / `write_repository` | Git clone/push over HTTPS |

For self-managed GitLab, set the instance base URL when connecting; the
token is verified against that instance.

### Cloudflare — API token

Create a **custom API token** (not the Global API Key) scoped to the
specific account/zone, with only the permissions the task needs, e.g.:

| Permission | Scope | Why |
|---|---|---|
| Zone → DNS | Edit | Manage DNS records for one zone |
| Account → Workers Scripts | Edit | Deploy Workers (only if needed) |
| Account → Cloudflare Pages | Edit | Deploy Pages projects (only if needed) |
| Zone → Zone | Read | Zone discovery |

Add an expiry date and, where possible, IP restrictions. The Global API Key
grants full account access and should not be used.

## Security rules

- Tokens belong to the user; EASY DEV stores them encrypted and uses them
  only for user-authorised actions, with audit events.
- Agents get integration access only when explicitly assigned; an agent
  cannot widen its own scopes.
- Destructive or production-impacting actions (deleting repos/zones,
  changing production DNS, deploying to production) require explicit user
  approval.
- If a token leaks, revoke it at the provider immediately — deleting it from
  EASY DEV does not un-leak it. CI secret scanning (gitleaks) helps keep
  tokens out of git.
- Respect each provider's API rate limits; back off on `429` instead of
  retrying aggressively.

## Roadmap for integrations

- GitHub App installation flow with repository selection (OAuth PKCE flow
  is implemented; see above).
- GitLab group-level connections.
- Cloudflare OAuth (where officially available) as an alternative to tokens.
- Per-integration usage/activity views from the audit event log.
