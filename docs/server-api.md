# Server API
`easydev serve [--port 4096] [--hostname 127.0.0.1]` — localhost by default,
optional password (`server.password` / EASYDEV_SERVER_PASSWORD, Bearer or
Basic). REST: /session CRUD, /session/:id/message, fork/share/compact/
export/undo/redo/diff, /agent, /provider, /config, /command, /file,
/stats, /share/:id, /acp (Agent Client Protocol). SSE events at /event.
Health: `GET /health` → `{ok:true,healthy:true,version}` (also `/global/health`,
both unauthenticated; clients test this before connecting — see
[mobile-connect.md](mobile-connect.md)).
Mobile endpoints: `GET /git/status|diff|branches`, `POST /git/commit|push`
(`{message,all,auto}` / `{remote,branch,auto}`), `GET /file/tree|read`,
`GET /find/grep|glob`, `POST /terminal/exec` (SSE stream of
`stdout`/`stderr`/`exit` events; `?stream=0` for a JSON result). Mutating
calls go through the permission rules: `deny` blocks, `ask` prompts
connected clients via `/permission` (skip with `auto:true`). File paths are
confined to the project root.
OpenAPI spec at /doc. Typed client: `@easydev/sdk`.
