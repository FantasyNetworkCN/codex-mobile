# Asset Sources

The current Android shell uses assets and design tokens extracted from the local Codex desktop installation.

## Application Bundle

- Source archive: `/usr/lib/chatgpt/resources/webview.asar`
- Icon component bundle: `webview/assets/async/892570.6bc4187168.js`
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
