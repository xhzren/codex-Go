package io.github.xhzren.codexgo.probe

import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Only the signed manifest supplies the URL and hash. Verify before passing bytes to tar. */
internal object CodexDownload {
    fun fetch(url: String, dest: File, size: Long, sha: String, status: (String) -> Unit) {
        status("从 OpenAI 官方 GitHub 下载 Codex · 约 119 MiB")
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 45000
            connection.setRequestProperty("Accept-Encoding","identity")
            check(connection.responseCode == 200) { "GitHub 下载失败 · HTTP ${connection.responseCode}" }
            connection.inputStream.use { stream ->
                verifiedCopy(stream,dest,size,sha) { status("下载 Codex  ·  $it%") }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun verifiedCopy(stream: InputStream, dest: File, size: Long, sha: String, progress: (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        var last = -1
        dest.outputStream().buffered().use { out ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                total += n
                check(total <= size) { "Codex 下载大小异常" }
                digest.update(buffer,0,n)
                out.write(buffer,0,n)
                val pct = (total * 100 / size).toInt()
                if (pct != last) { progress(pct); last = pct }
            }
        }
        check(total == size && hex(digest) == sha) { "Codex 下载不完整或校验失败" }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer,0,n)
            }
        }
        return hex(digest)
    }

    private fun hex(hash: MessageDigest) = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}
