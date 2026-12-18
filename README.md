# Codex Go

[English](README.en.md) · [开发记录](CHANGELOG.md) · [换账号接手、构建与签名](docs/codex-go-handoff.md) · [Android 开发分支](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

Codex Go 是一款社区开发的 Android 客户端。它沿用 [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) 的 Ubuntu 和 PRoot 容器，在手机里运行 [OpenAI Codex CLI](https://github.com/openai/codex)。目标是让用户用自己的 ChatGPT 账号在手机上读写项目、执行命令，并逐步接入可控的安卓权限和手机操作。后续还计划支持连接电脑上的 Codex。

**当前版本为 [0.3.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.3.0-alpha.1)，新增多项目工作区、文件管理与安卓文件导入导出。** 上一版 0.2.0-alpha.1 已通过维护者真机验收，新版待实测。支持 Android 9 及以上 ARM64 手机，请保持 Android 系统 WebView 为最新可用版本。

## 安装与首次使用

[下载 ARM64 在线版 APK（51.4 MiB）](https://raw.githubusercontent.com/xhzren/codex-Go/29ff5a7dc1b7f0482022c3ee9730f63d193e7999/Codex-Go-0.3.0-alpha.1-arm64-online.apk) · [SHA-256 校验文件](https://raw.githubusercontent.com/xhzren/codex-Go/29ff5a7dc1b7f0482022c3ee9730f63d193e7999/SHA256SUMS.txt)

1. **从 0.1.0 系列或 0.2.0-alpha.1在线版直接覆盖安装，请勿卸载或清除数据。** 应用会自动启动已安装的容器，复用原有 Codex。全新安装请预留约 800 MB，首次点击「启动容器」会从 OpenAI 的 GitHub 下载约 119 MiB，并校验压缩包和程序。
2. 打开「Codex Go」，点右上角「…」进入设置，选择「检查终端」。默认项目正常时会看到 `/root/project`、`aarch64` 和 `CODEX_GO_OK`。
3. 若尚未登录，点「登录 ChatGPT」，在同一部手机的系统浏览器中完成 OpenAI 登录后切回应用。无需设备授权码，账号自身的多因素验证仍然有效。
4. 让 Codex 使用 `android_terminal` 执行 `pwd && ls -la`。核对命令后点「允许一次」，展开命令卡片查看结果。遇到问题可在设置中复制「运行诊断」摘要，附上机型、Android 版本和失败步骤。请勿分享凭据或完整登录链接。
5. 点左上角菜单查看本机会话，搜索标题或消息。点会话旁的「…」可重命名或永久删除。首次升级可从列表打开旧会话，之后启动时会尝试恢复上次会话。早于 0.1.0-alpha.3 的会话如缺少兼容终端，请新建会话。
6. 在左上角侧栏点击项目名，可创建、重命名或切换项目。原来的 `/root/project` 保留为默认项目。每个项目记住自己的上次会话。切换前先结束当前任务。
7. 点侧栏「文件」或输入框下方的项目名进入文件管理器。支持创建文件和文件夹、编辑 UTF-8 文本（最多 256 KiB）、删除文件和空文件夹。导入使用安卓文件选择器，一次一个文件（最多 128 MiB），不覆盖同名文件。
8. 「导出」将整个当前项目保存为 ZIP，包含隐藏文件及 `.git`，可能含密钥。链接和特殊项会跳过。原始数据最多 1 GiB、5 万项。右上角设置可查看项目、容器及设备存储信息，或启动、重启和停止容器。

## 已完成

| 功能 | 当前实现 |
| --- | --- |
| 本地运行 | Kotlin 启动 Ubuntu 24.04.5、Termux PRoot 和 Codex CLI 0.178.0。通过标准输入输出连接 `codex app-server`。 |
| 账号与会话 | 浏览器登录、退出账号、新建、切换、分页、搜索、重命名、删除、恢复上次会话。仅显示当前账号在所选项目目录下可见的本机会话。 |
| 聊天界面 | 本地 WebView 展示流式回复、Markdown、代码高亮、复制和可折叠命令结果。可停止生成。草稿只在当前界面存活期间暂存。 |
| 命令与诊断 | 终端自检、命令确认、执行状态、输入及缓存和输出 token 统计、可复制的诊断摘要。 |
| 版本更新 | 同签名、同运行时的在线版覆盖更新能复用容器。测试包没有加载 DSH 服务、宠物、酒馆或手机操控桥。 |

**命令权限**　兼容终端每次执行前都需要确认。命令从所选项目目录启动。各项目共用一个容器，获准执行的命令可访问工作区外的应用文件和网络。输出会发送给模型。只允许你理解的命令。

本地模式下，模型请求仍发送到在线服务。ChatGPT 订阅用量由服务端计算，模型、上下文、缓存和工具调用都会影响消耗。界面中的 token 数不能直接换算为额度百分比，与电脑端的等量消耗尚未验证。

## 接下来的目标

先验证跨项目切换、文件保存、系统文件选择器和 ZIP 内容，再对比手机与电脑的 Agent 行为。

| 顺序 | 目标 | 完成标准 |
| --- | --- | --- |
| 1 | 多项目真机验收 | 两个项目使用同名文件验证会话恢复、命令路径和文件互不覆盖。核对 ZIP 导出、磁盘统计及升级兼容性。 |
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
