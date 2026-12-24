# Privacy notes (providers & terminal)

What leaves the machine depends on the model route. The short version:

- **Local models** (`ollama`, `lmstudio`, `llamacpp`, `vllm`,
  `easydev-local` on the server): prompts stay on that machine.
- **`easydev` free models**: prompts go to the Easy Dev server
  (Zen gateway), which forwards them to whichever free-tier provider
  serves the alias. Your personal `edz_` key identifies your account
  for quota; it is never sent to the upstream provider.
- **Keyless anonymous tiers** (Kilo, OVHcloud, AI Horde) are opt-in
  only (`KILO_KEYLESS_ENABLED=true`, `OVH_KEYLESS_ENABLED=true`,
  `AIHORDE_KEYLESS_ENABLED=true` on the server or in the CLI). Their
  quotas are **per IP address**, and some routes **log prompts and
  outputs and may use them for model improvement** (Kilo free routes,
  including NVIDIA trial endpoints). AI Horde prompts are served by
  **volunteer workers**. Never send personal or confidential data
  through a keyless route.
- **Free-tier keyed providers** have their own data terms; e.g.
  Google AI Studio free-tier data may be used to improve Google
  products, and NVIDIA free endpoints are prototyping-only under
  trial terms. Each provider's note in `easydev models --free` and in
  Connect AI states its caveat.
- **FreeLLMAPI** (optional local sidecar) is for personal
  experimentation only, per its own README. It is double-gated on the
  server (`FREELLMAPI_ENABLED=true` + key) and must not serve public
  users without the site owner's approval and an upstream-terms check.
- **Terminal** (`/run`, Team bot commands): commands run on the
  server host in a per-user sandbox directory with an allow-listed
  environment (server secrets are not inherited). It is **not** a
  container/VM jail — see [SECURITY.md](SECURITY.md). Command text is
  not written to the audit log (only exit code/duration/length).
- **CLI**: credentials live in `~/.local/share/easydev/auth.json`
  (0600), sessions in a local SQLite DB. Nothing is uploaded except
  the prompts/tool results sent to the provider you selected.
