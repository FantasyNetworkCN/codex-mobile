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
