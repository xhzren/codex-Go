# Codex Go

[简体中文](README.md) · [Development log](CHANGELOG.md) · [Handoff, build and signing guide](docs/codex-go-handoff.md) · [Android source](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

Codex Go is a community Android client. It uses the Ubuntu and PRoot container from [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) to run the [OpenAI Codex CLI](https://github.com/openai/codex) on a phone. The goal is to let people sign in with ChatGPT, work on projects, run commands and eventually authorize specific Android actions. A second mode for connecting to Codex on a computer is planned.

**[0.2.0-alpha.1](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.2.0-alpha.1) adds a new chat interface and local conversation history.** On the tested phone, the maintainer confirmed that old conversations resumed, new conversations kept separate contexts, the last conversation reopened after restart, and terminal commands and approvals worked. Use Android 9 or later on ARM64 with an up-to-date Android System WebView.

## Install and try it

[Download the ARM64 online installer (51.3 MiB)](https://raw.githubusercontent.com/xhzren/codex-Go/bbe979bd45e9741d563c2c2bc2637e43379a7829/Codex-Go-0.2.0-alpha.1-arm64-online.apk) · [SHA-256](https://raw.githubusercontent.com/xhzren/codex-Go/bbe979bd45e9741d563c2c2bc2637e43379a7829/SHA256SUMS.txt)

1. **Install over the 0.1.0 online build and keep its data.** Codex Go starts the existing container automatically. On a fresh install, reserve 800 MB. Tap 启动容器 to download about 119 MiB from OpenAI on GitHub and verify the archive and executable.
2. Open Codex Go. Tap the top right menu, then 检查终端 (check terminal). Look for `/root/project`, `aarch64` and `CODEX_GO_OK`.
3. Tap 登录 ChatGPT and sign in on the official OpenAI page in the same phone's browser. Return to the app. No device code is required. Account security checks still apply.
4. Ask Codex to run `pwd && ls -la` with `android_terminal`. Review the command, approve it once and check the exit code and output. If it fails, share the 诊断 (diagnostics) summary, phone model, Android version and failing step. Keep credentials and sign-in URLs private.
5. Use the top left menu to open history or search titles and messages. Use the menu beside a conversation to rename or permanently delete it. Open a previous thread manually after upgrading. Subsequent launches try to resume the last selection. If a thread predates 0.1.0-alpha.3 and lacks the terminal tool, start a new one.

## Current capabilities

| Area | Implementation |
| --- | --- |
| Runtime | Kotlin, Ubuntu 24.04.5, Termux PRoot and Codex CLI 0.178.0. The client connects to `codex app-server` over standard input and output. |
| Account and conversations | Browser sign-in, sign-out, new threads, switching, pagination, search, rename, delete and resume. History is scoped to local `/root/project` threads visible to the current account. |
| Chat | A packaged WebView renders streaming text, Markdown, highlighted code, copy buttons and collapsible commands. Stop a turn or switch between drafts held in memory. |
| Tools and diagnostics | Shell checks, command approvals, execution status, input, cached and output token counts, and a copyable diagnostic summary. |
| Updates | Online builds with the same signing key and runtime reuse the installation. The APK excludes the DSH service, pets, tavern features and phone control bridge. |

**Command permissions** · Each compatible terminal call needs explicit approval. Commands start in `/root/project` and can access app files outside that directory and the network. Output is sent to the model. Approve only commands you understand.

Model requests still reach an online service. Subscription usage depends on the model, context, caching, tools and service policies. Token counts do not directly measure quota. Equivalent desktop usage has yet to be established.

## Proposed development order

The next priority is managing multiple projects and the local container.

| Priority | Goal | Acceptance criteria |
| --- | --- | --- |
| 1 | Projects and containers | Create and switch project directories, filter history by project and show the active path and container status. |
| 2 | Agent and usage comparisons | Compare identical tasks on the same account, model, reasoning effort and project. Record requests, caching, tool outcomes and available quota changes. |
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
