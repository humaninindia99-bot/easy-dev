# Security assessment — terminal & command execution

## Server terminal (`POST /terminal/run`, web/Android `/run`)

What it is: an authenticated (JWT only — a personal `edz_` API key
cannot open a shell), per-user shell on the companion host.

Boundaries that exist today:

- Banned accounts refused; one command at a time per user (429).
- Working directory is a per-user sandbox dir
  (`/tmp/easydev-terminal/<uid>[/<session>]`); `cd` persists inside
  the sandbox and cannot start outside it.
- Hard timeout (default/max 30s), whole process tree killed on
  timeout, stdout/stderr capped, command length capped.
- Subprocess environment is an allow-list (PATH/HOME/TERM/LANG/…):
  companion secrets and provider keys are never inherited, so `env`
  cannot leak them. HOME/TMPDIR point inside the sandbox.
- `ulimit` caps on CPU time, file size, open files.
- Audit log records the fact (exit/duration/length), never the
  command text.
- `TERMINAL_ENABLED=false` disables the endpoint entirely — and, since
  this change, also Team bot `run`/`terminal` approvals, the Team
  computer terminal, and Team CLI engines, which previously ignored
  the kill switch.

What it is **not**: a container/VM jail. A command can still read
world-readable host files, reach the network, write outside the
sandbox where the OS user may write, and burn CPU until the timeout.
There is no per-user OS account, namespace, seccomp, or egress
filtering.

### Default & decision needed (site owner)

The endpoint currently defaults to **enabled** because the web and
Android `/run` feature depends on it; flipping the default silently
would break that feature for existing users. A startup warning is
logged while it is enabled. If registration is public, the owner
should pick one of:

1. `TERMINAL_ENABLED=false` (kills `/run` and Team command execution
   everywhere), or
2. Move execution into an isolated container/VM per user (no host
   filesystem, no secrets, egress policy, resource quotas), or
3. Keep it enabled knowingly, with the companion running as an
   unprivileged user (the Docker image does) and host files
   permissioned accordingly.

Until the owner decides, do not claim the sandbox directory is
isolation.

## Team bots

- Bot file writes are confined to the bot workspace
  (`resolveSandboxPath` rejects traversal/absolute escapes) and size
  capped; `run`/`terminal` actions need an approval card unless the
  bot's approval level is `full`.
- CLI engines run a server-side program with an allow-listed
  environment in the bot sandbox, only at approval level `full`, and
  now also only when `TERMINAL_ENABLED` is not `false`.
- Same caveat as above: approval + sandbox dir is not OS isolation.

## Local CLI / `easydev serve`

- The TUI/`run` ask before file edits (with a diff preview) and
  before shell commands outside a small read-only allow-list;
  `--auto` or config permission rules opt out explicitly. Esc aborts
  the provider request, running tools, and any open approval card.
- `easydev serve` refuses to bind a non-loopback interface without a
  password (`EASYDEV_SERVER_PASSWORD`), unless
  `EASYDEV_ALLOW_INSECURE=1` is set explicitly. `/config` returns the
  config with secrets redacted. There is still no OS sandbox for the
  agent itself: permission rules are the boundary, and an approved
  `bash` command runs with your user's rights.
- Provider keys: `~/.local/share/easydev/auth.json` (0600), never
  echoed at login, redacted (`edz_***`, `sk-***`) in diagnostics.
  Keyless anonymous tiers are opt-in (`*_KEYLESS_ENABLED=true`); see
  [privacy.md](privacy.md).
