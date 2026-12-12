# Protocol Notes

## OpenAI Account Login

- Issuer: `https://auth.openai.com`
- Public Codex client ID: `app_EMoamEEZ73f0CkXaXp7hrann`
- Authorization endpoint: `/oauth/authorize`
- Token endpoint: `/oauth/token`
- PKCE: `S256`
- Redirect URIs: `http://127.0.0.1:1455/auth/callback` and the registered fallback `http://127.0.0.1:1457/auth/callback`

The browser performs authentication externally. The Android app binds the loopback callback port, validates `state`, exchanges the authorization code, and stores the resulting tokens through Android Keystore-backed AES-GCM storage.

## Account Usage

- Usage: `GET https://chatgpt.com/backend-api/wham/usage`
- Reset credits: `GET https://chatgpt.com/backend-api/wham/rate-limit-reset-credits`
- Consume reset credit: `POST https://chatgpt.com/backend-api/wham/rate-limit-reset-credits/consume`

Usage requests use the OAuth bearer token and `chatgpt-account-id` header. Reset consumption requires explicit in-app confirmation.

## Compatible Provider

- Default base URL: `https://ai.nekocore.cn`
- Models: `GET /v1/models`
- Chat: `POST /v1/chat/completions` with `stream: true`

Fast maps to `service_tier: "priority"`. Reasoning effort is sent as `reasoning_effort`. SSE deltas can expose reasoning through `reasoning_content`, `reasoning`, or `thinking`; these are rendered separately from the final answer.

## Conversation Titles

- The first user message immediately creates a bounded provisional title.
- A separate non-streaming `POST /v1/chat/completions` request asks the selected model for a single-line title in the user's language.
- The generated title replaces the provisional title only while the stored title is unchanged, matching the official client's `onlyIfUntitled`/`expectedTitle` protection.
- Title generation runs on a separate single-thread executor so it never delays the first streamed response.

## Agent Chat Loop

- The chat request sends the official Codex GPT-5 base instructions plus Android environment,
  project, sandbox, date, timezone, and root `AGENTS.md` context.
- Function tools are sent through the compatible provider's `tools` field.
- Streamed function-call fragments are accumulated by tool-call index, executed, and returned as
  `role: tool` messages before the next model round.
- The agent loop allows up to 24 tool/response rounds and stops when the model returns a final
  response without tool calls.
- Read-only calls can be grouped through `multi_tool_use_parallel`; mutations and user prompts are
  rejected inside that wrapper.
- Long-running `exec_command` calls retain their process and output cursor, allowing
  `write_stdin` polling/input and `close_session` termination.
