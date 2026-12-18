package io.github.xhzren.codexgo.probe

import org.json.JSONObject
import java.io.Closeable
import java.util.concurrent.Executors
import kotlin.concurrent.thread

internal fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    pairs.forEach { (k,v) -> put(k,v ?: JSONObject.NULL) }
}

/** All RPC state and callbacks live on the UI thread. Pipes have independent readers. */
internal class Rpc(
    private val process: Process,
    private val dispatch: (() -> Unit) -> Unit,
    private val later: (Long, () -> Unit) -> Unit,
    private val event: (JSONObject) -> Unit,
    private val failure: (String) -> Unit
) : Closeable {
    private val queue = Executors.newSingleThreadExecutor()
    private val pending = mutableMapOf<Int,(JSONObject) -> Unit>()
    private var seq = 0
    @Volatile private var closed = false
    @Volatile private var category = "进程退出"

    fun start() {
        thread(name = "codex-err", isDaemon = true) {
            runCatching {
                process.errorStream.bufferedReader().forEachLine { line ->
                    // Never retain arbitrary stderr. It can contain credentials.
                    when {
                        "Permission denied" in line -> category = "访问被拒绝"
                        "ptrace" in line -> category = "PRoot 跟踪失败"
                        "No such file" in line -> category = "缺少程序或文件"
                        "panicked" in line -> category = "Codex 内部错误"
                    }
                }
            }
        }
        thread(name = "codex-out", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val m = JSONObject(line)
                        dispatch {
                            if (!closed) {
                                if (m.has("method")) event(m)
                                else pending.remove(m.optInt("id",-1))?.invoke(m)
                            }
                        }
                    }
                }
            } catch (_: Exception) { category = "Codex 输出异常" }
            dispatch { if (!closed) failure(category) }
        }
    }

    fun send(message: JSONObject) {
        if (closed) return
        val line = (message.toString() + "\n").toByteArray()
        queue.execute {
            try { process.outputStream.apply { write(line); flush() } }
            catch (_: Exception) { dispatch { if (!closed) failure("请求管道已关闭") } }
        }
    }

    fun call(method: String, params: JSONObject = obj(), done: (JSONObject) -> Unit) =
        request(method,params,false,done)

    // A failed account or model lookup must not tear down a running turn.
    fun optional(method: String, params: JSONObject, done: (JSONObject) -> Unit) =
        request(method,params,true,done)

    private fun request(method: String, params: JSONObject, optional: Boolean, done: (JSONObject) -> Unit) {
        if (closed) return
        val id = ++seq
        pending[id] = done
        send(obj("id" to id,"method" to method,"params" to params))
        later(if (optional) 15000L else 45000L) {
            val waiting = pending.remove(id)
            if (waiting != null && !closed) {
                if (optional) waiting(obj("error" to obj("code" to -1)))
                else failure("$method 超时，未重发")
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        pending.clear()
        queue.shutdownNow()
        thread(isDaemon = true) {
            process.destroy()
            runCatching { process.outputStream.close() }
            if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }
}
