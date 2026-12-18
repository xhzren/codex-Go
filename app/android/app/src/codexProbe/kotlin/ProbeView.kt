package io.github.xhzren.codexgo.probe

import android.annotation.SuppressLint
import android.app.Activity
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/** Single packaged page. The renderer has no login URLs, RPC access or command approval API. */
@SuppressLint("SetJavaScriptEnabled")
internal class ProbeView(private val app: Activity, onAction: (JSONObject) -> Unit) {
    private val web = WebView(app)
    private var state = obj()
    private var status = "尚未启动"
    private var detail = "首次安装请预留 800 MB，启动后将下载 Codex。"
    private var closed = false

    init {
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            javaScriptCanOpenWindowsAutomatically = false
            domStorageEnabled = false
            javaScriptEnabled = true
            setSupportMultipleWindows(false)
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        web.addJavascriptInterface(object {
            @JavascriptInterface fun post(raw: String) {
                val action = runCatching { JSONObject(raw) }.getOrNull() ?: return
                app.runOnUiThread { if (!closed && !app.isFinishing) onAction(action) }
            }
        }, "Native")
        app.setContentView(web)
        val html = app.assets.open("chat.html").bufferedReader().use { it.readText() }
        web.loadDataWithBaseURL("https://appassets.androidplatform.net/",html,"text/html","UTF-8",null)
    }

    fun emit(event: String, data: JSONObject = obj()) {
        if (closed) return
        val json = JSONObject.quote(data.toString()).replace("\u2028","\\u2028").replace("\u2029","\\u2029")
        web.evaluateJavascript("window.receive(${JSONObject.quote(event)},JSON.parse($json))",null)
    }

    fun state(title: String, description: String) {
        status = title
        detail = description
        emit("state",state.put("status",status).put("detail",detail))
    }

    fun controls(action: String, online: Boolean, logged: Boolean, busy: Boolean, running: Boolean, stopping: Boolean) {
        state = obj("action" to action,"online" to online,"logged" to logged,"busy" to busy,
            "running" to running,"stopping" to stopping,"status" to status,"detail" to detail)
        emit("state",state)
    }

    fun note(text: String, user: Boolean = false) = emit(if (user) "user" else "notice",obj("text" to text))
    fun delta(text: String) = emit("delta",obj("text" to text))
    fun complete(text: String = "") = emit("complete",obj("text" to text))
    fun back() {
        web.evaluateJavascript("window.backPanel && window.backPanel()") {
            if (!closed && it != "true") app.moveTaskToBack(true)
        }
    }
    fun destroy() {
        closed = true
        web.removeJavascriptInterface("Native")
        web.destroy()
    }
}
