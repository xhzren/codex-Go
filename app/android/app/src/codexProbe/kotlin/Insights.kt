package io.github.xhzren.codexgo.probe

import org.json.JSONArray
import org.json.JSONObject

/** Account reads are optional. Never put an account ID, raw RPC result or error in the renderer. */
internal class Insights(private val ui: ProbeView) {
    private var generation = 0
    private var loadingLimits = false
    private var loadingModels = false
    private val available = mutableMapOf<String,Set<String>>()
    private var choice: Pair<String,String>? = null
    private var model = ""
    private var effort = ""
    private var active = ""

    fun reset(account: Boolean = false) {
        model = ""
        effort = ""
        choice = null
        active = ""
        if (account) {
            generation++
            loadingModels = false
            loadingLimits = false
            available.clear()
        }
    }

    fun thread(result: JSONObject) {
        model = result.str("model")
        effort = result.str("reasoningEffort")
        showModel()
    }

    private fun showModel() {
        ui.emit("modelInfo",obj("model" to (choice?.first ?: model),"effort" to (choice?.second ?: effort),
            "pending" to (choice != null)))
    }

    fun choose(p: JSONObject) {
        val name = p.str("model")
        val level = p.str("effort")
        if (name.isEmpty()) choice = null
        else if (available[name]?.contains(level) == true) choice = name to level
        else return ui.emit("toast",obj("text" to "请选择可用模型和推理强度"))
        showModel()
        ui.emit("toast",obj("text" to if (choice == null) "已取消待应用设置" else "下次发送时生效"))
    }

    fun applyTo(args: JSONObject) {
        choice?.let { (name,level) -> args.put("model",name).put("effort",level) }
    }

    fun started(id: String) {
        active = id
        choice?.let { (name,level) ->
            model = name
            effort = level
            choice = null
            showModel()
        }
        ui.emit("meter",obj("kind" to "start","model" to model,"effort" to effort))
    }

    fun reroute(p: JSONObject) {
        if (active.isEmpty() || p.str("turnId") != active || p.str("toModel").isEmpty()) return
        ui.emit("meter",obj("kind" to "reroute","model" to p.str("toModel")))
    }

    fun tool(status: String, exit: Int? = null) {
        if (active.isNotEmpty()) ui.emit("meter",obj("kind" to "terminal","status" to status,"exit" to exit))
    }

    private fun counts(data: JSONObject) = obj("input" to data.optLong("inputTokens"),
        "cached" to data.optLong("cachedInputTokens"),"output" to data.optLong("outputTokens"),
        "reasoning" to data.optLong("reasoningOutputTokens"),"total" to data.optLong("totalTokens"))

    fun usage(p: JSONObject) {
        val usage = p.optJSONObject("tokenUsage") ?: return
        val total = usage.optJSONObject("total") ?: return
        if (active.isNotEmpty() && p.str("turnId") != active) return
        ui.emit("meter",obj("kind" to "usage","total" to counts(total),
            "last" to if (active.isNotEmpty()) usage.optJSONObject("last")?.let(::counts) else null))
    }

    fun finished(turn: JSONObject) {
        if (active.isEmpty() || active != turn.str("id")) return
        ui.emit("meter",obj("kind" to "finish","status" to turn.str("status"),
            "ms" to (turn.opt("durationMs") as? Number)))
        active = ""
    }

    fun models(client: Rpc) {
        if (loadingModels) return
        loadingModels = true
        val epoch = generation
        val rows = JSONArray()
        val indexed = mutableMapOf<String,Set<String>>()
        fun page(cursor: String?) {
            val args = obj("limit" to 100,"includeHidden" to false)
            if (cursor != null) args.put("cursor",cursor)
            client.optional("model/list",args) { response ->
                if (epoch != generation) return@optional
                val r = response.optJSONObject("result")
                val list = r?.optJSONArray("data") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val m = list.optJSONObject(i) ?: continue
                    val name = m.str("model")
                    val options = m.optJSONArray("supportedReasoningEfforts") ?: continue
                    val levels = (0 until options.length()).mapNotNull { j ->
                        options.optJSONObject(j)?.str("reasoningEffort")?.takeIf { it.isNotEmpty() }
                    }.toSet()
                    if (name.isBlank() || name in indexed || m.optBoolean("hidden") || levels.isEmpty()) continue
                    indexed[name] = levels
                    rows.put(obj("name" to name,"levels" to JSONArray(levels),
                        "level" to m.str("defaultReasoningEffort"),"default" to m.optBoolean("isDefault")))
                }
                val next = r?.str("nextCursor").orEmpty()
                if (next.isNotEmpty() && next != cursor && list.length() > 0 && rows.length() < 500)
                    return@optional page(next)
                loadingModels = false
                available.clear()
                available.putAll(indexed)
                ui.emit("catalog",obj("rows" to rows))
            }
        }
        page(null)
    }

    fun limits(client: Rpc) {
        if (loadingLimits) return
        loadingLimits = true
        val epoch = generation
        client.optional("account/rateLimits/read",obj("excludeResetCreditDetails" to true)) { response ->
            if (epoch != generation) return@optional
            loadingLimits = false
            val result = response.optJSONObject("result")
            val windows = JSONArray()
            val seen = mutableSetOf<String>()
            fun collect(snapshot: JSONObject?, key: String) {
                if (snapshot == null) return
                val id = snapshot.str("limitId").ifBlank { key }
                for (kind in listOf("primary","secondary")) {
                    val window = snapshot.optJSONObject(kind) ?: continue
                    val used = window.opt("usedPercent") as? Number ?: continue
                    if (!seen.add("$id/$kind")) continue
                    windows.put(obj("bucket" to id,"kind" to kind,"used" to used,
                        "minutes" to (window.opt("windowDurationMins") as? Number),
                        "reset" to (window.opt("resetsAt") as? Number)))
                }
            }
            val groups = result?.optJSONObject("rateLimitsByLimitId")
            groups?.keys()?.forEach { raw ->
                val key = raw.toString()
                collect(groups.optJSONObject(key),key)
            }
            collect(result?.optJSONObject("rateLimits"),"codex")
            ui.emit("limits",obj("windows" to windows,"failed" to (result == null),
                "time" to System.currentTimeMillis(),"allowed" to (result?.opt("ordinaryUsageAllowed") as? Boolean)))
        }
    }
}
