"""Check a locally built probe APK. Optionally run its Codex with qemu-aarch64 and a loopback fixture."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
import os
from pathlib import Path
import signal
import subprocess
import tarfile
from tempfile import TemporaryDirectory
import threading
import zipfile


def check_package(path, codex_archive):
    with zipfile.ZipFile(path) as apk:
        assert apk.testzip() is None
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
                         "usr/bin/cat", "usr/bin/rm", "usr/bin/uname", "root/project",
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
    return binary


class Fixture(BaseHTTPRequestHandler):
    def do_POST(self):
        assert self.path == "/v1/responses"
        self.server.calls.append(self.rfile.read(int(self.headers["Content-Length"])))
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.end_headers()
        item = dict(type="message", id="msg1", role="assistant",
                    content=[dict(type="output_text", text="PONG")])
        usage = dict(input_tokens=100, input_tokens_details=dict(cached_tokens=50),
                     output_tokens=20, total_tokens=120)
        for event in [
            dict(type="response.created", response=dict(id="r1")),
            dict(type="response.output_item.added", item={**item, "content": []}),
            dict(type="response.output_text.delta", delta="PONG"),
            dict(type="response.output_item.done", item=item),
            dict(type="response.completed", response=dict(id="r1", usage=usage)),
        ]:
            self.wfile.write(("event: " + event["type"] + "\ndata: " + json.dumps(event) + "\n\n").encode())
            self.wfile.flush()


def run_fixture(directory, binary, qemu, server):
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
    proc = subprocess.Popen([qemu, exe, "app-server"], cwd=directory, env=env,
                            stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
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

    try:
        call(1, "initialize", clientInfo=dict(name="codex_go_probe", title="Codex Go", version="0.1.0"))
        print('{"method":"initialized"}', file=proc.stdin, flush=True)
        assert call(2, "account/read").get("account") is None
        th = call(3, "thread/start", cwd=str(directory), approvalPolicy="untrusted",
                  sandbox="workspace-write")["thread"]["id"]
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
        signal.alarm(90)
        with TemporaryDirectory(dir=Path.cwd()) as tmp, ThreadingHTTPServer(("127.0.0.1", 0), Fixture) as server:
            server.calls = []
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                run_fixture(Path(tmp), data, args.qemu, server)
            finally:
                server.shutdown()
