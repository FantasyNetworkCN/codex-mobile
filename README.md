# Codex Mobile

> Android 原生 Codex 客户端：OpenAI 官方登录、兼容 API、MCP、Skills 与移动端 Agent 工具链。

[![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android)](https://developer.android.com/)
[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk)](https://openjdk.org/)
[![License](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)
[![Android CI](https://github.com/FantasyNetworkCN/codex-mobile/actions/workflows/android-release.yml/badge.svg)](https://github.com/FantasyNetworkCN/codex-mobile/actions/workflows/android-release.yml)
[![Latest release](https://img.shields.io/github/v/release/FantasyNetworkCN/codex-mobile?include_prereleases)](https://github.com/FantasyNetworkCN/codex-mobile/releases)
[![GitHub stars](https://img.shields.io/github/stars/FantasyNetworkCN/codex-mobile?style=social)](https://github.com/FantasyNetworkCN/codex-mobile)

Codex Mobile 是面向 Android 的原生 Codex 客户端，目标是在手机上提供接近官方 Codex
的使用体验，同时支持 OpenAI 官方账户和其他 OpenAI 兼容服务。界面默认简体中文，
支持深色主题、系统 Insets、流式推理、工具调用和会话持久化。

## 功能

| 功能 | 说明 |
| --- | --- |
| OpenAI 官方登录 | 外部浏览器 OAuth、五小时/每周限额、重置时间和重置次数 |
| OpenAI 兼容 API | 自定义 Base URL、API Key、自动模型列表、SSE 流式聊天 |
| Agent 工具链 | SAF 文件读写、`apply_patch`、搜索、命令会话、网页搜索与抓取 |
| MCP | STDIO 与 Streamable HTTP、OAuth、tools/resources/prompts、工具审批 |
| Skills | 自动发现项目 `.agents/skills/*/SKILL.md`，注入目录并完整读取 |
| 移动端交互 | 会话分支、编辑重发、模型切换提示、思考用时、工具变更卡片、历史分页加载 |
| 文件设置 | `files/settings/*.json` 文件持久化，无 root Agent 可读取和修改 |

## 下载

请前往 [GitHub Releases](https://github.com/FantasyNetworkCN/codex-mobile/releases)
下载最新的 APK。APK 需要 Android 8.0（API 26）或更高版本。

## 登录与 API

- 官方登录使用外部系统浏览器，App 仅在本机回环端口 `127.0.0.1:1455/1457` 接收 OAuth 回调。
- 登录成功后使用 `codex://auth/complete` 返回 App；该地址不参与 OAuth 重定向校验。
- 兼容 API 默认 Base URL 为 `https://ai.nekocore.cn`。
- 兼容模型列表由 `/v1/models` 自动获取，设置页不提供手动模型输入。
- 聊天使用 SSE 流式响应；服务端返回 `reasoning_content`、`reasoning` 或 `thinking` 时
  显示可折叠思考过程。
- `gpt*` 模型支持 Fast 闪电开关；推理档位为 `轻度 / 中 / 高 / 极高 / Max / Ultra`。

## MCP 与 Skills

设置页支持添加和管理两类 MCP 服务：

- **STDIO**：启动命令、参数、环境变量、透传变量、工作目录和启动超时。
- **Streamable HTTP**：URL、Bearer token、HTTP Headers、环境变量 Headers、OAuth。

MCP 工具以 `mcp__server__tool` 形式提供给 Agent，并支持工具级审批、`tools/list`
分页、`tools/call`、resources、resource templates 和 prompts。项目中的
`.agents/skills/*/SKILL.md` 会自动出现在设置页和 Agent 上下文。

非敏感设置保存在应用私有目录 `files/settings/`：

```text
provider.json
mcp.json
project.json
permissions.json
```

Agent 可通过 `settings_list`、`settings_read`、`settings_write` 读取和修改这些文件。
API Key、Bearer token、OAuth token 和 Client Secret 不写入明文文件，只保存在
Android Keystore 保护的凭据存储中。

## 构建

环境要求：

- JDK 17 或更高版本
- Android SDK 37

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Debug APK：

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release 构建：

```bash
VERSION_NAME=0.2.0 VERSION_CODE=2 ./gradlew :app:assembleRelease
```

## 自动发布

仓库包含 [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml)。
推送到 `main` 会自动执行单元测试、Lint、Release 构建，并创建 nightly GitHub Release；
推送 `v*` 标签时创建正式版本 Release：

```bash
git tag v0.2.0
git push origin v0.2.0
```

也可以从 Actions 页面手动触发构建。nightly Release 使用 `0.1.<run-number>` 版本号，
每次 `main` 构建都会生成一个可下载的 APK。

正式签名发布需要在 GitHub Actions Secrets 中配置：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

未配置签名 Secrets 时仍会构建未签名 Release APK 供诊断；发布正式版本前必须配置签名。

## 工程结构

```text
app/src/main/java/cn/fantasynetwork/codex/   Android 入口、Agent、MCP、设置与会话
app/src/main/assets/prompts/                  官方模型对应的基础提示词
app/src/main/res/                             主题、布局、图标与字符串
docs/                                         提示词、工具链、MCP 和资源来源说明
.github/workflows/                            CI 与 GitHub Release
```

更多文档：

- [MCP 配置与传输](docs/mcp.md)
- [Agent 工具链](docs/agent-toolchain.md)
- [资源来源与官方提示词](docs/asset-sources.md)

## 安全

- 认证令牌通过 Android Keystore 保护，不写入日志、崩溃报告或明文配置。
- 官方 OpenAI 凭据与兼容 Provider 凭据分离保存。
- MCP 工具默认需要审批；Plan 模式只暴露标记为只读的工具。
- 修改项目文件前先阅读现有内容，使用 `apply_patch` 进行可审查的变更。

## 关键词

Android Codex client · ChatGPT Codex mobile · OpenAI Codex Android ·
OpenAI-compatible API · AI coding agent · MCP client · Model Context Protocol ·
Android AI assistant · Skills · SSE streaming · ChatGPT mobile client ·
梦幻网络 · Fantasy Network

## 许可证与署名

本项目使用 [GNU Affero General Public License v3.0](LICENSE)。

由 [Fantasy Network / 梦幻网络](https://github.com/FantasyNetworkCN) 开发维护。
仓库地址：[FantasyNetworkCN/codex-mobile](https://github.com/FantasyNetworkCN/codex-mobile)。
