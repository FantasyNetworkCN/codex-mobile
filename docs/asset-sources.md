# Asset Sources

The current Android shell uses assets and design tokens extracted from the local Codex desktop installation.

## Application Bundle

- Source archive: `/usr/lib/chatgpt/resources/webview.asar`
- Icon component bundle: `webview/assets/async/892570.6bc4187168.js`
- Model picker bundle: `webview/assets/async/970561.2d4105351c.js`
- Theme stylesheet: `webview/assets/c151bc2552a4.css`

## Icons

The Android vector drawables use the original path data from these local Codex components:

- `CodexNew.tsx`
- `SidebarMenuMobile.tsx`
- `MagnifyingGlassSearch.tsx`
- `Bell.tsx`
- `PlusComposer.tsx`
- `ArrowUpSm.tsx`
- `ChevronDown.tsx`
- `ChevronUp.tsx`
- `ChevronRightLg.tsx`
- `Desktop.tsx`
- `Folder.tsx`
- `NewChatOsWindows.tsx`
- `XCrossed.tsx`
- `Settings.tsx`
- Fast mode lightning icon (`FastModeToggle`, module `VgFf`)
- Reply copy icon (`Gn6l`, `890929.69a2551b24.js`)
- Horizontal ellipsis icon (`gsKE`, `754301.797f1fb9d5.js`)

## Stream Reconnect And Timing

- The compatible provider follows the Codex `stream_max_retries = 5` default.
- Retry timing honors `Retry-After`, otherwise uses exponential backoff with jitter.
- Reconnect progress uses the official `Reconnecting... n/5` presentation.
- Activity label transitions use the official moderate duration of 200 ms and ease-out behavior;
  the Android animator-duration setting can disable them.
- The transcript's elapsed time covers the full agent turn, including every model request and
  tool round, rather than only the first streamed response.

## Model Picker

The homepage model picker follows the local Codex slider implementation:

- Reasoning order and request values: `low`, `medium`, `high`, `xhigh`, `max`, `ultra`
- Simplified Chinese labels from the local `zh-CN` locale: `轻度`, `中`, `高`, `极高`, `Max`, `Ultra`
- Fast icon uses the original Codex lightning path from `970561.2d4105351c.js`
- Slider fill, thumb scale, highest-level glow/particles, panel crossfade, and popover motion are adapted from the local model-picker CSS and runtime behavior

## Typography

OpenAI Sans Regular, Medium, and Semibold are extracted from:

- `webview/assets/OpenAISans-Regular.b55d597a01.woff2`
- `webview/assets/OpenAISans-Medium.bb7acdf308.woff2`
- `webview/assets/OpenAISans-Semibold.ba1cdafb47.woff2`

The WOFF2 files are converted to TTF without changing their glyph outlines and packaged under `app/src/main/res/font/`.

## Colors

Base colors come from the local Codex theme variables and the reference screenshot, including:

- Main background: `#181818`
- Sidebar: `#161616`
- Composer surface: `#363636`
- Primary text: `#F2F2F2`
- Accent orange: `#E25507`

## Agent Instructions

The complete GPT-5 base prompt is extracted from the model catalog embedded in the local GUI
app-server binary:

- Source: `/usr/lib/chatgpt/resources/codex`
- Output: `app/src/main/assets/prompts/codex_base_instructions.txt`
- SHA-256: `2351631dfc5644dc5a45eaaca4139475bd02810ee6cb792d058b551559b3242e`
