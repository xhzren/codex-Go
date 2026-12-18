package io.github.xhzren.codexgo.probe

import org.json.JSONArray
import org.json.JSONObject

internal fun JSONObject.str(key: String) = opt(key) as? String ?: ""

private fun JSONObject.children(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

/** Only IDs returned by account-scoped local history may be selected by the page. */
internal class Conversations(private val ui: ProbeView, private val cwd: String) {
    val titles = mutableMapOf<String,String>()
    private var serial = 0
    private val shown = mutableSetOf<String>()
    private var titleCursor: String? = null
    private var textCursor: String? = null

    fun reset() {
        titles.clear()
        serial++
    }

    private fun filters() = obj("currentAccountOnly" to true,"limit" to 40,"sortKey" to "updated_at",
        "sourceKinds" to JSONArray(listOf("appServer","cli","vscode")))

    private fun row(t: JSONObject, snippet: String = ""): JSONObject? {
        val id = t.str("id")
        if (id.isEmpty() || t.str("cwd") != cwd) return null
        val title = t.str("name").ifBlank { t.str("preview").trim().take(60) }.ifBlank { "未命名会话" }
        titles[id] = title
        return obj("id" to id,"title" to title,"time" to t.optLong("updatedAt"),"snippet" to snippet.take(140))
    }

    fun find(client: Rpc, id: String, done: (Boolean) -> Unit) {
        val params = filters().put("cwd",cwd).put("includedThreadIds",JSONArray().put(id))
        client.call("thread/list",params) { response ->
            val match = response.optJSONObject("result")?.children("data")?.find { it.str("id") == id }
            done(match != null && row(match) != null)
        }
    }

    fun list(client: Rpc, p: JSONObject) {
        val token = ++serial
        val query = p.str("query").take(512)
        val append = p.str("cursor").isNotEmpty()
        if (!append) {
            shown.clear()
            titleCursor = ""
            textCursor = if (query.isBlank()) null else ""
        }
        val rows = mutableMapOf<String,JSONObject>()
        var error = ""
        fun publish() {
            val sorted = rows.values.sortedByDescending { it.optLong("time") }.filter { shown.add(it.str("id")) }
            ui.emit("threads",obj("request" to p.optInt("request"),"rows" to JSONArray(sorted),
                "append" to append,"error" to error,"next" to if (titleCursor != null || textCursor != null) "more" else ""))
        }
        fun fetch(full: Boolean) {
            if (serial != token) return
            val cursor = if (full) textCursor else titleCursor
            if (cursor == null) {
                if (!full) return fetch(true)
                publish()
                return
            }
            val args = filters()
            if (!full) args.put("cwd",cwd)
            if (query.isNotEmpty()) args.put("searchTerm",query)
            if (cursor.isNotEmpty()) args.put("cursor",cursor)
            client.call(if (full) "thread/search" else "thread/list",args) { response ->
                if (serial != token) return@call
                val result = response.optJSONObject("result")
                if (result == null) error = if (full) "无法搜索正文" else "无法读取会话"
                result?.children("data")?.forEach { item ->
                    val t = item.optJSONObject("thread") ?: item
                    row(t,item.str("snippet"))?.let { rows[t.str("id")] = it }
                }
                val next = result?.str("nextCursor")?.ifEmpty { null }
                if (full) textCursor = next else titleCursor = next
                // Finish this page before following either cursor.
                if (!full && textCursor != null) fetch(true)
                else publish()
            }
        }
        fetch(false)
    }

    fun page(client: Rpc, id: String, cursor: String = "", done: (JSONObject?) -> Unit) {
        val args = obj("threadId" to id,"sortDirection" to "desc","itemsView" to "full","limit" to 12)
        if (cursor.isNotEmpty()) args.put("cursor",cursor)
        client.call("thread/turns/list",args) { response ->
            val result = response.optJSONObject("result") ?: return@call done(null)
            val rows = JSONArray()
            for (turn in result.children("data").asReversed()) {
                for (item in turn.children("items")) {
                    when (item.str("type")) {
                        "userMessage" -> rows.put(obj("role" to "user",
                            "text" to item.children("content").joinToString("\n") { it.str("text") }))
                        "agentMessage" -> rows.put(obj("role" to "assistant","text" to item.str("text")))
                        "dynamicToolCall" -> if (item.str("tool") == "android_terminal") {
                            val out = item.children("contentItems").joinToString("\n") { it.str("text") }
                            rows.put(obj("role" to "command","text" to out,
                                "command" to item.optJSONObject("arguments")?.str("command"),
                                "status" to if (out.startsWith("Exit code: ")) "退出 " + out.lineSequence().first().drop(11)
                                else item.str("status")))
                        }
                        "commandExecution" -> rows.put(obj("role" to "command","command" to item.str("command"),
                            "status" to item.str("status"),"text" to item.str("aggregatedOutput")))
                    }
                }
                when (turn.str("status")) {
                    "failed" -> rows.put(obj("role" to "note","text" to "本轮失败"))
                    "interrupted" -> rows.put(obj("role" to "note","text" to "已停止"))
                }
            }
            done(obj("rows" to rows,"older" to cursor.isNotEmpty(),"next" to result.str("nextCursor")))
        }
    }
}
