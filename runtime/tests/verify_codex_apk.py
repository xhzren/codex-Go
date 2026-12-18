"""Check a locally built probe APK. Optionally run its Codex with qemu-aarch64 and a loopback fixture."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
import os
from pathlib import Path
import shlex
import shutil
import signal
import subprocess
import tarfile
from tempfile import TemporaryDirectory
import threading
import zipfile


def check_package(path, codex_archive):
    with zipfile.ZipFile(path) as apk:
        assert apk.testzip() is None
        assert b"window.receive" in apk.read("assets/chat.html")
        host = apk.read("assets/codex-code-mode-host")
        assert hashlib.sha256(host).hexdigest() == "0773310dbad6a13077377004ce94bef1d9861ea27b4bb4b94cd9bb9c0fed6fa8"
        settings = json.loads(apk.read("assets/terminal.json"))
        assert settings["config"]["features.shell_tool"] is False
        assert settings["sandbox"] == "workspace-write"
        assert settings["dynamicTools"][0]["name"] == "android_terminal"
        info = json.loads(apk.read("assets/runtime/manifest.json"))
        assert info["abi"] == "arm64-v8a"
        for name, meta in info["jniLibs"].items():
            data = apk.read("lib/arm64-v8a/" + name)
            assert hashlib.sha256(data).hexdigest() == meta["sha256"]
        image = apk.read("assets/runtime/" + info["rootfs"])
        assert hashlib.sha256(image).hexdigest() == info["rootfsSha256"]
        assert info["launch"]["command"] == ["/usr/local/bin/codex", "app-server"]
        assert "--cwd=/root/project" in info["launch"]["argv"]
        with tarfile.open(fileobj=io.BytesIO(image), mode="r:gz") as archive:
            for name in ["bin/sh", "etc/os-release", "usr/bin/env", "usr/bin/mktemp",
                         "usr/bin/cat", "usr/bin/rm", "usr/bin/uname", "usr/bin/timeout", "usr/bin/ls", "root/project",
                         "etc/resolv.conf", "etc/ssl/certs/ca-certificates.crt"]:
                # Ubuntu uses merged /usr.
                archive.getmember("usr/" + name if name.startswith("bin/") else name)
            assert not any(x.endswith(("/bin/node", "/bin/dsh")) for x in archive.getnames())
            if "codexDownload" in info:
                assert "usr/local/bin/codex" not in archive.getnames()
                assert archive.getmember("usr/local/bin").isdir()
                download = info["codexDownload"]
                assert download["url"].startswith("https://github.com/openai/codex/releases/download/")
                data = Path(codex_archive).read_bytes()
                assert len(data) == download["bytes"]
                assert hashlib.sha256(data).hexdigest() == download["sha256"]
                with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as payload:
                    name = "codex-aarch64-unknown-linux-musl"
                    assert payload.getnames() == [name]
                    assert payload.getmember(name).mode & 0o100
                    binary = payload.extractfile(name).read()
                    assert len(binary) == download["uncompressedBytes"]
            else:
                assert archive.getmember("usr/local/bin/codex").mode & 0o100
                binary = archive.extractfile("usr/local/bin/codex").read()
            assert hashlib.sha256(binary).hexdigest() == info["codexSha256"]
    print("PASS: APK, PRoot, Ubuntu, Codex", info["runtimeVersion"])
    return binary, host, settings


class Fixture(BaseHTTPRequestHandler):
    def do_POST(self):
        assert self.path == "/v1/responses"
        self.server.calls.append(self.rfile.read(int(self.headers["Content-Length"])))
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        item = dict(type="message", id="msg1", role="assistant",
                    content=[dict(type="output_text", text="PONG")])
        test = self.server.test
        if test is not None:
            self.server.test = None
            tools = json.loads(self.server.calls[-1])["tools"]
            names = [tool.get("name") for tool in tools]
            assert "exec_command" not in names
            if test == "direct":
                assert "android_terminal" in names
                item = dict(type="function_call", name="android_terminal", id="fc1", call_id="direct",
                            arguments=json.dumps({"command": "pwd && ls -la"}))
            else:
                assert "exec" in names and "android_terminal" in str(tools)
                item = dict(type="custom_tool_call", name="exec", id="ctc1", call_id=test,
                            input='text(await tools.android_terminal({command: "pwd && ls -la"}))')
        usage = dict(input_tokens=100, input_tokens_details=dict(cached_tokens=50),
                     output_tokens=20, total_tokens=120)
        for event in [
            dict(type="response.created", response=dict(id="r1")),
            dict(type="response.output_item.added", item=item if test else {**item, "content": []}),
            dict(type="response.output_text.delta", delta="PONG"),
            dict(type="response.output_item.done", item=item),
            dict(type="response.completed", response=dict(id="r1", usage=usage)),
        ]:
            if test and event["type"] == "response.output_text.delta":
                continue
            self.wfile.write(("event: " + event["type"] + "\ndata: " + json.dumps(event) + "\n\n").encode())
            self.wfile.flush()


def run_fixture(directory, binary, host, settings, qemu, server, desktop=None, stock=False):
    server.test = None
    # A QEMU guest cannot exec another ARM64 ELF on x86 without binfmt_misc.
    # Only this temporary test directory uses a wrapper, never the Android APK.
    if desktop:
        command = [str(desktop), "app-server"]
        arch = "desktop-default" if stock else "desktop-matched"
    else:
        arch = "arm64"
        qemu = str(Path(shutil.which(qemu)).resolve())
        native_host = directory / "host.arm64"
        native_host.write_bytes(host)
        native_host.chmod(0o700)
        wrapper = directory / "codex-code-mode-host"
        wrapper.write_text('#!/bin/sh\nexec ' + shlex.join([qemu, str(native_host)]) + ' "$@"\n')
        wrapper.chmod(0o700)
        exe = directory / "codex"
        exe.write_bytes(binary)
        exe.chmod(0o700)
        command = [qemu, str(exe), "app-server"]
    home = directory / (".codex-" + arch)
    home.mkdir()
    settings = json.loads(json.dumps(settings))
    (home / "config.toml").write_text(f"""model_provider = "fixture"
