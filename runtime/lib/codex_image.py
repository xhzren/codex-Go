"""Build the arm64 test image with the same Ubuntu, archive and PRoot plumbing as the main app."""
import hashlib
import json
import os
from pathlib import Path
import sys
import tarfile
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parent))
import rtbuild as rt


def launch():
    template = rt.launch_template()
    args = template["argv"]
    # Retain the project's loader options and bind mounts. Use a fresh guest environment
    # with no DSH profile, guest patches, Node preload or port/token handshake.
    args = args[:args.index("-i") + 1]
    args[args.index("--cwd=/root")] = "--cwd=/root/project"
    args += ["HOME=/root", "USER=root", "LOGNAME=root", "SHELL=/bin/bash",
             "PATH=/usr/local/bin:/usr/bin:/bin", "LANG=C.UTF-8", "TMPDIR=/tmp",
             "CODEX_HOME=/root/.codex", "SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt",
             "TERM=dumb", "NO_COLOR=1"]
    return {"argv": args, "env": template["env"],
            "command": ["/usr/local/bin/codex", "app-server"]}


def build(base, codex, libs, dest, ubuntu, proot):
    entries = {}
    report = {"convertedHardlinks": [], "relativizedSymlinks": 0}
    rt.read_ubuntu(base, entries, report, lambda *_: None)
    with tarfile.open(codex, "r:gz") as archive:
        payload = archive.extractfile("codex-aarch64-unknown-linux-musl").read()
    sha = hashlib.sha256(payload).hexdigest()
    if sha != "fc56ff3620a5b77ec2514f989311e9fcfd5ecef297d2bd8586fa88fa39ee3511":
        raise ValueError("unexpected Codex binary")
    entries["usr/local/bin/codex"] = rt.Entry("file", 0o755, data=payload, origin="codex")
    for path in ("root/.codex", "root/project", "root/.l2s", "var/lib/dsh-app/empty",
                 "var/lib/dsh-app/shm", "etc/ssl/certs", "system", "apex", "tmp", "proc", "sys", "dev"):
        entries[path] = rt.Entry("dir", 0o1777 if path == "tmp" else 0o755, origin="overlay")
    for path, data in {"etc/hosts": b"127.0.0.1 localhost\n::1 localhost\n",
                       "etc/resolv.conf": b"", "etc/ssl/certs/ca-certificates.crt": b""}.items():
        entries[path] = rt.Entry("file", 0o644, data=data, origin="overlay")
    rt.normalize_tree(entries, report)
    for name, entry in entries.items():
        if entry.kind == "file" and entry.data.startswith(b"\x7fELF") and rt.Elf(entry.data).machine != 183:
            raise ValueError("wrong architecture: " + name)
    native = json.loads(Path(libs).read_text())
    if any(e["machine"] != "aarch64" for e in native.values()):
        raise ValueError("wrong PRoot architecture")
    online = os.getenv("CODEX_ONLINE") == "1"
    if online:
        del entries["usr/local/bin/codex"]
    archive = Path(dest) / "rootfs-arm64-v8a.tar.gz"
    info = rt.write_archive(entries, str(archive), SimpleNamespace(compress="gz", gzip_level=6, epoch=1767225600))
    manifest = dict(schema=1, abi="arm64-v8a", rootfs=archive.name, rootfsBytes=info["archiveBytes"],
                    rootfsSha256=info["archiveSha256"], uncompressedBytes=info["uncompressedBytes"],
                    runtimeVersion="codex-0.178.0-" + info["archiveSha256"][:12], entries=len(entries),
                    codexVersion="0.178.0", codexSha256=sha, ubuntuVersion=ubuntu, prootVersion=proot,
                    launch=launch(), jniLibs=native)
    if online:
        manifest["codexDownload"] = dict(
            url="https://github.com/openai/codex/releases/download/rust-v0.178.0/codex-aarch64-unknown-linux-musl.tar.gz",
            sha256="bb12c2b70cfbdddf9a3026799980a02657e91bf295a94a1490b54f760b869dea",
            bytes=125100268, uncompressedBytes=len(payload))
    (Path(dest) / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(manifest["runtimeVersion"], info["archiveBytes"], "bytes")


if __name__ == "__main__":
    build(*sys.argv[1:])
