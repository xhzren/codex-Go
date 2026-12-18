# Codex Go 开发记录

[项目首页与优先级](README.md) · [接手、打包、签名和发布](docs/codex-go-handoff.md) · [当前源码](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

每次开发完成后，在顶部按日期追加一项，和对应改动一起提交。未发版写「未发布」。发布后补上实际版本、标签、下载链接和校验值。真机反馈单独标明来源，未验证项保持可见。不要写入账号、密钥、密码、登录链接、会话内容或原始日志。

## 2026-12-18 · [0.4.0-alpha.2](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.4.0-alpha.2) · 会话审批模式

- **范围**　本次仅新增审批模式。输入框下方可切换「请求批准」「帮我批准」「完全访问权限」，下一轮生效。默认逐次确认兼容终端，完全访问需原生二次确认。新建或切换会话、切换项目、退出账号和重启应用后恢复默认。
- **边界**　Codex 支持的操作可用官方自动审核。动态工具 `android_terminal` 由应用单独处理，仅免确认执行限定的只读命令。完全访问允许命令跨项目读写及联网，不新增安卓权限。
- **验证**　JVM 测试覆盖模式参数、命令匹配与拒绝边界。APK 离线页面测试覆盖选择、等待原生确认及忙碌锁定。ARM64 QEMU 和同版 Linux x86_64 官方 CLI 在本地模拟服务下通过三档建会话、同一会话切换、工具分发及受限恢复。未使用真实账号或手机。
- **发布**　[源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.4.0-alpha.2) · versionCode 402 · [在线 APK](https://raw.githubusercontent.com/xhzren/codex-Go/87d0a457c85477b7b02449588a919c2b88c5e975/Codex-Go-0.4.0-alpha.2-arm64-online.apk) · SHA-256 1e6095de61a63056065c0b77600c890cfe9f3854bafeeb0bd532f877239b7143。已从公开链接回下载并验证签名和校验值。沿用 0.4.0-alpha.1 签名、运行时清单和 Code Mode host，可覆盖安装。
- **下一步**　按交接指南在真机验证拒绝、取消授权、切换模式与重启重置，以及真实账号的自动审核行为。

## 2026-12-18 · [0.4.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.4.0-alpha.1) · 模型选择与用量对照

- **真机反馈**　维护者确认 0.3.0-alpha.1 的多项目、文件、终端目录切换和导入导出测试均正常。未提供机型与系统版本。以下新版尚待真机验证。
- **功能**　支持从官方列表选择模型和推理强度，下次发送时应用。按需读取账号额度和重置时间，独立超时处理。显示会话累计和最近 20 轮的 token 明细、用量更新、耗时和终端结果。可复制脱敏摘要。
- **对照**　提供三条手动发送的任务，手机端记录官方窗口起止值，用户填写电脑端前后剩余百分比。重置时间不同或缺失、用量回退均不计算差值。切换会话、退出或重启会清空对照记录。
- **测试**　JVM 和 APK 页面验证模型参数、可选查询超时、重复窗口及用量事件、跨重置处理、摘要与账号数据清理。模拟服务下，同版 ARM64 和 Linux x86_64 CLI 两轮纯文本各发出两次请求。使用相同终端配置时，一轮工具任务各发出两次请求，结果均包含测试文件。默认电脑工具集合与手机不同。模拟 token 数不代表真实额度。
- **发布**　[源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.4.0-alpha.1) · versionCode 401 · [在线 APK](https://raw.githubusercontent.com/xhzren/codex-Go/efe32b353b1656a415e82cfc75961747062ebf9e/Codex-Go-0.4.0-alpha.1-arm64-online.apk) · SHA-256 1f50dc9bb281ee4e35f4cde9f1e4d6a1f953f8d7eeb076114a6a5f4c6ad60844。已回下载验证签名和校验值。沿用 0.3.0-alpha.1 签名及运行时清单，无新增安卓权限。
- **下一步**　验证真机模型设置和真实额度查询，按交接指南进行同账号顺序对照。实际订阅消耗是否一致仍未确定。后续按路线图接入安卓权限与设备操作。

## 2026-12-18 · [0.3.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.3.0-alpha.1) · 多项目工作区与文件管理

- **变更**　新增项目创建、切换与改名。会话列表、搜索、上次会话和终端起始目录跟随项目。设置显示容器状态、项目与容器文件大小和设备可用空间。
- **文件**　支持浏览、新建、编辑 UTF-8 文本、删除文件与空目录。保存检查版本冲突。通过安卓系统文件选择器导入单文件或导出整项目 ZIP，不新增安卓权限。导出含隐藏文件和 `.git`，跳过链接及特殊项。
- **升级**　默认项目沿用 `/root/project` 和上一版的会话选择。重命名保留目录。签名、运行时清单、终端配置模板与 Code Mode 组件均与 0.2.0-alpha.1 一致。项目共用容器，仍须逐次核对命令。
- **验证**　主机 Kotlin 测试通过，覆盖路径、链接、同名保护、文件读写、保存冲突、ZIP 内容与存储统计。Chromium 通过模拟安卓接口测试 APK 内项目切换、草稿、编辑器和导入导出入口。QEMU 下 ARM64 Codex 验证两个目录的会话筛选、恢复、上下文与模型请求数，并通过终端和 Code Mode 回归。
- **发布**　[源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.3.0-alpha.1) · `versionCode 301` · [在线 APK](https://raw.githubusercontent.com/xhzren/codex-Go/29ff5a7dc1b7f0482022c3ee9730f63d193e7999/Codex-Go-0.3.0-alpha.1-arm64-online.apk) · SHA-256 `c85748f2f4f0cb81fadf4b762620afd9951cb379194aa50e111618a298b3a2bd`。已回下载核对签名与校验值。
- **待验证**　安卓真机的系统文件选择器、覆盖升级、不同项目下 PRoot 实际命令目录、重启与存储用量。未测实际订阅消耗。真机通过后按路线图对比手机与桌面端。

## 2026-12-18 · 0.2.0-alpha.1 真机验收（仅更新文档）

- **真机反馈**　维护者确认已完成本轮四项测试。旧会话可以继续对话，新会话上下文相互独立，完全关闭应用再打开后能恢复上次会话，终端执行与命令审批正常。
- **验证范围**　结果限本次测试设备，未提供具体机型和系统版本。多机型兼容性、手机与电脑的实际订阅额度消耗对比仍待验证。
- **兼容性与后续**　沿用原 APK、签名和运行时，无需重新安装。下一阶段优先开发多项目工作区和容器管理。

## 2026-12-18 · [0.2.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.2.0-alpha.1) · 聊天界面与本机会话管理

- **真机反馈**　维护者确认上一版 0.1.0-alpha.3 功能恢复正常。本版发布后的真机反馈见上方验收记录。
- **界面**　离线聊天页支持流式回复、停止、Markdown、代码高亮和复制、命令结果折叠。右上角设置可检查终端、诊断、重启和停止容器。登录与单次审批仍走系统浏览器和原生对话框。
- **会话**　通过官方 app-server 按当前账号和工作目录读取、搜索、切换、重命名和删除本机会话。重启后校验上次会话 ID 并尝试恢复，每页读取 12 轮。首次升级请从侧栏选择旧会话。未增加安卓权限。
- **验证**　主机 Kotlin 测试通过。Chromium 加载 APK 内页面，验证不同屏幕尺寸、流式显示、停止、复制、搜索、翻页、草稿及不可信消息渲染。QEMU 运行 ARM64 Codex 和本地模拟服务，验证进程重启、恢复、续聊、终端调用与拒绝。两轮纯文本请求后搜索和恢复仍为两次请求，续聊一次变为三次。真实订阅额度未测。
- **发布**　[源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.2.0-alpha.1) · `versionCode 201` · [在线 APK](https://raw.githubusercontent.com/xhzren/codex-Go/bbe979bd45e9741d563c2c2bc2637e43379a7829/Codex-Go-0.2.0-alpha.1-arm64-online.apk) · SHA-256 `53e25bf3d82ecee66c93bc2dbe1db508bb56158a24d70bc36f380abcdca39ded`。已回下载核对签名及校验值。运行时清单与 0.1.0-alpha.3 一致。
- **下一步**　真机验收后推进多项目工作区与容器管理。

## 2026-12-18 · [0.1.0-alpha.3](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.1.0-alpha.3) · Android 终端与 Code Mode

- **反馈修正**　alpha.2 真机登录和聊天正常，但「检查终端」触发 Bubblewrap 挂载隔离错误，Agent 请求 `pwd` 和 `ls -la` 时还缺少 `codex-code-mode-host`。
- **变更**　安装同版本官方 ARM64 Code Mode 组件。通过 Codex 动态工具 `android_terminal` 请求逐次确认，终端检查和批准后的命令共用 Ubuntu PRoot 执行路径，显示真实输出与退出码。
- **安全和兼容性**　兼容终端不受 Bubblewrap 工作区隔离，批准后可访问应用文件与网络。保留原签名、包名和运行时标记，无新增安卓权限。每次命令限时 60 秒，输出上限 16 KiB。
- **验证**　Kotlin 主机测试覆盖命令审阅条件、真实输出、错误退出、截断、超时与停止。QEMU 和模拟服务验证包内 ARM64 组件、普通工具调用、Code Mode 调用及拒绝返回。已回下载验证证书和 SHA-256，尚未在手机上运行本版。
- **发布**　[源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.1.0-alpha.3) · `versionCode 103` · [在线 APK](https://raw.githubusercontent.com/xhzren/codex-Go/d4a014b8dfcd237fa2a23237b8b52935b9c720ce/Codex-Go-0.1.0-alpha.3-arm64-online.apk) · SHA-256 `d57619a8946033bf17145d9fa2e2f5e7d0c1b57ccdbab710672be6f51d8db92d`
- **下一步**　先在 alpha.2 的原设备验证覆盖安装、终端自检、命令批准与拒绝，再继续历史会话任务。

## 2026-12-18 · 真机验收与开发交接（文档更新，无新 APK）

- **验收**　维护者确认 alpha.2 登录和对话正常，随后发现终端与 Agent 命令均失败，详见 alpha.3。未记录具体机型与系统版本，尚未验证其他机型或与桌面端的额度等价性。
- **交接**　更新中英文首页、开发优先级和仓库协作要求，增加构建、签名迁移、升级验证、GitHub 发布及故障排查说明。默认分支和开发分支共享这些文档。
- **验证**　在独立目录使用已校验的依赖缓存和临时开发签名，重新构建 alpha.2 在线版。安装包签名、对齐、文件校验及 ARM64 QEMU 双轮模拟对话通过。运行时清单与已发布版逐字节一致。临时包未发布。用临时密钥演练加密备份与恢复，两个文件均通过逐字节比对。
- **下一步**　建议先实现历史会话列表、恢复和工作区切换，验收重启续聊与不同会话上下文隔离。

## 2026-12-16 · [0.1.0-alpha.2](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.1.0-alpha.2) · 浏览器登录

- **源码**　[be06ce1](https://github.com/xhzren/codex-Go/commit/be06ce1e012871d8be8d72d78943a9428a8744af) · `versionCode 102` · [下载在线版](https://raw.githubusercontent.com/xhzren/codex-Go/b0a7f59be15900eeb1c7cde444181ec6ccaf9aa9/Codex-Go-0.1.0-alpha.2-arm64-online.apk)
- **变更**　用系统浏览器登录 OpenAI，Codex 接收本机回调。支持返回应用刷新登录状态、继续登录、取消与重试。移除设备授权码入口。
- **兼容性**　沿用 alpha.1 在线版的包名、签名和运行时标记。保留应用数据即可复用已安装的容器，无需重新下载 Codex。
- **验证**　旧包与新包的证书、运行时清单、镜像及原生库比对通过。ARM64 模拟环境验证登录地址、拒绝回调、重试、取消以及两轮模拟对话。真机结果见上方验收记录。
- **APK SHA-256**　`3b4857102335201be06d7f9f837e8bc089cf983907bcc97caa7748a34ef0248c`

## 2026-12-16 · [0.1.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.1.0-alpha.1) · 手机本地模式

- **源码**　[47ea68b](https://github.com/xhzren/codex-Go/commit/47ea68bd9b0b25aaebcb3959377e1e89ecbdb2ea) 引入本机容器与客户端，[4c659e2](https://github.com/xhzren/codex-Go/commit/4c659e21036bd119c1a534f08d48871dcfe2bc1a) 增加在线安装 · `versionCode 101` · [下载在线版](https://raw.githubusercontent.com/xhzren/codex-Go/af0e41a58026e2a0ac845a8127a1d7e7f99c1c0d/Codex-Go-0.1.0-alpha.1-arm64-online.apk)
- **变更**　基于 DSH Go 的 Android 运行时，在 PRoot 内运行 Ubuntu 与官方 Codex。增加首装下载和校验、终端检查、设备码登录、多轮对话、命令确认、用量显示和诊断。
- **验证**　54 项运行时测试通过。ARM64 模拟环境验证两轮对话、流式回复和用量事件。维护者确认在线版已运行并下载了 Codex。
- **APK SHA-256**　`5078b6af2596eb310c19e161921a678d9dd028632265115e1e805ed47e415618`

---

### 后续条目模板

复制到记录顶部，按实际情况填写。每次任务保留一条有意义的记录，后续验收可以补在原条目下。

```markdown
## YYYY-MM-DD · 版本或未发布 · 任务名称

- 变更与原因
- 兼容性影响（数据、签名、容器、权限）
- 验证结果（自动化、真机、未验证项）
- 发布信息（如有，填源码标签、versionCode、下载链接、SHA-256）
- 遗留问题与下一步
```
