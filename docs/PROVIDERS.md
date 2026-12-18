# AI Providers & Authentication

EASY DEV lets users connect **their own** AI accounts — several providers,
and several accounts from the same provider — and assign them to agents.
This document records how authentication actually works per provider type,
what is implemented in Phases 1–4, and what requires official registration
or further research. **No APIs are invented here; where something is
unverified, it says so.**

## The golden rule: auth types are not interchangeable

| Credential | What it is | What it authorises |
|---|---|---|
| **API key** | A secret issued by a provider's developer platform, usually billed per token | Calling that provider's API under the issuing account/project |
| **OAuth token** | A delegated, scoped, expiring token from an official OAuth flow | Only the scopes granted, only for the registered OAuth app |
| **CLI subscription login** | A consumer/pro subscription session used by a vendor's own CLI (e.g. Claude Code, Codex, Gemini CLI) | Using **that vendor's tool** under its subscription terms — not a general API credential for third-party apps |

Consequences for EASY DEV:

- A Claude/Codex/Gemini **subscription** must never be treated as an API key,
  and its session tokens must not be harvested or replayed by EASY DEV.
- OAuth is only implemented where the provider officially offers it to
  third-party apps, with a registered client ID, exact redirect URIs,
  scope minimisation, refresh, and revocation.
- Email/password login to third-party AI services is **not** implemented:
  EASY DEV never collects or stores other services' passwords, and never
  bypasses MFA, CAPTCHA, or account verification. Where a provider offers an
  official device-authorisation flow, that is the acceptable path.
- Failover only moves work between accounts the user connected through
  these legitimate methods. It never creates accounts or circumvents
  quotas, rate limits, or subscription restrictions.

## Implemented in Phases 1–4

- **Provider registry** with kind (`ai`/`service`), supported auth types,
  default base URL, and model hints:
  OpenAI, Anthropic, Google Gemini, OpenRouter, xAI, DeepSeek, Mistral,
  Meta Muse, Ollama, LM Studio, and custom OpenAI-compatible providers.
  (GitHub/GitLab/Cloudflare are service integrations — see
  [INTEGRATIONS.md](INTEGRATIONS.md).)
- **API-key accounts**: unlimited accounts per provider, each with label,
  priority, enabled flag, optional custom base URL/headers. Keys are
  encrypted at rest (Fernet) and never returned by the API or logged.
- **Connection test + model discovery**: for OpenAI-compatible endpoints,
  `GET {base_url}/models` with the account's key. Local providers
  (Ollama/LM Studio) typically need no key (`auth_type: none`) and a local
  base URL.
- **Mock provider** for tests, so CI spends no real API credits and can
  simulate rate-limit/auth failures for failover tests.

## Not yet implemented (honest list)

- **Browser OAuth flows** (Google, GitHub, GitLab, …): the account model
  reserves `auth_type: oauth`, but until an official OAuth app is registered
  and configured (`*_OAUTH_CLIENT_ID` in `.env.example`), connection is by
  API key / token import only. The UI must say this plainly — never simulate
  a successful OAuth login.
- **Usage/quota dashboards**: shown only where a provider officially exposes
  usage for the credential type. EASY DEV does not claim to know remaining
  subscription quota that providers do not publish.
- **Per-provider native adapters** beyond OpenAI-compatible surfaces
  (e.g. Anthropic/Gemini native tool-calling nuances) are added
  incrementally against official documentation, with adapter tests.

## CLI tools investigation summary

These tools are references and potential *optional local integrations* —
not credential sources. Summary of the integration posture (verify against
each vendor's current official docs before implementing):

- **Claude Code (Anthropic)** — subscription login is for Anthropic's own
  CLI; programmatic use goes through the Anthropic API with an API key.
  EASY DEV integrates via the Anthropic API provider, not by reusing Claude
  Code sessions. Skills/`SKILL.md` conventions are a compatibility target.
- **OpenAI Codex** — likewise, ChatGPT-plan access to Codex is separate from
  OpenAI API keys. EASY DEV integrates via the OpenAI API provider.
- **OpenCode** — open-source, provider-agnostic CLI; useful as an
  architecture/UX reference and a skills/agent-format compatibility target.
  Its own provider credentials remain the user's, managed by OpenCode.
- **Gemini CLI (Google)** — Google-account login serves Google's CLI under
  its terms; third-party programmatic access uses Gemini API keys or
  official Google OAuth with registered clients and granted scopes.

If a vendor later ships an official, documented way for third-party apps to
act on a user's behalf (OAuth app, device flow, or local CLI bridge with
explicit user consent), EASY DEV can add it as an adapter — with attribution,
scope minimisation, and revocation support.

## ECC reference

The skills/hooks/agents ecosystem design studies
[affaan-m/ecc](https://github.com/affaan-m/ecc) as a reference for agents,
skills, rules, hooks, memory, and multi-agent workflows. See
[`integrations/ecc/README.md`](../integrations/ecc/README.md) for the
compatibility-layer plan, attribution, and licensing cautions. ECC content
is not blindly copied, and components are not assumed to behave identically
across providers.

## Adding a provider (checklist)

1. Cite the provider's official API/auth documentation in the PR.
2. State the auth method(s) and exactly what credential the user supplies.
3. Implement the adapter behind the registry interface; add mock-based tests
   (success, auth failure, rate limit) that spend no real credits.
4. Document required scopes/permissions and known limits here.
5. Never log or return secrets; verify with a test.
