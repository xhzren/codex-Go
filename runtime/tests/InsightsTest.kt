package io.github.xhzren.codexgo.probe

import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Replaces the Android WebView only for this JVM test.
internal class ProbeView {
    val emitted = mutableListOf<Pair<String, JSONObject>>()
    fun emit(event: String, data: JSONObject) { emitted.add(event to data) }
}

fun main() {
    val ui = ProbeView()
    val metrics = Insights(ui)
    val events = LinkedBlockingQueue<() -> Unit>()
    val timers = mutableListOf<() -> Unit>()
    val failures = mutableListOf<String>()
    val process = ProcessBuilder("python3","-I","-u","-c","""
import json, sys
for line in sys.stdin:
    q = json.loads(line)
    if q['method'] == 'ignore':
        continue
    if q['method'] == 'model/list':
        result = dict(data=[dict(model='test',defaultReasoningEffort='medium',
                                supportedReasoningEfforts=[dict(reasoningEffort='medium')])])
    else:
        w = dict(usedPercent=37, windowDurationMins=300, resetsAt=1800000000)
        snapshot = dict(limitId='codex', primary=w, secondary=None, credits={'balance':'private'})
        result = dict(rateLimits=snapshot, rateLimitsByLimitId={'codex':snapshot},accountId='private')
    print(json.dumps(dict(id=q['id'],result=result)))
""").start()
    val rpc = Rpc(process,{ events.add(it) },{ _,cb -> timers.add(cb) },{ error("unexpected event") },{ failures.add(it) })
    fun receive() = checkNotNull(events.poll(5,TimeUnit.SECONDS)).invoke()
    try {
        rpc.start()
        var timeout = false
        rpc.optional("ignore",obj()) { timeout = it.has("error") }
        timers.last().invoke()
        check(timeout && failures.isEmpty())
        metrics.limits(rpc)
        receive()
        val out = ui.emitted.last().second
        val windows = out.getJSONArray("windows")
        check(windows.length() == 1 && windows.getJSONObject(0).getInt("used") == 37)
        check("private" !in out.toString() && !out.has("accountId"))
        metrics.models(rpc)
        receive()
        metrics.choose(obj("model" to "test","effort" to "unsupported"))
        check(obj().apply(metrics::applyTo).length() == 0)
        metrics.choose(obj("model" to "test","effort" to "medium"))
        check(obj().apply(metrics::applyTo).getString("effort") == "medium")
        metrics.started("turn1")
        check(obj().apply(metrics::applyTo).length() == 0)
        val stats = obj("inputTokens" to 50,"outputTokens" to 10,"totalTokens" to 60)
        val update = obj("turnId" to "other","tokenUsage" to obj("last" to stats,"total" to stats))
        metrics.usage(update)
        check(ui.emitted.last().second.str("kind") == "start")
        metrics.usage(update.put("turnId","turn1"))
        check(ui.emitted.last().second.getJSONObject("last").getInt("total") == 60)
        metrics.tool("exit",0)
        metrics.finished(obj("id" to "turn1","status" to "completed"))
        val count = ui.emitted.size
        metrics.limits(rpc)
        metrics.reset(account = true)
        receive()
        check(ui.emitted.size == count && failures.isEmpty())
        println("PASS: optional timeout, model validation, quota sanitization, duplicate windows and stale responses")
    } finally { rpc.close() }
}
