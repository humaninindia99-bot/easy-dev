# EASY DEV — Coding Agent Runtime Contract

Center of product: coding session in a project. Existing tool loop (read/write/list/run/search)
must become full OpenCode-class runtime.

## Backend (backend/, tests/backend/)
- Sessions: tables coding_sessions, session_messages (role, content, tool_calls json, tool_results json,
  account_id, model, created_at). CRUD /api/sessions {project_id?,title,agent_id?,account_id?,model?,root?},
  GET list/search, PATCH rename/archive, DELETE, GET /api/sessions/{id}/messages.
- POST /api/sessions/{id}/message {content, max_steps?, permission_mode: ask|auto, plan_only?}
  -> context collection (project tree summary + git status + assigned skills content injected into
  system prompt, capped), model+tool loop, persists every message/tool call/result, returns
  {reply, tool_calls:[{name,args,result_summary}], modified_files, diff, account_id, model, failovers[]}.
  SSE variant: POST /api/sessions/{id}/message/stream -> text/event-stream events
  (token/tool_call/tool_result/done/error) — implement with StreamingResponse yielding as loop progresses
  (mock + non-streaming providers emit chunked events honestly).
- Tools expanded with schemas + validation + timeout + audit: read_file, write_file, edit_file
  (old_string->new_string unique), create_directory, delete_file (permission), list_directory,
  search_files (glob), search_text (grep), find_references (word-boundary grep), terminal_execute,
  git_status, git_diff, git_log, git_branch, git_commit (approval), test_runner (detect pytest/npm test,
  run, return summary), diagnostics (python compileall / tsc if available, honest), delegate_task
  (create subtask for another agent, run it, return result; depth cap), web_fetch? skip.
  All paths confined to session root. permission_mode ask: write/delete/commit/dangerous terminal
  create file-change proposals/approvals instead of applying; auto: apply directly (dangerous still approval).
- Skills actually used: agent assigned skills' SKILL.md content injected into system prompt (capped, labelled untrusted).
- Plan mode: plan_only=true -> tools limited to read/search/git_status, reply is plan, no writes.
- File conflict detection: track file mtime/hash at read; write fails 409-style tool error if changed since read in session.
- Acceptance test: scripted mock-tools session on temp project: analyze (read+search), modify 2 files,
  run tests (failing then fix via second message), diff returned, session persists across app restart
  (new TestClient same DB), failover mid-session with mock-rate-limit account.
- Mock provider: extend mock-tools to be prompt-aware enough for acceptance test (deterministic script
  keyed by markers in user message, clearly labelled mock).

## Frontend (apps/web/src/)
- Coding workspace as Home/default: left project files+search+git changes+sessions list (desktop),
  center session conversation with tool-call cards (name, args summary, result expandable), diff viewer,
  composer with account/model selector + permission mode toggle + plan toggle, right agent activity/context,
  bottom terminal. Mobile: chat-first, sessions drawer, bottom nav (Code, Agents, Tasks, Connect, More).
- Session create/resume/rename/archive/delete/search. Streaming via fetch SSE reader with fallback.
- Keep all other views reachable via More/sidebar. Compact cream design, EN/FA.

## Research/docs (docs/)
- docs/OPENCODE_ARCHITECTURE_ANALYSIS.md from actually inspecting anomalyco/opencode (GitHub connector)
  + opencode.ai/docs: providers, sessions, agents (build/plan), tools, permissions, MCP, LSP, config,
  license (MIT), what we adapt vs implement independently, gap table vs EASY DEV.
- Update audit/roadmap/README honestly.
