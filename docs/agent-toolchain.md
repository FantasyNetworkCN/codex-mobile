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
- The app selects the base prompt by model family instead of reusing one catalog entry.
- GPT-5.6 models: `gpt_5_6_sol_instructions.txt`
- GPT-6 models: `gpt_6_2_sol_instructions.txt`
- GPT-5.5 models: `gpt_5_5_instructions.txt`
- Other compatible models: `compatible_provider_instructions.txt`
- Project skills are discovered from `.agents/skills/*/SKILL.md`, matching the local Codex
  repository skill root. Their metadata is injected into the prompt and complete instructions
  are read through the existing `read_file` tool.
- Project `AGENTS.md` and environment context are sent as user-role context, matching the
  local app-server prompt input structure. Android runtime and tool constraints remain in the
  system message because compatible chat-completions providers do not consistently support the
  Responses API's separate developer instructions.
