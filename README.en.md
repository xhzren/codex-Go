# Codex Go

[简体中文](README.md) · [Development log](CHANGELOG.md) · [Handoff, build and signing guide](docs/codex-go-handoff.md) · [Android source](https://github.com/xhzren/codex-Go/tree/feature/codex-runtime)

Codex Go is a community Android client. It uses the Ubuntu and PRoot container from [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) to run the [OpenAI Codex CLI](https://github.com/openai/codex) on a phone. The goal is to let people sign in with ChatGPT, work on projects, run commands and eventually authorize specific Android actions. A second mode for connecting to Codex on a computer is planned.

**The maintainer verified local mode on a physical phone with [0.1.0-alpha.2](https://github.com/xhzren/codex-Go/releases/tag/codex-go-v0.1.0-alpha.2).** This build targets ARM64 devices running Android 9 or later. Wider device testing is pending.

## Install and try it

[Download the ARM64 online installer (28.9 MiB)](https://raw.githubusercontent.com/xhzren/codex-Go/b0a7f59be15900eeb1c7cde444181ec6ccaf9aa9/Codex-Go-0.1.0-alpha.2-arm64-online.apk) · [SHA-256](https://raw.githubusercontent.com/xhzren/codex-Go/b0a7f59be15900eeb1c7cde444181ec6ccaf9aa9/SHA256SUMS.txt)

1. **Install over the alpha.1 online build and keep its data** to reuse the installed Codex. For a fresh install, reserve about 700 MB. First launch downloads about 119 MiB from OpenAI on GitHub and verifies both archive and executable.
2. Open Codex Go 测试. Tap 启动容器 (start container), then 检查终端 (check terminal). Look for `/root/project`, `aarch64` and `CODEX_GO_OK`.
3. Tap 登录 ChatGPT and sign in on the official OpenAI page in the same phone's browser. Return to the app. No device code is required. Account security checks still apply.
4. Ask Codex to run `pwd` and report the output. If it fails, share the 诊断 (diagnostics) summary, phone model, Android version and failing step. Keep credentials and sign-in URLs private.

## Current capabilities

| Area | Implementation |
| --- | --- |
| Runtime | Kotlin UI, Ubuntu 24.04.5, Termux PRoot and Codex CLI 0.178.0. The client connects to `codex app-server` over standard input and output. |
| Account and conversations | Browser sign-in, account checks, sign-out, new threads, multi-turn chat, streaming and interruption. |
| Tools and diagnostics | Shell checks, command approvals, execution status, input, cached and output token counts, and a copyable diagnostic summary. |
| Updates | Online builds with the same signing key and runtime reuse the installation. The APK excludes the DSH service, pets, tavern features and phone control bridge. |

Model requests still reach an online service. Subscription usage depends on the model, context, caching, tools and service policies. Token counts do not directly measure quota. Equivalent desktop usage has yet to be established.

## Proposed development order

| Priority | Goal | Acceptance criteria |
| --- | --- | --- |
| 1 | Conversations and workspaces | List, resume and switch threads. Continue after restart and keep separate conversations independent. |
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
