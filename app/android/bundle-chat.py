"""Pack the offline UI. Only the exact bundled JavaScript is executable."""
import base64
import hashlib
import sys
import tarfile
from pathlib import Path

deps, src, out = map(Path, sys.argv[1:])
web = src / "chat"
parts = []
for library, version, files in [
    ("markdown-it", "14.1.1", ["dist/markdown-it.min.js"]),
    ("prismjs", "1.30.0", ["components/prism-" + n + ".min.js" for n in
                            "core markup css clike javascript typescript python bash json java kotlin go rust sql".split()]),
]:
    with tarfile.open(deps / f"{library}-{version}.tgz") as t:
        (out / f"{library}-LICENSE").write_bytes(t.extractfile("package/LICENSE").read())
        for f in files:
            parts.append(t.extractfile("package/" + f).read().decode())
parts.append((web / "workspace.js").read_text())
parts.append((web / "insights.js").read_text())
parts.append((web / "chat.js").read_text())
script = "\n;\n".join(parts).replace("\r\n", "\n").replace("\r", "\n")
assert "</script" not in script.lower()
digest = base64.b64encode(hashlib.sha256(script.encode()).digest()).decode()
page = (web / "chat.html").read_text()
page = page.replace("@@STYLE@@", (web / "chat.css").read_text())
page = page.replace("@@HASH@@", digest).replace("@@SCRIPT@@", script)
(out / "chat.html").write_text(page)
