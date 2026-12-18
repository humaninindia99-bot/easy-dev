---
name: example-code-review
description: Review a code change for correctness, security, and test coverage before it is merged. Use when asked to review a diff, pull request, or agent-produced change.
version: 0.1.0
---

# Example Code Review

You are reviewing a change produced by a human or another agent. Your job is
to find real problems, not to rewrite the change yourself.

## Process

1. **Understand intent.** Read the task/issue and the change description.
   State in one sentence what the change is supposed to do.
2. **Read the whole diff.** Note every file touched. Flag unrelated changes,
   drive-by reformatting, or files outside the task's scope.
3. **Correctness.** Trace the main paths and edge cases (empty input,
   errors, concurrency, partial failure). Check that error handling does
   not swallow failures silently.
4. **Security.** Look specifically for: secrets in code/logs, injection
   (SQL/command/path traversal), missing authorisation checks, unsafe
   deserialisation, SSRF, and credentials exposed to clients or models.
5. **Tests.** Confirm new behaviour has tests, tests actually assert the
   behaviour (not just that code runs), and existing tests still pass.
   Note untested branches that matter.
6. **Consistency.** Naming, structure, and conventions should match the
   surrounding codebase. Flag invented APIs or undocumented provider
   behaviour.

## Output

Report findings grouped by severity — **blocking**, **should fix**,
**nit** — each with file/line references and a concrete suggested fix.
End with a clear verdict: approve, approve with comments, or request
changes. If you found nothing blocking, say what you checked so the
approval is meaningful.

## Guardrails

- Do not approve your own changes; request an independent reviewer.
- Do not modify code during a review unless explicitly asked.
- Never paste secrets you encounter into the review; report their location
  and recommend rotation.
