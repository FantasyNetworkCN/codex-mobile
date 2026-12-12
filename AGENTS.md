# Codex Mobile Project Instructions

## Product

This repository is the Android Codex mobile client. The app must support:

- The official OpenAI login flow, including five-hour usage limits and reset information.
- Additional OpenAI-compatible providers.
- A default compatible API Base URL of `https://ai.nekocore.cn`.
- A UI and interaction model that faithfully matches the official Codex experience.

## Delivery Workflow

- Use SSH for every Git remote. Never configure an HTTP or HTTPS Git remote.
- After each completed, verifiable step, build and test the app, commit the focused change, and push it.
- Keep commits coherent. Do not mix unrelated refactors into a delivery commit.
- Before claiming completion, run the narrowest relevant build and tests.

## Performance Budget

- Optimize for low CPU use, memory use, battery use, startup time, and APK size.
- Do not add a runtime dependency unless it has a clear product benefit that cannot be met with a smaller implementation.
- Keep release builds optimized and remove unused resources and code.
- Prefer native Android APIs and lazy initialization. Avoid background work that is not user-visible or scheduled.

## UI

- Match official Codex spacing, typography, colors, hierarchy, motion, and interaction patterns.
- Extract icons, fonts, and visual assets from the local Codex installation. Do not hand-draw substitute assets.
- Keep Simplified Chinese as the default app language.
- Support light and dark appearance and system insets without layout overlap.
- Reuse a small, documented design system instead of duplicating style constants.

## Authentication And Data

- Store credentials and tokens only in Android Keystore-backed storage.
- Never log, persist in plaintext, or commit secrets.
- Keep official OpenAI authentication separate from compatible-provider credentials.
- Use the documented current API contract directly. Do not add historical migration or compatibility layers unless explicitly requested.
- If a data model changes, back up the affected local data under `/tmp` before performing any manual upgrade.

## Decision Policy

- Do not guess when requirements or implementation choices are materially ambiguous.
- Ask the user to confirm before implementing a decision that affects product behavior, authentication, data format, package identity, or external compatibility.
