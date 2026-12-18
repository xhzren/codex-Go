package io.github.xhzren.codexgo.probe

import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One foreground process. Tool output is intentionally bounded before crossing RPC. */
internal class TerminalJob(private val spawn: (String) -> Process) {
    data class Result(val exit: Int, val output: String)

    @Volatile private var process: Process? = null
    @Volatile private var stopped = false

    fun stop() {
        stopped = true
        process?.destroyForcibly()
    }

    fun run(command: String, timeoutSeconds: Long = 65): Result {
        if (stopped) return Result(130,"已停止")
        return try {
            val child = spawn(command)
            process = child
            if (stopped) child.destroyForcibly()
            child.outputStream.close()
            val data = ByteArrayOutputStream()
            val reader = thread(isDaemon = true, name = "terminal-output") {
                runCatching {
                    child.inputStream.use { input ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            val space = LIMIT + 1 - data.size()
                            if (space > 0) data.write(buf,0,minOf(n,space))
                        }
                    }
                }
            }
            val finished = child.waitFor(timeoutSeconds,TimeUnit.SECONDS)
            if (!finished) child.destroyForcibly()
            reader.join(1500)
            val bytes = data.toByteArray()
            val text = String(bytes,0,minOf(LIMIT,bytes.size),Charsets.UTF_8) +
                if (bytes.size > LIMIT || reader.isAlive) "\n[输出已截断]" else ""
            when {
                stopped -> Result(130,"已停止")
                !finished -> Result(124,"命令超时\n$text")
                else -> Result(child.exitValue(),text)
            }
        } catch (e: Exception) {
            Result(-1,"终端进程异常 · ${e.javaClass.simpleName}")
        } finally {
            process?.let { if (it.isAlive) it.destroyForcibly() }
            process = null
        }
    }

    companion object {
        private const val LIMIT = 16 * 1024
        const val CHECK = "pwd && uname -m && ls -la >/dev/null && " +
            "/usr/local/bin/codex-code-mode-host --help >/dev/null && printf 'CODEX_GO_OK\\n'"

        // Never show an approval for invisible control characters or a truncated script.
        fun reviewable(command: String): Boolean =
            command.isNotBlank() && command.length <= 4096 && command.none {
                (it.isISOControl() && it != '\n' && it != '\t') ||
                    it.category == CharCategory.FORMAT || it.category == CharCategory.SURROGATE
            }
    }
}
