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


def run_fixture(directory, binary, host, settings, qemu, server):
    server.test = None
    # A QEMU guest cannot exec another ARM64 ELF on x86 without binfmt_misc.
    # Only this temporary test directory uses a wrapper, never the Android APK.
    qemu = str(Path(shutil.which(qemu)).resolve())
    native_host = directory / "host.arm64"
    native_host.write_bytes(host)
    native_host.chmod(0o700)
    wrapper = directory / "codex-code-mode-host"
    wrapper.write_text('#!/bin/sh\nexec ' + shlex.join([qemu, str(native_host)]) + ' "$@"\n')
    wrapper.chmod(0o700)
    home = directory / ".codex"
    home.mkdir()
    exe = directory / "codex"
    exe.write_bytes(binary)
    exe.chmod(0o700)
    (home / "config.toml").write_text(f"""model_provider = "fixture"
model = "gpt-5.4"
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
        return subprocess.Popen([qemu, exe, "app-server"], cwd=directory, env=env,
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
        call(1, "initialize", capabilities=dict(experimentalApi=True), clientInfo=dict(name="codex_go_probe", title="Codex Go", version="0.3.0-alpha.1"))
        print('{"method":"initialized"}', file=proc.stdin, flush=True)

    try:
        initialize()
        assert call(2, "account/read").get("account") is None
        th = call(3, "thread/start", cwd=str(directory), **settings)["thread"]["id"]
        for i in range(2):
            call(4+i, "turn/start", threadId=th, input=[dict(type="text", text=f"Hello test {i}")])
            out = wait(lambda msg: msg.get("method") == "turn/completed")
            assert out["params"]["turn"]["status"] == "completed", out
            assert len(server.calls) == i + 1
        assert any(m.get("method") == "thread/tokenUsage/updated" for m in seen)
        assert any(m.get("method") == "item/agentMessage/delta" for m in seen)
        turns = call(6, "thread/turns/list", threadId=th, limit=12, itemsView="full", sortDirection="desc")
        assert len(turns["data"]) == 2
        print("PASS: ARM64 app-server, two turns, two fixture requests, streaming, token usage")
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
        hits = call(35, "thread/search", searchTerm="Hello", **scoped)["data"]
        assert hits[0]["thread"]["id"] == th
        cfg = {k: v for k, v in settings.items() if k != "dynamicTools"}
        restored = call(36, "thread/resume", threadId=th, excludeTurns=True, cwd=str(directory), **cfg)
        assert restored["thread"]["id"] == th
        opts = dict(threadId=th, limit=1, itemsView="full", sortDirection="desc")
        latest = call(37, "thread/turns/list", **opts)
        first = call(38, "thread/turns/list", cursor=latest["nextCursor"], **opts)
        assert "Hello test 0" in str(first["data"]) and "Hello test 1" in str(latest["data"])
        assert len(server.calls) == 2, "History operations must not submit a turn"
        call(39, "turn/start", threadId=th, input=[dict(type="text", text="go again")])
        assert wait(lambda m: m.get("method") == "turn/completed")["params"]["turn"]["status"] == "completed"
        assert len(server.calls) == 3
        assert "android_terminal" in str(json.loads(server.calls[-1])["tools"])
        # The Android app keeps a stable path per project and scopes local history by cwd.
        second = directory / "projects" / "p01ab23456789"
        second.mkdir(parents=True)
        config_b = json.loads(json.dumps(settings).replace("/root/project", str(second)))
        args_b = {**args, "cwd": str(second)}
        t2 = call(50, "thread/start", cwd=str(second), **config_b)["thread"]
        assert t2["cwd"] == str(second) and t2["id"] != th
        bid = t2["id"]
        call(51, "turn/start", threadId=bid, input=[dict(type="text", text="Second workspace only")])
        assert wait(lambda m: m.get("method") == "turn/completed")["params"]["turn"]["status"] == "completed"
        assert "Hello test" not in str(json.loads(server.calls[-1])["input"])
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
        project.mkdir()
        (project / "from-disk.txt").touch()
        for i, mode in enumerate(("direct", "code", "denied")):
            server.test = mode
            if mode != "direct":
                settings["config"]["features.code_mode_only"] = True
            tid = call(10+i, "thread/start", cwd=str(project), **settings)["thread"]["id"]
            turn = call(20+i, "turn/start", threadId=tid, input=[dict(type="text", text="test")])["turn"]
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
            print("PASS: terminal RPC", mode)
    finally:
        proc.kill()
        proc.wait()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--qemu")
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
                run_fixture(Path(tmp), *data, args.qemu, server)
            finally:
                server.shutdown()
