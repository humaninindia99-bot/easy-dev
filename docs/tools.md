# Tools
17 built-ins (`easydev tools`): bash (timeout/stream/cancel), read, write,
edit (exact replace), multiedit, patch (git apply), glob, grep (ripgrep),
list, webfetch, websearch, todowrite/todoread (persisted per session),
task (subagents), lsp, skill, question. Plus MCP tools (`<server>_<tool>`)
and plugin/custom tools. Zod-validated args, output truncation, .gitignore
respected, binary/large files guarded. Disable per agent/config with
`tools: { "bash": false }`.
