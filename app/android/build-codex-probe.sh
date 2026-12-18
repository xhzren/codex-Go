#!/usr/bin/env bash
# Linux x86_64, Java 21, Android SDK platform/build-tools 35.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
src=app/android/app/src/codexProbe
shared=app/android/app/src/main/kotlin/io/github/ccch1mneyyy/dsh_app/runtime
rt=runtime/.work/codex-out/arm64-v8a
out=runtime/.work/probe-apk
keys="${PROBE_KEYS:-$out/keys}"
suffix=""
if [[ "${CODEX_ONLINE:-0}" == 1 ]]; then
    rt=runtime/.work/codex-online/arm64-v8a
    out="$out/online"
    suffix="-online"
fi
deps=runtime/.cache/probe
mkdir -p "$deps" "$out"
if [[ "${1:-}" != --reuse-image ]]; then
    CODEX_PROBE=1 bash runtime/build-runtime.sh arm64-v8a
fi
fetch() {
    if [[ ! -f "$deps/$1" ]]; then
        curl -fsSL --retry 2 "$2" -o "$deps/$1.part"
        mv "$deps/$1.part" "$deps/$1"
    fi
    echo "$3  $deps/$1" | sha256sum -c -
}
fetch code-host-0.178.0.tar.gz https://github.com/openai/codex/releases/download/rust-v0.178.0/codex-code-mode-host-aarch64-unknown-linux-musl.tar.gz 44d094d45a2d73605ff7fce26c67b6b38499194a7585e3eebadc2f2fd26e1518
fetch markdown-it-14.1.1.tgz https://registry.npmjs.org/markdown-it/-/markdown-it-14.1.1.tgz 26ae94d662cc6ccfde9a36660e281fed0e363470ff7e532127a313d7a4437f15
fetch prismjs-1.30.0.tgz https://registry.npmjs.org/prismjs/-/prismjs-1.30.0.tgz ac16a9106a28c53b6a6313993c816a3a02525fdfefd7614fc1703df915a9fc11
python3 -I app/android/bundle-chat.py "$deps" "$src" "$out"
fetch kotlin.zip https://github.com/JetBrains/kotlin/releases/download/v2.1.21/kotlin-compiler-2.1.21.zip 1ba08a8b45da99339a0601134cc037b54cf85e9bc0edbe76dcbd27c2d684a977
fetch r8.jar https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.8.34/r8-8.8.34.jar 84f28f3934f983af27939460e6b7b5e617530bcf8d61d9f72bb035b6819ec900
fetch xz.jar https://repo.maven.apache.org/maven2/org/tukaani/xz/1.10/xz-1.10.jar 95c63c1a55b22dd6453890a419cc1a640f790bbf7d8ae82db1e30aefefb08888
[[ -x "$deps/kotlinc/bin/kotlinc" ]] || unzip -qo "$deps/kotlin.zip" -d "$deps"
b="${BUILD_TOOLS:-${ANDROID_HOME:-}/build-tools/35.0.0}"
android="${ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-35/android.jar}"
[[ -f "$android" && -x "$b/d8" ]] || { echo 'Set ANDROID_HOME or BUILD_TOOLS and ANDROID_JAR' >&2; exit 1; }
"$deps/kotlinc/bin/kotlinc" -jvm-target 1.8 -classpath "$android:$deps/xz.jar" \
    "$shared"/{RuntimeManifest,EngineUpgrade,TarExtractor,ParallelXZInputStream}.kt \
    "$src"/kotlin/*.kt -d "$out/probe.jar"
java -cp "$deps/r8.jar" com.android.tools.r8.D8 --lib "$android" --min-api 28 --output "$out" "$out/probe.jar" "$deps/xz.jar" "$deps/kotlinc/lib/kotlin-stdlib.jar"
"$b/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$b/aapt2" link -o "$out/base.apk" --manifest "$src/AndroidManifest.xml" -I "$android" "$out/res.zip"
python3 - "$rt" "$src" "$out" <<'PY'
from pathlib import Path
import sys,zipfile,shutil,tarfile
rt,src,out=map(Path,sys.argv[1:])
shutil.copyfile(out/'base.apk',out/'package.zip')
with zipfile.ZipFile(out/'package.zip','a') as z:
    z.write(out/'classes.dex','classes.dex',zipfile.ZIP_DEFLATED)
    z.write(out/'chat.html','assets/chat.html',zipfile.ZIP_DEFLATED)
    for name in ('markdown-it-LICENSE','prismjs-LICENSE'):
        z.write(out/name,'assets/runtime/licenses/'+name)
    z.write(src/'assets/terminal.json','assets/terminal.json')
    # Install the upstream sibling binary independently of the immutable Ubuntu image.
    with tarfile.open('runtime/.cache/probe/code-host-0.178.0.tar.gz','r:gz') as t:
        host_entry = zipfile.ZipInfo('assets/codex-code-mode-host')
        host_entry.compress_type = zipfile.ZIP_DEFLATED
        with t.extractfile('codex-code-mode-host-aarch64-unknown-linux-musl') as host, z.open(host_entry,'w') as dest:
            shutil.copyfileobj(host,dest)
    for file in sorted((rt/'assets').rglob('*')):
        if file.is_file():z.write(file,file.relative_to(rt))
    for file in sorted((rt/'jniLibs').rglob('*.so')):
        z.write(file,'lib/'+str(file.relative_to(rt/'jniLibs')),zipfile.ZIP_DEFLATED)
    z.write('LICENSE','assets/runtime/licenses/Codex-Go-AGPL.txt')
    for name in ['COPYRIGHT.txt','LICENSE.txt','NOTICE.txt']:
        z.write(Path('runtime/.cache/probe/kotlinc/license')/name,'assets/runtime/licenses/Kotlin-'+name)
    for file in sorted((src/'licenses').glob('*')):
        z.write(file,'assets/runtime/licenses/'+file.name)
PY
"$b/zipalign" -f 4 "$out/package.zip" "$out/aligned.apk"
mkdir -p "$keys"
if [[ ! -f "$keys/sign.p12" ]]; then
    openssl rand -hex 32 > "$keys/pass"
    keytool -genkeypair -keystore "$keys/sign.p12" -storepass:file "$keys/pass" -alias codexgo \
        -keyalg RSA -keysize 3072 -dname 'CN=Codex Go Test' -validity 3650
fi
apk="$out/Codex-Go-0.2.0-alpha.1-arm64$suffix.apk"
"$b/apksigner" sign --ks "$keys/sign.p12" --ks-pass file:"$keys/pass" --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out "$apk" "$out/aligned.apk"
"$b/apksigner" verify --verbose --print-certs "$apk"
(cd "$out"; sha256sum "$(basename "$apk")" > SHA256SUMS.txt)
