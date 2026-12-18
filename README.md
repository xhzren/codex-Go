# Codex Go

[English](README.en.md) · [开发记录](CHANGELOG.md) · [换账号接手、构建与签名](docs/codex-go-handoff.md) · [Android 开发分支](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

Codex Go 是一款社区开发的 Android 客户端。它沿用 [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) 的 Ubuntu 和 PRoot 容器，在手机里运行 [OpenAI Codex CLI](https://github.com/openai/codex)。目标是让用户用自己的 ChatGPT 账号在手机上读写项目、执行命令，并逐步接入可控的安卓权限和手机操作。后续还计划支持连接电脑上的 Codex。

**当前版本为 [0.1.0-alpha.3](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.1.0-alpha.3)，新增 Ubuntu 兼容终端，等待真机复测。** 目前覆盖 Android 9 及以上的 ARM64 安装包，尚未完成多机型兼容性测试。

## 安装与首次使用

[下载 ARM64 在线版 APK（51.3 MiB）](https://raw.githubusercontent.com/xhzren/codex-Go/d4a014b8dfcd237fa2a23237b8b52935b9c720ce/Codex-Go-0.1.0-alpha.3-arm64-online.apk) · [SHA-256 校验文件](https://raw.githubusercontent.com/xhzren/codex-Go/d4a014b8dfcd237fa2a23237b8b52935b9c720ce/SHA256SUMS.txt)

1. **已安装 alpha.1 或 alpha.2 在线版的用户请直接覆盖安装，保留应用数据。** 已完成安装的 Codex 可以复用。全新安装请预留约 800 MB，首次启动会从 OpenAI 的 GitHub 下载约 119 MiB，并校验压缩包和程序。
2. 打开「Codex Go 测试」，点「启动容器」和「检查终端」。正常时会看到 `/root/project`、`aarch64` 和 `CODEX_GO_OK`。
3. 点「登录 ChatGPT」，在同一部手机的系统浏览器中完成 OpenAI 官方登录，然后切回应用。无需输入设备授权码。账号自身的多因素验证仍然有效。
4. 发送「使用 android_terminal 实际执行 pwd && ls -la」。核对命令后点「允许一次」，检查退出码和实际输出。遇到问题可复制「诊断」摘要，附上机型、Android 版本和失败步骤。请勿分享凭据或完整登录链接。

## 已完成

| 功能 | 当前实现 |
| --- | --- |
| 本地运行 | Kotlin 界面启动 Ubuntu 24.04.5、Termux PRoot 和 Codex CLI 0.178.0。通过标准输入输出连接 `codex app-server`。 |
| 登录和会话 | 浏览器登录、登录状态检查、退出账号、新会话、多轮对话、流式回复和停止生成。 |
| 命令与诊断 | 终端自检、命令确认、执行状态、输入及缓存和输出 token 统计、可复制的诊断摘要。 |
| 版本更新 | 同签名、同运行时的在线版覆盖更新能复用容器。测试包没有加载 DSH 服务、宠物、酒馆或手机操控桥。 |

**命令权限**　兼容终端每次执行前都需要确认。命令从 `/root/project` 启动，可访问工作区外的应用文件和网络。输出会发送给模型。只允许你理解的命令。

本地模式下，模型请求仍发送到在线服务。ChatGPT 订阅用量由服务端计算，模型、上下文、缓存和工具调用都会影响消耗。界面中的 token 数不能直接换算为额度百分比，与电脑端的等量消耗尚未验证。

## 接下来的目标

以下为建议开发顺序，后续按真机反馈调整。首先复测 alpha.3 的终端检查、Agent 命令与拒绝操作，再继续下列任务。

| 顺序 | 目标 | 完成标准 |
| --- | --- | --- |
| 1 | 会话和工作区管理 | 可列出、恢复、切换历史会话。重启后能继续上次任务，新对话互不串用上下文。 |
| 2 | 验证实际额度和 Agent 行为 | 在相同账号、模型、推理强度和项目下对比手机与电脑的同一组任务，记录请求次数、缓存、工具结果及可见的额度变化。 |
| 3 | 安卓权限与手机操作 | 按需接入文件授权和手机操作。明确显示作用范围，支持确认、拒绝、停止和撤销权限。 |
| 4 | 可靠升级与兼容性 | 测试网络中断、进程回收、多机型和运行时版本迁移，保护用户文件并避免重复下载。 |
| 5 | 电脑连接模式 | 支持安全配对与断开，清楚标明命令在哪台设备执行。Android 端继续保留本地模式。 |

## 继续开发

- `main` 展示项目首页和交接资料。**可构建的 Codex Go 源码在 [feature/codex-runtime](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)**。`downloads/*` 只用于分发安装包。
- 先读 [开发记录](CHANGELOG.md) 和 [交接文档](docs/codex-go-handoff.md)。每次开发完成都要更新记录，未发布内容和真机结果分开写。
- PRoot 不提供安全隔离。仅执行可信命令，测试时请备份重要文件。退出账号会保留本地工作区和会话，清除应用数据会删除这些内容。

## 来源与许可

本项目由 [ccch1mneyyy 的 DSH Go](https://github.com/ccch1mneyyy/dsh-Go) 派生，保留上游源码和历史。产品方向聚焦 Android，仓库内上游的其他平台及功能不代表当前安装包已支持。Codex Go 与 OpenAI 无官方隶属关系。

主体采用 [AGPL-3.0](LICENSE)，上游 `sdk/` 和 `examples/` 采用 MIT。请同时遵守[第三方声明](THIRD_PARTY_NOTICES.md)与[素材使用限制](ASSETS.md)。[Codex 许可与声明](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime/app/android/app/src/codexProbe/licenses)随安装包提供。
