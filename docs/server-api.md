# Server API
`easydev serve [--port 4096] [--hostname 127.0.0.1]` — localhost by default,
optional password (`server.password` / EASYDEV_SERVER_PASSWORD, Bearer or
Basic). REST: /session CRUD, /session/:id/message, fork/share/compact/
export/undo/redo/diff, /agent, /provider, /config, /command, /file,
/stats, /share/:id, /acp (Agent Client Protocol). SSE events at /event.
OpenAPI spec at /doc. Typed client: `@easydev/sdk`.
