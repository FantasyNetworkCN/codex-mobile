# Agent Toolchain

The Android agent uses the official Codex GPT-5 base prompt extracted from the local GUI
app-server. The runtime prompt appends Android-specific filesystem and tool constraints, the
selected project name, sandbox mode, current date/timezone, and the project's root `AGENTS.md`.

## Tools

Project tools are backed by Android Storage Access Framework and remain inside the selected
project tree:

- `list_files`
- `read_file`
- `write_file`
- `apply_patch`
- `delete_file`
- `move_file`
- `make_directory`
- `search_files`
- `view_image`

`view_image` returns image metadata and can include a bounded base64 data URL when the model asks
for it.

General tools:

- `exec_command` runs in an app-private scratch directory. Long-running commands return a
  session id; `write_stdin` continues or polls them and `close_session` terminates them. The
  shell cannot access SAF project paths, so project edits must use `apply_patch` or file tools.
- `web_search` uses an HTTPS RSS search endpoint and returns bounded titles, URLs, and snippets.
- `fetch_url` fetches bounded HTTPS text content.
- `update_plan` tracks a user-visible task plan.
- `request_user_input` asks a blocking question through the Android UI.
- `multi_tool_use_parallel` runs independent read-only tools and rejects mutations.

## Patch Semantics

`apply_patch` supports the Codex patch format:

- `*** Add File`
- `*** Update File`
- `*** Move to`
- `*** Delete File`
- `*** Begin Patch` / `*** End Patch`

Updates require unique context. Add and update operations are validated before writes are
committed.

## Permissions

- Request approval asks before writes, patches, commands, network access, moves, and deletes.
- Approve for me runs workspace-safe operations while still requiring approval for moves and
  deletes.
- Full access removes those approval prompts while preserving project-tree path validation.

## Prompt Source

- Local GUI app-server: `/usr/lib/chatgpt/resources/codex`
- Extracted GPT-5 `instructions_template`
- Android asset: `app/src/main/assets/prompts/codex_base_instructions.txt`
- SHA-256: `2351631dfc5644dc5a45eaaca4139475bd02810ee6cb792d058b551559b3242e`
