# Codex Go 开发交接、构建与签名

[项目目标和优先级](../README.md) · [版本记录与接续任务](../CHANGELOG.md) · [仓库规则](../AGENTS.md)

## 换账号前先确认三件事

| 需要延续的内容 | 如何保留 |
| --- | --- |
| 源码和进度 | 从 GitHub 拉取 `feature/codex-runtime`。换 Codex 或 ChatGPT 账号后，让新会话先读上述三份文档，无需旧聊天记录。 |
| 提交和发布权限 | 新账号需能向 `xhzren/codex-Go` 写入。若 GitHub 身份也更换，原管理员应在退出前授予新身份访问权限。重新连接 GitHub 插件或使用 `gh auth login`，核对目标仓库。 |
| 覆盖安装能力 | **在失去旧构建环境之前，私下加密备份 `sign.p12` 和 `pass`，并完成一次恢复检查。** 克隆公开仓库、下载旧 APK 或更换账号都无法恢复原私钥。 |

手机内的账号由官方 Codex 管理。接手开发不需要移交 ChatGPT 登录态、浏览器 Cookie 或手机中的 `auth.json`。在同一部手机切换账号可先退出再登录，工作区和历史会保留。转交手机前另行处理私人文件。

### 给新开发会话的开场说明

> 请从 xhzren/codex-Go 的 feature/codex-runtime 最新提交接手，先看 AGENTS.md、README.md、CHANGELOG.md 和 docs/codex-go-handoff.md。确认开发分支、已发布标签与签名条件。沿用 Android 本地 Codex 方案，只做本次指定的任务。结束时更新开发记录，说明测试结果和未验证项。未经授权不要发版。

## 1. 找到正确的基线

