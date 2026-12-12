# Codex Mobile

Codex Mobile 是面向 Android 的原生 Codex 客户端。项目目标是在移动端提供接近官方 Codex 的使用体验，同时支持 OpenAI 官方账户与 OpenAI 兼容 API。

## 当前状态

当前提交是可构建、可启动的项目基线，包含：

- 原生 Android 工程与最小依赖配置
- 默认简体中文、Codex 官方深色应用壳层
- 自适应输入区与本地消息展示
- 项目开发约束与后续能力边界

登录、五小时限额查询、重置时间展示和 API 调用将在后续独立提交中实现。当前版本不会发起任何网络请求。

界面图标、Codex 标识、OpenAI Sans 字体与主题色均取自本机 Codex 客户端资源，不使用手绘替代资源。资源来源见 [docs/asset-sources.md](docs/asset-sources.md)。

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
