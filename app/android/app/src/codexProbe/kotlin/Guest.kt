package io.github.xhzren.codexgo.probe

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.system.Os
import io.github.ccch1mneyyy.dsh_app.runtime.RuntimeManifest
import io.github.ccch1mneyyy.dsh_app.runtime.TarExtractor
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.DigestInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit

/** No fallback to an Android-host Codex: every probe uses the packaged PRoot command. */
class Guest(private val app: Context, private val status: (String) -> Unit) {
    private val manifest = RuntimeManifest.load(app)
    private val root = File(app.filesDir, "ubuntu")
    private val native = File(app.applicationInfo.nativeLibraryDir)
    private val temp = File(app.cacheDir, "proot-tmp")
    private val launch = manifest.raw.getJSONObject("launch").getJSONArray("command")

    private fun install() {
        if (root.exists()) {
            check(File(root, ".installed").readText() == manifest.runtimeVersion) {
                "镜像版本不同，未覆盖已有数据。请先备份测试内容。"
            }
            return
        }
        val stage = File(app.filesDir, "ubuntu.installing")
        // Only incomplete installer output can reside here. Never traverse symlinks on retry.
        if (stage.exists()) Files.walk(stage.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
        val image = manifest.archives.single()
        val download = manifest.raw.optJSONObject("codexDownload")
        val extra = if (download == null) 0L else download.getLong("bytes") + download.getLong("uncompressedBytes")
        check(app.filesDir.usableSpace > image.uncompressedBytes + extra + 96L * 1024 * 1024) { "请至少腾出 700 MB 空间" }
        check(stage.mkdir()) { "无法创建安装目录" }
        val digest = MessageDigest.getInstance("SHA-256")
        var last = -1
        app.assets.open("runtime/" + image.asset).use { raw ->
            TarExtractor(stage, cleanTarget = true) { bytes ->
                val pct = (bytes * 100 / image.bytes).toInt()
                if (pct > last) {
                    last = pct
                    status("正在解压 Ubuntu  ·  $pct%")
                }
            }.extract(DigestInputStream(raw, digest), image.asset)
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(hash == image.sha256) { "镜像校验失败" }
        if (download != null) {
            val archive = File(stage,"codex.tar.gz")
            val dir = File(stage,"codex-unpack")
            check(dir.mkdir())
            CodexDownload.fetch(download.getString("url"),archive,download.getLong("bytes"),
                download.getString("sha256"),status)
            status("校验并安装 Codex")
            archive.inputStream().use { TarExtractor(dir, cleanTarget = true) {}.extract(it,archive.name) }
            val exe = File(dir,"codex-aarch64-unknown-linux-musl")
            check(CodexDownload.sha256(exe) == manifest.raw.getString("codexSha256")) { "程序校验失败" }
            Os.rename(exe.path,File(stage,"usr/local/bin/codex").path)
            check(archive.delete() && dir.delete())
        }
        check(File(stage, "usr/local/bin/codex").canExecute()) { "容器内 Codex 文件不可执行" }
        File(stage, ".installed").writeText(manifest.runtimeVersion)
        Os.rename(stage.path, root.path)
    }

    // This add-on also runs on upgrades where install() returns immediately.
    private fun installCodeHost() {
        val digest = "0773310dbad6a13077377004ce94bef1d9861ea27b4bb4b94cd9bb9c0fed6fa8"
        val dir = File(root,"usr/local/bin")
        check(dir.canonicalPath == File(root.canonicalFile,"usr/local/bin").path)
        val exe = File(dir,"codex-code-mode-host")
        if (Files.isRegularFile(exe.toPath(), NOFOLLOW_LINKS) && exe.canExecute() &&
            exe.length() == 61925720L && CodexDownload.sha256(exe) == digest) return
        check(dir.usableSpace > 65L * 1024 * 1024) { "安装命令组件还需 65 MiB 空间" }
        val temp = File.createTempFile("host-", ".new", dir)
        try {
            app.assets.open(exe.name).use {
                CodexDownload.verifiedCopy(it,temp,61925720L,digest) {}
            }
            Os.chmod(temp.path, 493) // 0755
            Os.rename(temp.path,exe.path)
        } finally { temp.delete() }
    }

    private fun config(path: String, content: String) {
        val target = File(root, path)
        check(target.canonicalPath == target.absolutePath && Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS))
        val scratch = File.createTempFile("probe", ".new", target.parentFile)
        try {
            scratch.writeText(content)
            Os.rename(scratch.path, target.path)
        } finally { scratch.delete() }
    }

    private fun refreshDns() {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val servers = cm.getLinkProperties(cm.activeNetwork)?.dnsServers.orEmpty()
            .filterNot { it.isLinkLocalAddress }.sortedBy { it !is Inet4Address }.take(3)
        if (servers.isEmpty()) {
            status("未获取到 DNS，可联网后重新启动")
            return
        }
        config("etc/resolv.conf", servers.joinToString("") { "nameserver ${it.hostAddress}\n" } +
            "options timeout:3 attempts:2\n")
    }

    private fun writeCertificates() {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val encoder = Base64.getMimeEncoder(64, byteArrayOf(10))
        val bundle = buildString {
            for (alias in Collections.list(store.aliases())) {
                if (!alias.startsWith("system:")) continue
                appendLine("-----BEGIN CERTIFICATE-----")
                appendLine(encoder.encodeToString(store.getCertificate(alias).encoded))
                appendLine("-----END CERTIFICATE-----")
            }
        }
        check(bundle.isNotEmpty()) { "无法加载 Android 系统根证书" }
        config("etc/ssl/certs/ca-certificates.crt", bundle)
    }

    internal fun shell(command: String, files: ProjectFiles): Process {
        val project = files.root
        check(project.isDirectory && project.path == project.canonicalPath)
        return spawn(listOf("/usr/bin/timeout","-k","2","60","/bin/sh","-c",command), terminalCwd = files.cwd)
    }

    private fun spawn(command: List<String>, terminalCwd: String? = null): Process {
        fun expand(value: String) = value.replace("{ROOTFS}", root.canonicalPath)
            .replace("{TMP}", temp.absolutePath).replace("{NATIVE_LIB_DIR}", native.absolutePath)
        val args = manifest.launchArgv.map(::expand).toMutableList()
        if (Build.VERSION.SDK_INT < 29 && !File("/apex").exists()) {
            val i = args.indexOf("/apex")
            if (i > 0 && args[i-1] == "-b") args.subList(i-1,i+1).clear()
        }
        val terminal = terminalCwd != null
        if (terminalCwd != null) {
            val index = args.indexOf("--cwd=/root/project")
            check(index >= 0)
            args[index] = "--cwd=$terminalCwd"
            // Avoid exposing the normal login directory through the guest path.
            // PRoot is path translation, not a security boundary. Require approval in the UI.
            val mask = File(app.cacheDir,"terminal-codex")
            check(mask.isDirectory || mask.mkdir())
            args.addAll(args.indexOf("/usr/bin/env"), listOf("-b",mask.absolutePath + ":/root/.codex"))
            args.removeAll { it.startsWith("CODEX_HOME=") }
        }
        val builder = ProcessBuilder(args + command).directory(app.filesDir).redirectErrorStream(terminal)
        builder.environment().apply {
            clear()
            put("PATH", "/system/bin:/system/xbin")
            put("HOME", app.filesDir.path)
            put("TMPDIR", temp.path)
            put("ANDROID_ROOT", System.getenv("ANDROID_ROOT") ?: "/system")
            put("ANDROID_DATA", System.getenv("ANDROID_DATA") ?: "/data")
            manifest.launchEnv.forEach { (k,v) -> put(k,expand(v)) }
        }
        return builder.start()
    }

    fun start(): Process {
        status("检查 ARM64 运行环境")
        check(File(native, "libproot.so").canExecute()) { "PRoot 加载器不可用" }
        install()
        status("检查 Code Mode 命令组件")
        installCodeHost()
        temp.mkdirs()
        status("配置 DNS 和系统证书")
        refreshDns()
        writeCertificates()
        status("检查 Ubuntu、文件读写和 Codex")
        // This script is constant. No user input, model output or credential is logged.
        val probe = spawn(listOf("/bin/sh", "-ec",
            """cd /root/project
               test -r /etc/os-release
               p=$(mktemp)
               printf OK > "${'$'}p"
               test "$(cat "${'$'}p")" = OK
               rm "${'$'}p"
               exec /usr/local/bin/codex --version"""))
        try {
            val err = StringBuilder()
            val reader = kotlin.concurrent.thread(isDaemon = true) {
                runCatching { probe.errorStream.bufferedReader().forEachLine { if (err.length < 1400) err.appendLine(it) } }
            }
            check(probe.waitFor(45, TimeUnit.SECONDS)) { "PRoot 自检超时" }
            reader.join(500)
            val version = probe.inputStream.bufferedReader().readText().trim()
            if (probe.exitValue()!=0 || !version.contains(manifest.raw.getString("codexVersion"))) {
                throw IOException("PRoot 自检退出 ${probe.exitValue()} " + err.toString().take(600))
            }
            status("Ubuntu 读写通过 · codex-cli ${manifest.raw.getString("codexVersion")}")
        } finally { if (probe.isAlive) probe.destroyForcibly() }
        return spawn(List(launch.length()) { launch.getString(it) })
    }
}
