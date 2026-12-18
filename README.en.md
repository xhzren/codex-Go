# Codex Go

[简体中文](README.md) · [Development log](CHANGELOG.md) · [Handoff, build and signing guide](docs/codex-go-handoff.md) · [Android source](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

Codex Go is a community Android client. It uses the Ubuntu and PRoot container from [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) to run the [OpenAI Codex CLI](https://github.com/openai/codex) on a phone. The goal is to let people sign in with ChatGPT, work on projects, run commands and eventually authorize specific Android actions. A second mode for connecting to Codex on a computer is planned.

**[0.4.0-alpha.2](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.4.0-alpha.2) adds three approval modes for the active conversation.** Device and live account checks are pending. Use Android 9 or later on ARM64 with an up-to-date Android System WebView.

## Install and try it

[Download the ARM64 online installer (51.4 MiB)](https://raw.githubusercontent.com/xhzren/codex-Go/87d0a457c85477b7b02449588a919c2b88c5e975/Codex-Go-0.4.0-alpha.2-arm64-online.apk) · [SHA-256](https://raw.githubusercontent.com/xhzren/codex-Go/87d0a457c85477b7b02449588a919c2b88c5e975/SHA256SUMS.txt)

1. **Install over a previous 0.1, 0.2, 0.3 or 0.4.0-alpha.1 online build and keep its data.** Codex Go starts the existing container automatically. On a fresh install, reserve 800 MB. Tap 启动容器 to download about 119 MiB from OpenAI on GitHub and verify the archive and executable.
2. Open Codex Go. Tap the top right menu, then 检查终端 (check terminal). In the default project look for `/root/project`, `aarch64` and `CODEX_GO_OK`.
3. Tap 登录 ChatGPT and sign in on the official OpenAI page in the same phone's browser. Return to the app. No device code is required. Account security checks still apply.
4. Ask Codex to run `pwd && ls -la` with `android_terminal`. Review the command, approve it once and check the exit code and output. If it fails, share the 诊断 (diagnostics) summary, phone model, Android version and failing step. Keep credentials and sign-in URLs private.
5. Use the top left menu to open history or search titles and messages. Use the menu beside a conversation to rename or permanently delete it. Open a previous thread manually after upgrading. Subsequent launches try to resume the last selection. If a thread predates 0.1.0-alpha.3 and lacks the terminal tool, start a new one.
6. Tap the project name in the drawer to create, rename or switch projects after finishing the active task. The default project keeps `/root/project`. Each project remembers its own last conversation.
7. Tap 文件 or the project name below the composer to browse files. Create files and folders, edit UTF-8 text up to 256 KiB or delete files and empty folders. The Android picker imports one file up to 128 MiB per operation without overwriting existing files.
8. Export writes a ZIP of the entire project, including hidden files and `.git` that may contain secrets. Links and special entries are skipped. Limits are 1 GiB before compression and 50,000 entries. Settings shows storage usage and provides start, stop and restart controls.
9. Tap 用量 or the token count below the composer. Refresh to read account limits and reset times. Use 调整 to choose a model and reasoning level listed by Codex. Changes apply on the next send in this thread.
10. Under 电脑对照 use the same account, model, effort and project contents on both devices. Start separate fresh chats. Take a phone baseline, send each of the three tasks manually and record the endpoint. Repeat on desktop and enter the desktop percentages remaining before and after for the same window. Switching conversations, signing out or restarting clears the sample.

## Current capabilities

| Area | Implementation |
| --- | --- |
| Runtime | Kotlin, Ubuntu 24.04.5, Termux PRoot and Codex CLI 0.178.0. The client connects to `codex app-server` over standard input and output. |
| Account and conversations | Browser sign-in, sign-out, new threads, switching, pagination, search, rename, delete and resume. History is scoped to local threads in the selected project visible to the current account. |
| Chat | A packaged WebView renders streaming text, Markdown, highlighted code, copy buttons and collapsible commands. Stop a turn or switch between drafts held in memory. |
| Tools and diagnostics | Shell checks, command approvals, execution status, input, cached and output token counts, and a copyable diagnostic summary. |
| Usage | Manual refresh of account windows, thread totals and the last 20 turns since opening a conversation. Copy a summary of token counts, timings and terminal outcomes without account IDs or messages. |
| Updates | Online builds with the same signing key and runtime reuse the installation. The APK excludes the DSH service, pets, tavern features and phone control bridge. |

## Approval modes

When signed in and idle, tap the shield below the composer. Changes apply to the next message.

- **请求批准 (Ask)** prompts before every Android terminal invocation by default.
- **帮我批准 (Auto-review)** uses Codex review for supported operations and may consume additional quota. The Android terminal separately allows only specific read-only forms such as `pwd` and `ls -la` without prompting. Writes, network commands and unknown commands still prompt.
- **完全访问权限 (Full access)** requires confirmation in a native dialog. Commands can then run without prompts, use the network and modify or delete files accessible to the app, including other projects. Android permissions stay unchanged.

Starting or switching conversations, switching projects, signing out or restarting restores Ask. Projects share one container. Terminal output goes to the model. Enable full access only for trusted work.

Model requests still reach an online service. Subscription usage depends on the model, context, caching, tools and service policies. Token counts do not directly measure quota. Equivalent desktop usage has yet to be established.

## Proposed development order

Controlled ARM64 and x86_64 CLI tests used a local fixture with synthetic token values. Actual subscription usage still needs a same-account test.

| Priority | Goal | Acceptance criteria |
| --- | --- | --- |
| 1 | Device verification | Verify model and reasoning selection, quota refresh, continued chat after lookup failure and account data clearing. |
| 2 | Live comparison | Compare visible account limits and tool results across identical tasks. Distinguish usage updates from requests and account for resets, rounding and concurrent devices. |
| 3 | Android permissions and device actions | Scope file access and phone actions. Support explicit approval, rejection, interruption and revocation. |
| 4 | Upgrades and compatibility | Test interrupted downloads, process termination, additional devices and runtime migration while preserving user files. |
| 5 | Desktop connection | Pair and disconnect securely. Identify the execution device clearly and keep local mode available. |

## Development and safety

- `main` holds the project overview and handoff documents. **Build Codex Go from [feature/codex-runtime](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)**. The `downloads/*` branches contain distribution files only.
- Read the [development log](CHANGELOG.md) and [handoff guide](docs/codex-go-handoff.md) before starting. Update the log after each development task. Distinguish unreleased changes from device results.
- PRoot does not provide security isolation. Only approve trusted commands and back up important files. Signing out preserves local files and conversations. Clearing app data removes them.

## Credits and license

Derived from [DSH Go by ccch1mneyyy](https://github.com/ccch1mneyyy/dsh-Go). The repository retains upstream sources and history for other platforms and features. Current development focuses on Android. Codex Go is independent of OpenAI.

The project uses [AGPL-3.0](LICENSE). Upstream `sdk/` and `examples/` use MIT. See the [third-party notices](THIRD_PARTY_NOTICES.md), [asset restrictions](ASSETS.md) and [Codex notices included in the APK](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime/app/android/app/src/codexProbe/licenses).