model = "gpt-5.5"
[model_providers.fixture]
name = "Fixture"
base_url = "http://127.0.0.1:{server.server_port}/v1"
wire_api = "responses"
request_max_retries = 0
stream_max_retries = 0
""")
    env = dict(HOME=str(directory), CODEX_HOME=str(home), PATH=os.environ["PATH"],
               LANG="C.UTF-8", SHELL="/bin/sh")
    def launch():
        return subprocess.Popen(command, cwd=directory, env=env,
                            stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)

    proc = launch()
    seen = []

    def wait(match):
        for line in proc.stdout:
            message = json.loads(line)
            seen.append(message)
            if match(message):
                return message
        raise RuntimeError("app-server exited")

    def call(seq, method, **params):
        print(json.dumps(dict(method=method, id=seq, params=params)), file=proc.stdin, flush=True)
        obj = wait(lambda msg: msg.get("id") == seq)
        assert "result" in obj, obj
        return obj["result"]

    def initialize():
        call(1, "initialize", capabilities=dict(experimentalApi=True), clientInfo=dict(name="codex_go_probe", title="Codex Go", version="0.4.0-alpha.2"))
        print('{"method":"initialized"}', file=proc.stdin, flush=True)

    try:
        initialize()
        assert call(2, "account/read").get("account") is None
        models = call(80, "model/list", limit=100, includeHidden=False)["data"]
        assert any(m["model"] == "gpt-5.5" and any(e["reasoningEffort"] == "medium"
                   for e in m["supportedReasoningEfforts"]) for m in models)
        print(json.dumps(dict(id=81, method="account/rateLimits/read",
                              params={"excludeResetCreditDetails": True})), file=proc.stdin, flush=True)
        assert "error" in wait(lambda m: m.get("id") == 81)  # isolated fixture has no account
        assert not server.calls
        profile = {} if stock else settings
        th = call(3, "thread/start", cwd=str(directory), **profile)["thread"]["id"]
        prompts = ["请只回复 CODEX_OK，不调用工具。", "请只复述你上一条回复，不调用工具。"]
        compare = []
        for i in range(2):
            call(4+i, "turn/start", threadId=th, model="gpt-5.5", effort="medium",
                 input=[dict(type="text", text=prompts[i])])
            out = wait(lambda msg: msg.get("method") == "turn/completed")
            assert out["params"]["turn"]["status"] == "completed", out
            assert len(server.calls) == i + 1
            payload = json.loads(server.calls[-1])
            assert payload["model"] == "gpt-5.5" and payload["reasoning"]["effort"] == "medium"
            count = [m["params"]["tokenUsage"] for m in seen if m.get("method") == "thread/tokenUsage/updated"]
            assert len(count) == i+1 and count[-1]["last"]["cachedInputTokens"] == 50
            assert count[-1]["total"]["totalTokens"] == 120*(i+1)
            compare.append(dict(requests=1, updates=1, tools=len(payload["tools"]),
                                body_bytes=len(server.calls[-1]), status=out["params"]["turn"]["status"]))
        assert any(m.get("method") == "thread/tokenUsage/updated" for m in seen)
        assert any(m.get("method") == "item/agentMessage/delta" for m in seen)
        turns = call(6, "thread/turns/list", threadId=th, limit=12, itemsView="full", sortDirection="desc")
        assert len(turns["data"]) == 2
        print("PASS:", arch, "models, optional quota error, two turns, streaming, usage", compare)
        if stock:
            return compare
        # Restart the actual ARM64 server against its own on-disk history.
        args = dict(cwd=str(directory), currentAccountOnly=True, limit=40, sortKey="updated_at",
                    sourceKinds=["appServer", "cli", "vscode"])
        call(31, "thread/name/set", threadId=th, name="测试标题")
        call(32, "thread/unsubscribe", threadId=th)
        proc.kill()
        proc.wait()
        proc = launch()
        initialize()
        matches = call(33, "thread/list", includedThreadIds=[th], **args)["data"]
        assert len(matches) == 1 and matches[0]["id"] == th and matches[0]["name"] == "测试标题"
        assert call(34, "thread/list", searchTerm="测试标题", **args)["data"][0]["id"] == th
        scoped = {k: v for k, v in args.items() if k != "cwd"}
        hits = call(35, "thread/search", searchTerm="CODEX_OK", **scoped)["data"]
        assert hits[0]["thread"]["id"] == th
        cfg = {k: v for k, v in settings.items() if k != "dynamicTools"}
        restored = call(36, "thread/resume", threadId=th, excludeTurns=True, cwd=str(directory), **cfg)
        assert restored["thread"]["id"] == th
        opts = dict(threadId=th, limit=1, itemsView="full", sortDirection="desc")
        latest = call(37, "thread/turns/list", **opts)
        first = call(38, "thread/turns/list", cursor=latest["nextCursor"], **opts)
        assert prompts[0] in str(first["data"]) and prompts[1] in str(latest["data"])
        assert len(server.calls) == 2, "History operations must not submit a turn"
        call(39, "turn/start", threadId=th, input=[dict(type="text", text="go again")])
        assert wait(lambda m: m.get("method") == "turn/completed")["params"]["turn"]["status"] == "completed"
        assert len(server.calls) == 3
        assert "android_terminal" in str(json.loads(server.calls[-1])["tools"])
        # The Android app keeps a stable path per project and scopes local history by cwd.
        second = directory / "projects" / "p01ab23456789"
        second.mkdir(parents=True, exist_ok=True)
        config_b = json.loads(json.dumps(settings).replace("/root/project", str(second)))
        args_b = {**args, "cwd": str(second)}
        t2 = call(50, "thread/start", cwd=str(second), **config_b)["thread"]
        assert t2["cwd"] == str(second) and t2["id"] != th
        bid = t2["id"]
        call(51, "turn/start", threadId=bid, input=[dict(type="text", text="Second workspace only")])
        assert wait(lambda m: m.get("method") == "turn/completed")["params"]["turn"]["status"] == "completed"
        assert "CODEX_OK" not in str(json.loads(server.calls[-1])["input"])
        call(52, "thread/name/set", threadId=bid, name="独立项目")
        assert [r["id"] for r in call(53, "thread/list", **args)["data"]] == [th]
        assert [r["id"] for r in call(54, "thread/list", **args_b)["data"]] == [bid]
        assert not call(55, "thread/list", includedThreadIds=[th], **args_b)["data"]
        call(56, "thread/unsubscribe", threadId=bid)
        call(57, "thread/unsubscribe", threadId=th)
        config_b.pop("dynamicTools")
        resumed = call(58, "thread/resume", threadId=bid, excludeTurns=True, cwd=str(second), **config_b)
        assert resumed["thread"]["cwd"] == str(second)
        assert "Second workspace only" in str(call(59, "thread/turns/list", threadId=bid, itemsView="full"))
        assert len(server.calls) == 4
        call(60, "thread/delete", threadId=bid)
        print("PASS: separate project directories, scoped thread IDs, distinct context, resume without requests")
        call(40, "thread/delete", threadId=th)
        assert not call(41, "thread/list", **args)["data"]
        print("PASS: rename, restart, list, search, resume, pagination, request counts, terminal retained, delete")
        project = directory / "project"
        project.mkdir(exist_ok=True)
        (project / "from-disk.txt").touch()
        for i, mode in enumerate(("direct", "code", "denied")):
            if desktop and mode != "direct":
                break
            previous = len(server.calls)
            begin = len(seen)
            server.test = mode
            if mode != "direct":
                settings["config"]["features.code_mode_only"] = True
            tid = call(10+i, "thread/start", cwd=str(project), **settings)["thread"]["id"]
            turn = call(20+i, "turn/start", threadId=tid, model="gpt-5.5", effort="medium", input=[dict(type="text", text="pwd && ls -la")])["turn"]
            msg = wait(lambda m: m.get("method") in ("item/tool/call", "turn/completed"))
            assert msg["method"] == "item/tool/call", msg
            params = msg["params"]
            assert params["threadId"] == tid and params["turnId"] == turn["id"]
            assert params["tool"] == "android_terminal"
            assert params["arguments"] == {"command": "pwd && ls -la"}
            # Host fixture simulates the approval UI. Never run model-supplied input here.
            approved = mode != "denied"
            text = subprocess.check_output(["/bin/sh", "-c", "pwd && ls -la"], cwd=project,
                                           text=True) if approved else "User declined the command."
            result = dict(success=approved, contentItems=[dict(type="inputText", text=text)])
            print(json.dumps(dict(id=msg["id"], result=result)), file=proc.stdin, flush=True)
            finished = wait(lambda m: m.get("method") == "turn/completed")
            assert finished["params"]["turn"]["status"] == "completed"
            answer = str(json.loads(server.calls[-1])["input"][-1])
            if approved:
                assert str(project) in answer and "from-disk.txt" in answer, answer
            else:
                assert "declined" in answer and "from-disk.txt" not in answer, answer
            updates = [m["params"]["tokenUsage"] for m in seen[begin:] if m.get("method") == "thread/tokenUsage/updated"]
            assert len(server.calls) - previous == len(updates) == 2
            assert sum(u["last"]["totalTokens"] for u in updates) == updates[-1]["total"]["totalTokens"] == 240
            if mode == "direct":
                compare.append(dict(requests=2, updates=2, result="from-disk.txt", status="completed"))
            print("PASS:", arch, "terminal RPC", mode, "two requests, two usage updates")
        # Reuse one thread across policy changes. The dynamic tool still reaches the host.
        settings["config"].pop("features.code_mode_only", None)
        ask = ("untrusted", "user", "workspace-write", "workspaceWrite")
        assist = ("on-request", "auto_review", "workspace-write", "workspaceWrite")
        full = ("never", "user", "danger-full-access", "dangerFullAccess")

        def profile_for(mode):
            return {**settings, "approvalPolicy": mode[0], "approvalsReviewer": mode[1], "sandbox": mode[2]}

        def check_profile(response, mode):
            assert response["approvalPolicy"] == mode[0]
            assert response["approvalsReviewer"] == mode[1]
            assert response["sandbox"]["type"] == mode[3]

        for i, mode in enumerate((ask, assist, full)):
            started = call(100+i, "thread/start", cwd=str(project), **profile_for(mode))
            check_profile(started, mode)
        tid = started["thread"]["id"]
        for i, (policy, reviewer, _, kind) in enumerate((full, ask, assist, full)):
            sandbox = dict(type=kind)
            if kind == "workspaceWrite":
                sandbox["networkAccess"] = False
            server.test = "direct"
            turn = call(110+i, "turn/start", threadId=tid, approvalPolicy=policy, approvalsReviewer=reviewer,
                        sandboxPolicy=sandbox, input=[dict(type="text", text="pwd && ls -la")])["turn"]
            msg = wait(lambda m: m.get("method") in ("item/tool/call", "turn/completed"))
            assert msg["method"] == "item/tool/call" and msg["params"]["tool"] == "android_terminal"
            assert msg["params"]["threadId"] == tid and msg["params"]["turnId"] == turn["id"]
            result = dict(success=True, contentItems=[dict(type="inputText", text="fixture")])
            print(json.dumps(dict(id=msg["id"], result=result)), file=proc.stdin, flush=True)
            assert wait(lambda m: m.get("method") == "turn/completed")["params"]["turn"]["status"] == "completed"
        call(120, "thread/unsubscribe", threadId=tid)
        restore = profile_for(ask)
        restore.pop("dynamicTools")
        check_profile(call(121, "thread/resume", threadId=tid, excludeTurns=True, cwd=str(project), **restore), ask)
        print("PASS:", arch, "approval modes, same-thread changes, host tool dispatch, restricted resume")
        return compare
    finally:
        proc.kill()
        proc.wait()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--qemu")
    parser.add_argument("--desktop", type=Path, help="Optional matching x86_64 Codex 0.178.0 binary for local fixture comparison")
    parser.add_argument("--codex-archive", default="runtime/.cache/codex/0.178.0.tar.gz")
    args = parser.parse_args()
    data = check_package(args.apk, args.codex_archive)
    if args.qemu:
        def timeout(*_):
            raise TimeoutError("Codex fixture timed out")

        signal.signal(signal.SIGALRM, timeout)
        signal.alarm(150)
        with TemporaryDirectory(dir=Path.cwd()) as tmp, ThreadingHTTPServer(("127.0.0.1", 0), Fixture) as server:
            server.calls = []
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                mobile = run_fixture(Path(tmp), *data, args.qemu, server)
                if args.desktop:
                    desktop = args.desktop.resolve()
                    assert "0.178.0" in subprocess.check_output([desktop, "--version"], text=True)
                    for stock in (False, True):
                        server.calls.clear()
                        pc = run_fixture(Path(tmp), *data, args.qemu, server, desktop, stock)
                        for a, b in zip(mobile, pc):
                            for key in ("requests", "updates", "status", "result"):
                                assert a.get(key) == b.get(key)
                    print("PASS: controlled cross-architecture request counts. Usage values are synthetic.")
            finally:
                server.shutdown()
