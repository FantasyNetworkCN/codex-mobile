# MCP

The Android client follows Codex's two MCP transport choices:

- **STDIO**: command, arguments, environment values, environment passthrough, working directory,
  and startup timeout. Commands execute in the Android app process environment; they do not run
  on the desktop host.
- **Streamable HTTP**: URL, direct bearer token or bearer-token environment variable, HTTP
  headers, environment-backed headers, and OAuth client/resource/scopes settings. HTTPS is
  required except for loopback development servers.

MCP configuration and secrets are stored through the same Android Keystore-backed `SecureStore`
as provider credentials. Non-secret configuration is mirrored to
`files/settings/mcp.json` so the Agent can inspect and edit it without root; secrets remain in
Keystore-backed storage. The settings screen supports add, edit, enable/disable, rename, delete,
connection testing, and OAuth login.

The Agent initializes each configured server, follows `tools/list` pagination, exposes tools as
`mcp__server__tool`, forwards JSON arguments to `tools/call`, and returns structured MCP results.
Server instructions are added to the model context. Plan mode exposes only tools annotated with
`readOnlyHint`; other tools require approval according to the per-tool policy.

Resources and prompts are exposed through the generated operations
`mcp__server__list_resources`, `read_resource`, `list_resource_templates`, `list_prompts`, and
`get_prompt`. OAuth uses PKCE, dynamic client registration when no client ID is configured, and
the `codex://mcp/oauth` callback.
