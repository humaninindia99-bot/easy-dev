# MCP
```json
{ "mcp": {
  "fs": { "type": "local", "command": ["npx", "-y", "@modelcontextprotocol/server-filesystem", "."] },
  "remote": { "type": "remote", "url": "https://example.com/mcp", "headers": {} }
} }
```
`easydev mcp add|list [--json]|auth|enable|disable|remove` (enable/disable/
remove edit the project `easydev.json`). MCP tools appear as
`<server>_<tool>`. Limitations: tools only (no resources/prompts yet);
remote OAuth is manual token entry via `mcp auth`, no browser PKCE flow.
