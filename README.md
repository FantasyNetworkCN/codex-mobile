# Codex Mobile

Codex Mobile 是面向 Android 的原生 Codex 客户端。项目目标是在移动端提供接近官方 Codex 的使用体验，同时支持 OpenAI 官方账户与 OpenAI 兼容 API。

## 当前状态

当前提交是可构建、可启动的项目基线，包含：

- 原生 Android 工程与最小依赖配置
- 默认简体中文、Codex 官方深色应用壳层
- OpenAI 官方外部浏览器 OAuth 登录与 Android Keystore 加密凭据
- 五小时限额、每周限额、重置时间与重置次数操作
- OpenAI 兼容 API 配置、自动模型列表与流式聊天
- STDIO / Streamable HTTP MCP 服务管理、工具发现、审批与 Agent 调用
- 应用设置使用 `files/settings/*.json` 文件存储，Agent 可通过设置文件工具读取和修改
- 输入器附件菜单、图片/文本/PDF/文件选择与多模态请求
- 官方模型选择浮层、推理档位、Fast 闪电开关与深度思考内容展示
- 思考用时标题、可折叠命令分组与 Shell 输出卡片
- 计划模式、持久目标、自动继续、暂停/恢复/清除与目标计划卡片
- 按模型版本选择的官方基础提示词、项目 `AGENTS.md` 与 Android 环境上下文
- Codex 风格工具链：SAF 文件工具、`apply_patch`、搜索、可续写命令会话、
  网页搜索/抓取、计划更新、阻塞式用户输入与只读并行调用
- 项目 `.agents/skills/*/SKILL.md` 自动发现、目录注入与完整读取
- 会话自动标题生成与默认标题条件覆盖保护

界面图标、Codex 标识、OpenAI Sans 字体与主题色均取自本机 Codex 客户端资源，不使用手绘替代资源。资源来源见 [docs/asset-sources.md](docs/asset-sources.md)。

## 登录与 API

- 官方登录使用外部系统浏览器完成，App 仅在本机回环端口 `127.0.0.1:1455/1457` 接收官方 OAuth 回调。
- 登录成功后使用 `codex://auth/complete` 返回 App；该地址不参与 OAuth 重定向校验。
- 兼容 API 默认 Base URL 为 `https://ai.nekocore.cn`。
- 兼容模型列表由 `/v1/models` 自动获取，设置页不提供手动模型输入。
- 聊天使用 SSE 流式响应；服务端返回 `reasoning_content`、`reasoning` 或 `thinking` 时显示可折叠思考过程。
- `gpt*` 模型支持 Fast 闪电开关；推理档位按官方顺序为 `轻度 / 中 / 高 / 极高 / Max / Ultra`。

## 产品目标

- 使用 OpenAI 官方登录流程，安全获取账户状态、五小时限额与重置时间。
- 支持添加其他 OpenAI 兼容服务。
- 兼容 API 的默认 Base URL 为 `https://ai.nekocore.cn`。
- 完整复刻官方 Codex 的视觉、交互与信息层级。
- 默认界面语言为简体中文。
- 保持低内存占用、低耗电、低冷启动时间和尽量小的安装包。

## 工程原则

- 仅使用 SSH Git 远程地址，不使用 HTTP/HTTPS Git 远程。
- 每个可交付步骤完成后必须构建、验证并推送。
- 不引入无法证明必要的运行时依赖或大型 UI 框架。
- 认证令牌必须通过 Android Keystore 保护，禁止写入日志、崩溃报告或明文配置。
- 不保留历史兼容升级代码；未明确要求时直接采用当前版本的数据与接口设计。
- 需求或实现方式不明确时，先确认再实现。

详细协作规则见 [AGENTS.md](AGENTS.md)。

## 构建

环境要求：

- JDK 25 或更高版本
- Android SDK 37

```bash
./gradlew :app:assembleDebug
```

APK 输出：

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 目录

```text
app/src/main/java/       Android 入口与业务代码
app/src/main/res/        主题、布局与资源
gradle/                  Gradle 版本与依赖目录
```

## 许可证

本项目使用 [GNU Affero General Public License v3.0](LICENSE)。