`main` 保存仓库首页与交接文档。可构建的 Android 代码在 [feature/codex-runtime](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)。`downloads/*` 为分发分支。要复现最近的测试版，可从 [0.4.0-alpha.2 源码标签](https://github.com/xhzren/codex-Go/tree/codex-go-v0.4.0-alpha.2) 建工作分支。

```bash
git clone --branch feature/codex-runtime https://github.com/xhzren/codex-Go.git
cd codex-Go
git status --short --branch
git log -3 --oneline
git switch -c work/next-task
```

以下命令在仓库根目录用 Bash 执行。每节示例注明了要复用的变量。涉及签名、提交或发布的命令请按需分段执行。已有工作区先确认工作树干净，再更新本地开发基线。不要用强推覆盖别人的提交。

| 入口 | 用途 |
| --- | --- |
| [Android 测试包源码](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime/app/android/app/src/codexProbe) | `AndroidManifest.xml` 管理包名、版本、权限。`ProbeActivity.kt` 管理对话、登录与审批。`ProbeView.kt` 连接离线聊天页与原生操作。`Conversations.kt` 处理会话读取、搜索与翻页。 |
| [容器启动](https://github.com/xhzren/codex-Go/blob/feature/codex-runtime/app/android/app/src/codexProbe/kotlin/Guest.kt) | `Guest.kt` 安装并启动 PRoot，配置 DNS 和系统证书。`CodexDownload.kt` 验证首装下载。`Rpc.kt` 通过标准输入输出与 Codex 通信。 |
| [APK 构建脚本](https://github.com/xhzren/codex-Go/blob/feature/codex-runtime/app/android/build-codex-probe.sh) | 直接使用 Kotlin、D8 和 Android SDK 构建测试包。默认 Flutter 和 DSH 发布流程不适用于该 APK。 |
| [镜像生成](https://github.com/xhzren/codex-Go/blob/feature/codex-runtime/runtime/lib/codex_image.py) | `runtime/build-runtime.sh` 选择 ARM64 输入和校验值，`codex_image.py` 组装 Ubuntu、启动参数和安装清单。 |
| [包验证脚本](https://github.com/xhzren/codex-Go/blob/feature/codex-runtime/runtime/tests/verify_codex_apk.py) | 校验镜像、PRoot 库和 Codex。可用 QEMU 测试两轮模拟对话。 |

## 2. 保存和恢复签名

### 已发布在线版基线

| 项目 | 0.4.0-alpha.2 构建值 |
| --- | --- |
| 包名 / ABI | `io.github.xhzren.codexgo.probe` / `arm64-v8a` |
| 版本 | `0.4.0-alpha.2`，`versionCode=402`，最低 API 28，目标 API 28 |
| 密钥 | PKCS#12，别名 `codexgo`，RSA 3072 位，证书主体 `CN=Codex Go Test` |
| 签名证书 SHA-256 | `7e101fe9ab09f4583ab59c7a77c0c5edce016a27758066c5d8e203d39ed812fb` |
| 在线版运行时标记 | `codex-0.178.0-1327fe9bfa01` |
| 已发布 APK SHA-256 | `1e6095de61a63056065c0b77600c890cfe9f3854bafeeb0bd532f877239b7143` |

证书指纹用于判断签名是否相同。APK 校验值只验证某个成品文件，重新编译时可能变化。下面的命令只导出公开证书并计算摘要。

```bash
set -euo pipefail
umask 077
expected=7e101fe9ab09f4583ab59c7a77c0c5edce016a27758066c5d8e203d39ed812fb
check_codex_signer() {
    local dir="$1" actual
    test -s "$dir/sign.p12" && test -s "$dir/pass" || return 1
    actual=$(keytool -exportcert -keystore "$dir/sign.p12" \
        -storepass:file "$dir/pass" -alias codexgo | sha256sum | cut -d' ' -f1)
    printf 'Certificate SHA-256  %s\n' "$actual"
    test "$actual" = "$expected"
}
```

### 旧环境备份

默认密钥目录是 `runtime/.work/probe-apk/keys`，在线包和完整包共用。若构建时设置过 `PROBE_KEYS`，请使用当时指定的目录。**不要在备份前清理 `runtime/.work`，也不要把原始文件放入 Git、Release、聊天或静态下载目录。**

先运行上面的函数定义，再执行以下命令。示例在仓库外创建私有目录。GPG 会交互式要求输入新的备份口令，请将口令与加密文件分别保存在自己控制的安全位置。

```bash
old_keys="${PROBE_KEYS:-runtime/.work/probe-apk/keys}"
check_codex_signer "$old_keys"
private_dir=$(mktemp -d ../codex-backup.XXXXXXXX)
backup="$private_dir/codex-go-signing.tar.gpg"
tar -C "$old_keys" -cf - sign.p12 pass | \
    gpg --symmetric --cipher-algo AES256 --output "$backup"
printf 'Encrypted backup  %s\n' "$backup"
```

务必将加密文件移出临时环境。用下节流程在空目录恢复，核对指纹后再放弃旧环境。切勿将备份口令作为命令行参数或写入日志。

### 新环境恢复

先运行上面的 `check_codex_signer` 定义。将 `backup` 指向私下带来的加密文件。使用空目录避免覆盖其他项目的密钥。

```bash
backup=/path/to/codex-go-signing.tar.gpg
test -s "$backup"
PROBE_KEYS=$(mktemp -d "$(cd .. && pwd)/codex-signing.XXXXXXXX")
export PROBE_KEYS
gpg --decrypt "$backup" | tar -C "$PROBE_KEYS" -xf - sign.p12 pass
chmod 700 "$PROBE_KEYS"
chmod 600 "$PROBE_KEYS/sign.p12" "$PROBE_KEYS/pass"
check_codex_signer "$PROBE_KEYS"
```

下次打开终端要重新设置 `PROBE_KEYS` 为恢复后的绝对目录。找不到原密钥时仍能开发和测试，但请使用独立测试设备或模拟器。构建脚本在找不到 `sign.p12` 时会自动生成新密钥。**新密钥即使别名相同，也不能覆盖现有 APK。** 不要为解决签名冲突直接卸载用户手机上的旧版。

## 3. 准备工具与构建

使用 x86_64 Linux、Bash、JDK 21（含 `keytool`）、Python 3.12、curl、tar、xz、unzip、OpenSSL 和 GNU coreutils。另备 Git、GnuPG、GitHub CLI。可选安装 `qemu-user` 和 Android platform-tools。已验证的构建环境使用 Python 3.12.14 和 zlib 1.3.2。

安装 Android SDK 命令行工具后，按本机路径设置 `ANDROID_HOME`。已有平台和构建工具时可跳过安装。

```bash
export ANDROID_HOME=/path/to/android-sdk
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
    "platforms;android-35" "build-tools;35.0.0" "platform-tools"
export BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
```

构建脚本会校验 Kotlin 2.1.21、R8 8.8.34、XZ 1.10 和运行时依赖。在线版在构建机器上也会下载官方 Codex 包来校验并生成清单。首次构建需能访问 GitHub、Ubuntu、Termux、Google 和 Maven 仓库。

**开发自测**可在独立目录使用临时签名。下方括号把环境变量限制在子进程中。构建产物会占用与发布包相同的输出路径，发布前必须使用原签名重新构建并复核。

```bash
(
  export PROBE_KEYS="$(pwd)/runtime/.work/local-test-keys"
  CODEX_ONLINE=1 bash app/android/build-codex-probe.sh
)
```

**准备可覆盖升级的在线包**时，先完成上一节的指纹检查。以下变量会在后续验证、发布命令中继续使用。

```bash
set -euo pipefail
export PROBE_KEYS="${PROBE_KEYS:-$PWD/runtime/.work/probe-apk/keys}"
check_codex_signer "$PROBE_KEYS"
CODEX_ONLINE=1 bash app/android/build-codex-probe.sh
out=runtime/.work/probe-apk/online
name=$(awk 'NR==1 {print $2}' "$out/SHA256SUMS.txt")
apk="$out/$name"
(cd "$out" && sha256sum --check SHA256SUMS.txt)
"$BUILD_TOOLS/zipalign" -c 4 "$apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$apk"
actual=$("$BUILD_TOOLS/apksigner" verify --print-certs "$apk" | \
    awk '/Signer #1 certificate SHA-256 digest/ {print $NF}')
test "$actual" = "$expected"
"$BUILD_TOOLS/aapt" dump badging "$apk" | grep -E '^(package:|native-code:|sdkVersion:|targetSdkVersion:)'
```

- **已有相同在线镜像且只改客户端**时，可以用 `CODEX_ONLINE=1 bash app/android/build-codex-probe.sh --reuse-image`。换到新机器、切换安装类型、改镜像或升级 Codex 后应完整构建。
- **完整包**使用 `CODEX_ONLINE=0 bash app/android/build-codex-probe.sh`，输出到 `runtime/.work/probe-apk/`。完整包内置 Codex，模型服务仍需联网。两种包的镜像标记不同，请勿把完整包当作在线包的直接升级版。
- **新版号**先递增 `AndroidManifest.xml` 中的 `versionCode` 并更新 `versionName`，同步脚本输出文件名、`chat/chat.html`、`chat/chat.js` 的版本文案与 `ProbeActivity.kt` 诊断版本。保留包名。仅改客户端时无需更新 Codex 或 Ubuntu。

### 0.4.0-alpha.2 审批模式

`ApprovalMode.kt` 同时设置 `approvalPolicy`、`approvalsReviewer` 和沙箱。`thread/start` 和 `thread/resume` 使用 `sandbox`，每轮 `turn/start` 显式传 `sandboxPolicy`，从完全访问切回后重新限制工作区并关闭沙箱网络。恢复会话始终用默认模式。选择只保存在 Activity 内存中。

| 选择 | Codex 策略、审核方和沙箱 | 安卓兼容终端 |
| --- | --- | --- |
| 请求批准 | `untrusted` / `user` / `workspace-write` | 每次确认 |
| 帮我批准 | `on-request` / `auto_review` / `workspace-write` | 仅放行严格匹配的 `pwd`、`whoami`、`uname`、`ls` 形式，可用 `&&` 连接至多四段。其他可审阅命令先询问 |
| 完全访问权限 | `never` / `user` / `danger-full-access` | 原生二次确认后免逐次审批，仍检查会话、轮次、命令长度和控制字符 |

`android_terminal` 由宿主分发，无法依赖官方沙箱自动审核。官方额外审批请求由原生层处理。无法完整预览的补丁或扩大写入根目录的请求会被拒绝。权限请求授权最多到本轮结束。自动审核可能使用额外额度。

**真机验收**　在临时项目中用 `android_terminal` 运行 `pwd && ls -la`，默认先拒绝，再单独发起一次并同意。切到「帮我批准」后同一命令应直接执行，`touch approval-test.txt` 应先询问，拒绝后核对文件不存在。选择「完全访问权限」先取消，核对原模式不变，再确认开启并在临时项目运行上述写入命令。切回「请求批准」后下一轮应恢复询问。分别验证新会话、恢复历史、切换项目、退出账号和重启后回到默认。真实账号的自动审核效果需单独验证。

### 0.4.0-alpha.1 模型、用量及电脑对照

`Insights.kt` 从 `model/list` 提取可见的模型和推理选项，核对组合后在下一次 `turn/start` 传入 `model` 和 `effort`。未手动选择时省略这两个字段。切换会话后按 CLI 的返回值显示。会话中途发生 `model/rerouted` 时，在对应轮次标注实际转向。模型列表依据设备 CLI 和账号环境，内置列表不能保证服务端一定授予访问。

仅在用户点刷新或记录起止时调用 `account/rateLimits/read`。兼容多组与旧版限额窗口，不传账号 ID、余额和原始错误到 WebView。模型列表和额度读取使用 `Rpc.optional`，15 秒超时只结束对应读取。令牌更新来自 `thread/tokenUsage/updated`。会话使用官方累计值，每轮合计同一 turn 内累计值不同的有效 last 记录。用量事件可能缺失，无法据此精确统计 HTTP 请求或扣费。终端统计以安卓兼容终端开始、退出与拒绝为准。

`chat/insights.js` 在内存保留本次打开后的最近 20 轮，切换会话、项目、退出或重启会清空逐轮数据和对照记录。摘要含模型、轮次、终端统计和测试窗口百分比，不含账号、对话原文、命令或路径。复制后由用户自行保管剪贴板。

#### 同账号真机验收

1. 在手机和电脑上选择同一账号、模型和推理强度，在相同内容的测试项目新建会话。暂停同账号的其他任务，两端顺序执行。实际发送会使用订阅额度。
2. 手机打开「模型与用量 → 电脑对照」，点「记录起点」。按顺序复制并手动发送三条共用任务。核对回复、上下文、命令和审批情况。等服务端用量更新后记录终点。测试期间不要切换会话。
3. 再记录电脑端开始时同一窗口的剩余百分比，使用官方用量界面或支持的 `/status`。运行相同任务后记录结束值。在手机填入电脑前后剩余百分比。比较单位是百分点，不能用账号在手机端的起点代替电脑起点。
4. 若窗口重置或其他任务同时使用额度，请重测。数值取整、更新延迟、模型改道、缓存和工具差异会影响结果。比较只描述这次观测，不能保证以后消耗相同。检查退出账号后不会残留上一个账号的窗口。

#### 可复现的离线测试

运行下列命令前先完成在线 APK 构建并设置 `apk`。主机 JVM 使用独立 Android JSON 测试依赖，APK 使用系统实现。测试脚本会在临时目录启动模拟服务，不读取真实 Codex 登录态。

```bash
src=app/android/app/src/codexProbe/kotlin
jar=runtime/.work/android-json-test.jar
curl -fsSL https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar -o "$jar"
echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  $jar" | sha256sum -c -
runtime/.cache/probe/kotlinc/bin/kotlinc -cp "$jar" "$src"/{ApprovalMode,TerminalJob,Rpc}.kt runtime/tests/ApprovalModeTest.kt -d runtime/.work/approval-test.jar
java -cp "runtime/.work/approval-test.jar:runtime/.cache/probe/kotlinc/lib/kotlin-stdlib.jar:$jar" io.github.xhzren.codexgo.probe.ApprovalModeTestKt
runtime/.cache/probe/kotlinc/bin/kotlinc -cp "$jar" "$src"/{Conversations,Insights,Rpc}.kt runtime/tests/InsightsTest.kt -d runtime/.work/insights-test.jar
java -cp "runtime/.work/insights-test.jar:runtime/.cache/probe/kotlinc/lib/kotlin-stdlib.jar:$jar" io.github.xhzren.codexgo.probe.InsightsTestKt
python3 -I runtime/tests/verify_chat_ui.py "$apk"
curl -fsSL https://github.com/openai/codex/releases/download/rust-v0.178.0/codex-x86_64-unknown-linux-musl.tar.gz -o runtime/.work/pc.tar.gz
echo "0509630fd2a65c6dd96b3bb6fdd7e3922c78899b324be86748f6fc3535b8705f  runtime/.work/pc.tar.gz" | sha256sum -c -
tar xzf runtime/.work/pc.tar.gz -C runtime/.work codex-x86_64-unknown-linux-musl
python3 -I runtime/tests/verify_codex_apk.py "$apk" --qemu "$(command -v qemu-aarch64)" --desktop runtime/.work/codex-x86_64-unknown-linux-musl
```

本次使用同版 0.178.0 ARM64 和 Linux x86_64 CLI，模拟服务接受测试模型参数 `gpt-5.5` 和 `medium`。下表统计模拟服务实际收到的请求。设备登录、真实推理、官方桌面图形界面与订阅计费不在模拟范围。模拟服务固定回复和 token 值，仅用于验证客户端统计。

| 测试配置 | 两轮纯文本 | 一轮兼容终端 | 打开历史与恢复 |
| --- | --- | --- | --- |
| ARM64 CLI + 手机工具配置 | 2 次 | 2 次，工具结果包含测试文件 | 未新增请求 |
| x86_64 CLI + 相同工具配置 | 2 次 | 2 次，结果同上 | 未新增请求 |
| x86_64 CLI + 默认工具配置 | 2 次 | 未运行 | 未运行 |

默认电脑配置与安卓配置的可用工具集合有差异。工具测试使用固定的 `pwd && ls -la` 和主机测试目录，真实安卓 PRoot 另行验收。


### 0.3.0-alpha.1 多项目测试

`Workspace.kt` 管理项目显示名、选择、文件操作和安卓文件选择器。`ProjectFiles.kt` 验证目录与文件、检查保存冲突及流式导出 ZIP。`chat/workspace.js` 提供项目和文件界面。系统选择器只授予本次文档访问权，不请求广泛存储权限。项目目录与文件归本机应用所有，退出 ChatGPT 不会删除它们。

默认项目保留 `/root/project` 和旧的 `history/last`。新增项目使用 `/root/projects/p<12 位十六进制 ID>`，偏好设置保存显示名和所选 ID。改名不移动文件。每个项目使用各自的最近会话键，恢复前核对账号与目录。`ProbeActivity` 将所选目录传给线程和工具描述，`Guest.shell` 只替换兼容终端的 `--cwd`。项目共享容器和登录状态，不构成安全隔离。

编辑仅限 256 KiB 内的 UTF-8 文本，版本冲突请重新打开文件。单文件导入上限 128 MiB。ZIP 上限为未压缩 1 GiB、5 万项、80 层目录。导出包含隐藏文件，跳过链接、特殊项和不支持的名称，不保留 Unix 权限。导出失败时目标可能有不完整文件。设置统计按普通文件长度估算，项目已计入容器总量。

在仓库根目录完成一次构建后运行下列主机测试。继续执行下文 Chromium、终端和 QEMU 回归。

```bash
runtime/.cache/probe/kotlinc/bin/kotlinc app/android/app/src/codexProbe/kotlin/ProjectFiles.kt runtime/tests/ProjectFilesTest.kt -d runtime/.work/workspace-test.jar
java -cp runtime/.work/workspace-test.jar:runtime/.cache/probe/kotlinc/lib/kotlin-stdlib.jar io.github.xhzren.codexgo.probe.ProjectFilesTestKt
```

### 0.2.0-alpha.1 聊天与会话测试

`app/android/bundle-chat.py` 将 `codexProbe/chat/` 和固定哈希的 markdown-it 14.1.1、PrismJS 1.30.0 打包为单页资源，并附带许可。构建机首次需要访问 registry.npmjs.org。手机端使用系统 WebView，禁止该页面联网、访问文件、跳转或执行消息中的脚本。登录和命令审批保留在原生层。修改脚本后须重新打包以更新 CSP 哈希。

装有 Playwright Python 和 Chromium 的测试主机可运行 `python3 -I runtime/tests/verify_chat_ui.py "$apk"`，用模拟的安卓接口验证成品页面。下文 QEMU 脚本还会测试临时会话的重命名、进程重启、标题和正文搜索、恢复、翻页、请求数和永久删除。不要用真实会话跑删除测试。

应用将最近会话 ID 保存在私有偏好设置中，重启通过 `thread/list` 的 `currentAccountOnly`、`cwd` 和 `includedThreadIds` 复核。`thread/resume` 沿用原线程工具，禁止重复传递 `dynamicTools`。历史记录由容器中的 Codex 保存。旧版首次升级没有最近 ID，需从侧栏选择。退出账号会清除选择与界面草稿，容器内项目和会话文件会保留。

### 0.1.0-alpha.3 终端实现和测试

构建脚本单独校验并打包官方 ARM64 Code Mode host，`Guest.installCodeHost()` 在首次安装或复用原镜像后检查并原子安装到 `/usr/local/bin/codex-code-mode-host`。升级 CLI 时要同步构建脚本的压缩包版本与摘要、Guest 中的二进制长度与摘要及验证脚本。保留用户的 `/root/project` 和 `/root/.codex`。

`assets/terminal.json` 通过实验性 app-server API 注册动态工具并关闭当前线程的内置 shell。线程默认使用 workspace-write。兼容终端通过独立 PRoot 进程执行，屏蔽常规登录目录路径，未提供文件系统或网络隔离。审批范围见上方三档策略。检查终端只运行固定自检，不消耗模型额度。只有实际发起 Agent 调用才能验收完整链路。

```bash
runtime/.cache/probe/kotlinc/bin/kotlinc app/android/app/src/codexProbe/kotlin/TerminalJob.kt runtime/tests/TerminalJobTest.kt -d runtime/.work/jobs-test.jar
(cd runtime/tests && java -cp ../.work/jobs-test.jar:../.cache/probe/kotlinc/lib/kotlin-stdlib.jar io.github.xhzren.codexgo.probe.TerminalJobTestKt)
```

## 4. 升级检查与验收

`Guest.install()` 读取应用私有目录中 `ubuntu/.installed` 的运行时标记。标记匹配会立即复用已有容器，标记不同则停止安装，避免覆盖已有文件。它和 Android 签名校验相互独立。

下面的检查适用于从 0.1 到 0.4 系列已发布的在线版升级且无需更换运行时的版本。重新压缩镜像也可能改变哈希值。遇到差异应先查清原因并设计迁移，禁止手工改标记或删除旧容器来绕过检查。

```bash
python3 - "$apk" <<'PY'
import json, sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    m = json.loads(apk.read("assets/runtime/manifest.json"))
assert m["runtimeVersion"] == "codex-0.178.0-1327fe9bfa01"
assert m["codexSha256"] == "fc56ff3620a5b77ec2514f989311e9fcfd5ecef297d2bd8586fa88fa39ee3511"
assert "codexDownload" in m
print(m["runtimeVersion"])
PY
python3 -I runtime/tests/verify_codex_apk.py "$apk" --qemu "$(command -v qemu-aarch64)"
python3 tooling/check_docs_hygiene.py
git diff --check
```

没有 QEMU 时去掉 `--qemu` 和其参数，只做包内容校验。在线版验证需要构建缓存的官方压缩包，跨机器可传 `--codex-archive` 指定已校验文件。QEMU 使用本机模拟服务，不需要真实账号。脚本会在临时目录运行包内 Code Mode 组件并验证普通调用、Code Mode 调用和拒绝。模拟确认后的固定命令在主机执行，仍需真机验证 Android PRoot。涉及镜像或下载逻辑时再跑以下回归测试。

```bash
python3 -I runtime/tests/test_runtime_fetch.py
python3 -I runtime/tests/test_runtime_consumers.py
python3 -I runtime/tests/test_runtime_layers.py
```

真机依次测试以下场景，并将机型、系统版本、结果或未测试原因写入开发记录。

1. 在已完成在线版安装的手机上直接覆盖更新，可用 `adb install -r "$apk"`。保留应用数据，确认没有重新下载，旧测试文件仍在。
2. 在独立测试环境验证首次安装。启动后检查终端输出包含 `/root/project`、`aarch64` 和 `CODEX_GO_OK`。
3. 从手机系统浏览器完成 OpenAI 登录，切回应用确认账号状态。验证取消后可以重试，避免打印登录地址和凭据。
4. 验证纯文本、第二轮上下文、`pwd && ls -la` 的真实退出码与输出、单次批准与拒绝、停止和新会话。真实模型调用可能消耗额度。
5. 在侧栏搜索、重命名、切换会话，重启后继续上次对话，核对上下文、代码复制、终端审批、取消删除与删除临时会话。确认切换账号后不自动打开上一账号的会话。
6. 在两个项目分别创建同名 `test.txt`，内容各异。分别批准 `pwd && cat test.txt`，核对实际目录和内容。改名、切换、重启，核对各自上次会话。用系统选择器导入、取消、重复导入并导出 ZIP，在手机上解压核对内容。对照设置检查容器状态与容量。
7. 在「模型与用量」中刷新窗口、选择模型，按上方步骤记录两端结果。查询失败应仍能对话，退出后清空账户数据。
8. 如果升级提示签名不兼容，首先核对签名和包名。如果提示镜像版本不同，检查运行时标记。两种情况都不要先清除数据。

## 5. 更新记录与发布到 GitHub

**每次开发都先更新 [CHANGELOG.md](../CHANGELOG.md)**，包括未发布的改动。变更目标、优先级或当前状态时同步 `README.md` 和 `README.en.md`。构建或签名方式变化时更新本文。按授权范围推送，避免将密钥、构建缓存、聊天记录或工作区数据加入版本库。

发布前确认代码与文档已提交，构建产物与即将打标签的提交一致。新账号需先配置 Git 提交身份和推送认证，独立分发仓库也需要有效的提交身份。合入开发分支后从该分支的干净工作树运行下列命令。需保留前面定义的 `apk`、`out`、`name` 和环境变量。以下流程用于已经获准发布的新版本。

```bash
repo=xhzren/codex-Go
gh auth status
gh api "repos/$repo" --jq '[.full_name,.permissions.push]'
test "$(git branch --show-current)" = feature/codex-runtime
test -z "$(git status --porcelain)"
commit=$(git rev-parse HEAD)
test "$(git ls-remote origin refs/heads/feature/codex-runtime | cut -f1)" = "$commit"
version=$("$BUILD_TOOLS/aapt" dump badging "$apk" | sed -n "1s/.*versionName='\([^']*\)'.*/\1/p")
test -n "$version"
tag="codex-go-v$version"
remote_tag=$(git ls-remote origin "refs/tags/$tag")
test -z "$remote_tag"
notes="$out/release-notes.md"
```

在 `$notes` 写明安装方式、变化、升级条件、测试范围、限制、校验值与上游致谢。先创建草稿，确保下载有效后再公开，避免发布空版本。

```bash
test -s "$notes"
gh release create "$tag" --repo "$repo" --target "$commit" --draft --prerelease \
    --title "Codex Go $version · Android ARM64" --notes-file "$notes"
if ! gh release upload "$tag" "$apk" "$out/SHA256SUMS.txt" --repo "$repo"; then
    echo "上传未完成，请保留草稿并检查附件状态。" >&2
fi
```

**若附件上传返回 401**，先确认当前 GitHub 身份、仓库及写权限。alpha.1 和 alpha.2 的附件接口无法上传，但仓库允许正常推送。两版均以独立分支托管在线 APK 和校验文件，再从 Release 正文链接到固定提交。仅在仓库允许且文件小于 GitHub 普通 Git 单文件上限时采用该方式。不要把完整大包或密钥推入源码分支。

```bash
dist=$(mktemp -d)
branch="downloads/$tag"
cp "$apk" "$out/SHA256SUMS.txt" "$dist/"
git -C "$dist" init -b "$branch"
git -C "$dist" add -- "$name" SHA256SUMS.txt
git -C "$dist" commit -m "Distribute $tag from $commit"
git -C "$dist" push "https://github.com/$repo.git" "HEAD:refs/heads/$branch"
base="https://raw.githubusercontent.com/$repo/$(git -C "$dist" rev-parse HEAD)"
printf '[下载 APK](%s/%s) · [SHA-256](%s/SHA256SUMS.txt)\n' "$base" "$name" "$base"
verify_dir=$(mktemp -d)
curl -fsSL --retry 2 "$base/$name" -o "$verify_dir/$name"
curl -fsSL --retry 2 "$base/SHA256SUMS.txt" -o "$verify_dir/SHA256SUMS.txt"
cmp "$out/SHA256SUMS.txt" "$verify_dir/SHA256SUMS.txt"
(cd "$verify_dir" && sha256sum --check SHA256SUMS.txt)
"$BUILD_TOOLS/apksigner" verify --print-certs "$verify_dir/$name"
```

采用分发分支时，把上面输出的两个链接放到 `$notes` 顶部。若附件上传正常，则从草稿下载附件到空目录，对比原校验文件并复核签名。确认没有同名标签、草稿指向正确提交后执行下列操作。若中途失败，先检查现有标签和草稿再续做，勿覆盖已发布的版本。

```bash
git push origin "$commit:refs/tags/$tag"
gh release edit "$tag" --repo "$repo" --tag "$tag" --target "$commit" \
    --notes-file "$notes" --draft=false --prerelease
gh api "repos/$repo/releases/tags/$tag" --jq '[.html_url,.draft,.prerelease,.target_commitish]'
git ls-remote origin "refs/tags/$tag"
```

最后从公开发布页点击下载，检查实际链接、文件大小、SHA-256、证书和源码标签。把实际结果补回开发记录，按授权同步首页与开发分支。只在文档同步时将文档提交带到 `main`，避免顺带合入未批准的应用改动。
