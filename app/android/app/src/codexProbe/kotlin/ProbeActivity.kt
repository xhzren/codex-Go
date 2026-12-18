package io.github.xhzren.codexgo.probe

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class ProbeActivity : Activity() {
    private lateinit var ui: ProbeView
    private val handler = Handler(Looper.getMainLooper())
    private var rpc: Rpc? = null
    private var guest: Guest? = null
    private var job: TerminalJob? = null
    private var stopping = false
    private val toolConfig by lazy { assets.open("terminal.json").bufferedReader().use { it.readText() } }
    private var stage = "尚未启动"
    private var terminal = "未测试"
    private var lastIssue = "无"
    private var busy = false
    private var logged = false
    private var loginUrl: Uri? = null
    private var loginId: String? = null
    private var loginDialog: AlertDialog? = null
    private var approval: AlertDialog? = null
    private var session: String? = null
    private var turn: String? = null
    private var usage = ""
    private val cwd = "/root/project"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ProbeView(this)
        ui.note("请预留 800 MB。在线包仅在首次安装时下载 Codex，覆盖更新会复用已安装的版本。先启动容器，再检查终端。登录使用系统浏览器，发送消息会使用你的 Codex 额度。请只用临时测试文件。")
        ui.action.setOnClickListener {
            when {
                rpc == null -> boot()
                logged -> AlertDialog.Builder(this).setMessage("退出当前 ChatGPT 账号并清空本页对话？容器中的文件和会话记录会保留。")
                    .setNegativeButton("取消",null).setPositiveButton("退出") { _,_ ->
                        lock(true)
                        call("account/logout") {
                            newSession()
                            readAccount()
                        }
                    }.show()
                loginId != null -> pendingLogin()
                else -> login()
            }
        }
        ui.info.setOnClickListener { diagnostics() }
        ui.tools.setOnClickListener { checkShell() }
        ui.reset.setOnClickListener { newSession() }
        ui.submit.setOnClickListener {
            val id = turn
            if (id != null) {
                stopping = true
                job?.stop()
                ui.stateButton(ui.submit,"停止中",false)
                call("turn/interrupt",obj("threadId" to session, "turnId" to id)) {}
            } else sendText()
        }
        lock(false)
    }

    private fun newSession() {
        session = null
        usage = ""
        ui.clear()
        ui.state("已准备新会话","下一条消息将新建 Codex 线程")
        lock(false)
    }

    private fun lock(value: Boolean) {
        busy = value
        val label = when {
            rpc == null -> if (value) "启动中" else "启动容器"
            logged -> "退出账号"
            loginId != null -> "继续登录"
            else -> "登录 ChatGPT"
        }
        ui.stateButton(ui.action,label,!busy)
        ui.stateButton(ui.tools,"检查终端",rpc != null && !busy)
        ui.stateButton(ui.reset,"新会话",session != null && !busy)
        ui.stateButton(ui.submit,if(turn != null) "停止" else "发送",logged && (!busy || turn != null))
        ui.message.isEnabled = logged && !busy
    }

    private fun clearLogin() {
        loginDialog?.dismiss()
        loginDialog = null
        loginUrl = null
        loginId = null
    }

    private fun disconnect(reason: String) {
        rpc?.close()
        rpc = null
        guest = null
        stopJob()
        clearLogin()
        approval?.dismiss()
        approval = null
        logged = false
        session = null
        turn = null
        usage = ""
        ui.complete()
        ui.state("容器已停止",reason)
        stage = reason
        lock(false)
    }

    private fun boot() {
        lock(true)
        ui.clear()
        terminal = "未测试"
        lastIssue = "无"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = applicationContext
        thread(name = "ubuntu-boot") {
            val result = runCatching {
                Guest(app) { s -> runOnUiThread {
                    if (!isDestroyed) {
                        stage = s
                        ui.state("启动本机容器",s)
                    }
                } }.let { it to it.start() }
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) {
                    result.getOrNull()?.second?.destroy()
                    return@runOnUiThread
                }
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val (container,process) = result.getOrElse {
                    ui.note("$stage\n${it.message?.take(620) ?: it.javaClass.simpleName}")
                    lastIssue = category(it.message.orEmpty())
                    disconnect("$stage · ${it.javaClass.simpleName}")
                    return@runOnUiThread
                }
                guest = container
                ui.note(stage)
                stage = "app-server 初始化"
                val client = Rpc(process,{ fn -> runOnUiThread { fn() } },
                    { ms,fn -> handler.postDelayed({fn()},ms) },::event,::disconnect)
                rpc = client
                client.start()
                call("initialize",obj("capabilities" to obj("experimentalApi" to true),"clientInfo" to obj("name" to "codex_go_probe",
                    "title" to "Codex Go","version" to "0.1.0"))) {
                    client.send(obj("method" to "initialized"))
                    stage = "Ubuntu / Codex / app-server 通过"
                    readAccount()
                }
            }
        }
    }

    private fun call(method: String, params: JSONObject = obj(), done: (JSONObject) -> Unit) {
        rpc?.call(method,params) { response ->
            val err = response.optJSONObject("error")
            if (err != null) {
                val reason = "$method · ${err.optInt("code")} · ${category(err.optString("message"))}"
                lastIssue = reason
                if (method == "turn/interrupt") stopping = false
                if (method == "initialize" || method == "account/read") disconnect(reason)
                else {
                    ui.state("请求失败",reason)
                    ui.note(reason)
                    lock(turn != null)
                }
            } else done(response.optJSONObject("result") ?: obj())
        }
    }

    private fun category(raw: String): String {
        val s = raw.lowercase()
        return when {
            "ptrace" in s -> "PRoot 跟踪失败"
            "code-mode host" in s -> "Code Mode 组件启动失败"
            "no such file" in s -> "缺少程序或文件"
            "sandbox" in s || "bwrap" in s || "bubblewrap" in s || "namespace" in s -> "Linux 沙箱不可用"
            "dns" in s || "resolve" in s -> "DNS 解析失败"
            "cert" in s || "tls" in s -> "证书或 TLS 异常"
            "401" in s || "unauthorized" in s -> "请重新登录"
            "403" in s || "forbidden" in s -> "服务拒绝访问"
            "429" in s || "usage_limit" in s -> "请求受限或额度不足"
            "connect" in s || "timeout" in s || "network" in s -> "网络连接异常"
            "permission" in s || "not permitted" in s -> "系统权限限制"
            else -> "服务未完成请求"
        }
    }

    private fun readAccount() {
        lock(true)
        call("account/read") {
            logged = it.optJSONObject("account")?.optString("type") == "chatgpt"
            if (logged) {
                clearLogin()
                ui.state("ChatGPT 已登录",usage.ifEmpty { "本机 Codex 已连接 · $cwd" })
            } else ui.state("容器运行中",if (loginId == null) "未登录 · 可先检查终端" else "请在浏览器完成登录后返回")
            lock(false)
        }
    }

    private fun login() {
        ui.state("正在打开 ChatGPT 登录页","请在 OpenAI 官方网页完成登录")
        lock(true)
        call("account/login/start",obj("type" to "chatgpt")) { result ->
            val id = result.optString("loginId")
            val url = Uri.parse(result.optString("authUrl"))
            // The CLI owns PKCE, state verification and the loopback listener.
            // Never forward an arbitrary URL from the guest to an Android intent.
            if (result.optString("type") != "chatgpt" || id.isBlank() ||
                url.scheme != "https" || url.encodedAuthority != "auth.openai.com" ||
                url.encodedPath != "/oauth/authorize" ||
                url.getQueryParameters("redirect_uri") != listOf("http://127.0.0.1:1455/auth/callback")) {
                ui.state("登录地址无效","未打开浏览器，请重新登录")
                if (id.isNotBlank()) call("account/login/cancel",obj("loginId" to id)) {}
            } else {
                loginId = id
                loginUrl = url
                openBrowser()
            }
            lock(false)
        }
    }

    private fun openBrowser() {
        val url = loginUrl ?: return
        ui.state("等待 ChatGPT 登录","请在此手机的浏览器中登录，完成后返回应用")
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW,url).addCategory(Intent.CATEGORY_BROWSABLE))
        }.onFailure {
            ui.state("无法打开浏览器","请启用系统浏览器后点「继续登录」")
        }
    }

    private fun pendingLogin() {
        val id = loginId ?: return
        loginDialog = AlertDialog.Builder(this).setTitle("继续登录 ChatGPT")
            .setMessage("请在同一部手机上完成登录。账号和密码只需在 OpenAI 官方网页输入。")
            .setPositiveButton("打开浏览器") { _,_ -> openBrowser() }
            .setNeutralButton("检查登录") { _,_ -> readAccount() }
            .setNegativeButton("取消登录") { _,_ ->
                clearLogin()
                lock(true)
                call("account/login/cancel",obj("loginId" to id)) { readAccount() }
            }.show()
    }

    override fun onResume() {
        super.onResume()
        if (loginId != null && !busy) readAccount()
    }

    private fun copy(value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Codex Go",value))
    }

    private fun stopJob() {
        job?.stop()
        job = null
        stopping = false
    }

    private fun execute(command: String, done: (TerminalJob.Result) -> Unit) {
        val container = guest ?: return
        val current = TerminalJob(container::shell)
        job = current
        thread(name = "ubuntu-terminal") {
            val result = current.run(command)
            runOnUiThread {
                if (job !== current || isDestroyed) return@runOnUiThread
                job = null
                done(result)
            }
        }
    }

    private fun checkShell() {
        lock(true)
        ui.state("检查终端","正在验证 Ubuntu 命令和 Code Mode 组件")
        execute(TerminalJob.CHECK) { result ->
            val out = result.output.trim()
            val exit = result.exit
            val ok = exit == 0 && out.endsWith("CODEX_GO_OK") && cwd in out && "aarch64" in out
            terminal = if (ok) "通过 · Ubuntu 和 Code Mode" else "退出 $exit · ${category(out)}"
            ui.state("终端检查",terminal)
            ui.note(if (ok) out else "$terminal\n${out.take(520)}")
            lock(false)
        }
    }

    private fun terminalRequest(p: JSONObject, reply: (JSONObject) -> Unit) {
        fun respond(ok: Boolean, text: String) {
            val item = obj("type" to "inputText","text" to text)
            reply(obj("success" to ok,"contentItems" to JSONArray().put(item)))
        }
        val command = p.optJSONObject("arguments")?.opt("command") as? String
        fun active() = !stopping && turn != null && logged && guest != null &&
            p.optString("threadId") == session && p.optString("turnId") == turn
        if (!active() || approval != null || job != null || p.optString("tool") != "android_terminal" ||
            !p.isNull("namespace") || command == null || !TerminalJob.reviewable(command)) {
            respond(false,"Command not accepted. Use one reviewable command at a time, up to 4096 characters.")
            return
        }
        fun decline() {
            approval = null
            ui.note("已拒绝命令，未执行。")
            respond(false,"User declined the command. Do not retry.")
        }
        val dialog = AlertDialog.Builder(this).setTitle("允许在 Ubuntu 中执行一次？")
            .setMessage("起始目录 $cwd\n此命令可访问工作区外的应用文件和网络，输出会发送给模型。只允许你理解的命令。\n\n$command")
            .setNegativeButton("拒绝") { _,_ -> decline() }
            .setOnCancelListener { decline() }
            .setPositiveButton("允许一次") { _,_ ->
                approval = null
                if (!active() || job != null) {
                    respond(false,"Turn no longer active.")
                } else {
                    ui.state("正在执行命令","Ubuntu · 最长 60 秒")
                    ui.note("$cwd\n$command")
                    execute(command) { result ->
                        val text = "Exit code: ${result.exit}\n${result.output}"
                        ui.note(text)
                        ui.state("Codex 正在处理","终端退出码 ${result.exit}")
                        respond(result.exit == 0,text)
                    }
                }
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
        approval = dialog
    }

    private fun sendText() {
        val text = ui.message.text.toString().trim()
        if (!logged || busy || text.isEmpty()) return
        lock(true)
        ui.state("正在发送","每轮只提交本次输入")
        fun startTurn(id: String) {
            session = id
            ui.message.text.clear()
            ui.note(text,true)
            val input = JSONArray().put(obj("type" to "text","text" to text))
            call("turn/start",obj("threadId" to id,"input" to input)) {
                turn = it.optJSONObject("turn")?.optString("id")
                ui.state("Codex 正在处理","等待回复或操作确认")
                lock(true)
            }
        }
        session?.let { startTurn(it) } ?: call("thread/start",JSONObject(toolConfig).put("cwd",cwd)) {
            val id = it.optJSONObject("thread")?.optString("id")
            if (id.isNullOrEmpty()) disconnect("没有收到线程 ID") else startTurn(id)
        }
    }

    private fun request(m: JSONObject,method: String,p: JSONObject) {
        val id = m.get("id")
        val client = rpc ?: return
        fun reply(result: JSONObject) = client.send(obj("id" to id,"result" to result))
        when (method) {
            "item/tool/call" -> terminalRequest(p,::reply)
            "item/commandExecution/requestApproval","item/fileChange/requestApproval" -> {
                val command = p.optString("command","")
                // This build cannot review patches. Never grant a write exception blindly.
                if (stopping || job != null || approval != null || method.contains("fileChange") || command.isBlank() ||
                    p.optString("threadId") != session || p.optString("turnId") != turn) {
                    reply(obj("decision" to "decline"))
                    ui.note("已拒绝无法预览的操作或额外写入权限。")
                    return
                }
                fun decide(value: String) {
                    approval = null
                    reply(obj("decision" to value))
                }
                approval = AlertDialog.Builder(this).setTitle("允许本次命令？")
                    .setMessage("可能超出工作区沙箱，请核对命令。\n${p.optString("cwd")}\n\n$command")
                    .setNegativeButton("拒绝") { _,_ -> decide("decline") }
                    .setPositiveButton("允许一次") { _,_ -> decide("accept") }
                    .setOnCancelListener { decide("decline") }.show()
            }
            "item/permissions/requestApproval" -> reply(obj("permissions" to obj(),"scope" to "turn"))
            else -> client.send(obj("id" to id,"error" to obj("code" to -32601,"message" to "Unsupported request")))
        }
    }

    private fun event(m: JSONObject) {
        val method = m.optString("method")
        val p = m.optJSONObject("params") ?: obj()
        if (m.has("id")) return request(m,method,p)
        if (method == "account/login/completed" && loginId != null && p.optString("loginId") == loginId) {
            clearLogin()
            if (!p.optBoolean("success")) {
                lastIssue = "登录未完成 · ${category(p.optString("error"))}"
                ui.note(lastIssue)
            }
            readAccount()
            return
        }
        if (session == null || p.optString("threadId") != session) return
        when (method) {
            "item/agentMessage/delta" -> ui.delta(p.optString("delta"))
            "item/completed" -> {
                val item = p.optJSONObject("item") ?: return
                when (item.optString("type")) {
                    "agentMessage" -> ui.complete(item.optString("text"))
                    "commandExecution" -> ui.note("命令 · ${item.optString("status")} · ${item.optInt("exitCode",-1)}")
                }
            }
            "thread/tokenUsage/updated" -> {
                val total = p.optJSONObject("tokenUsage")?.optJSONObject("total") ?: return
                usage = "累计 token  输入 ${total.optLong("inputTokens")}  其中缓存 ${total.optLong("cachedInputTokens")}  输出 ${total.optLong("outputTokens")}"
                if (!busy) ui.state("会话就绪",usage)
            }
            "turn/completed" -> {
                val result = p.optJSONObject("turn") ?: return
                if (turn != null && result.optString("id") != turn) return
                val status = result.optString("status")
                ui.complete()
                turn = null
                stopJob()
                approval?.dismiss()
                approval = null
                if (status == "failed") {
                    lastIssue = "本轮失败 · ${category(result.optJSONObject("error")?.optString("message").orEmpty())}"
                    ui.note(lastIssue)
                }
                ui.state(when(status) { "completed" -> "回复完成"; "interrupted" -> "已停止"; else -> "本轮失败" },
                    usage.ifEmpty { "未收到用量统计" })
                lock(false)
            }
        }
    }

    private fun diagnostics() {
        val report = "Codex Go α3 · Android ${Build.VERSION.SDK_INT} · ${Build.SUPPORTED_ABIS.firstOrNull()}\n" +
            "Ubuntu 24.04.5 · Codex 0.178.0\n$stage\n终端 $terminal\nChatGPT 登录 $logged\n最近错误 $lastIssue"
        val dialog = AlertDialog.Builder(this).setTitle("本机诊断").setMessage(report)
            .setPositiveButton("复制") { _,_ ->
                copy(report)
                Toast.makeText(this,"已复制诊断",Toast.LENGTH_SHORT).show()
            }.setNegativeButton("关闭",null)
        if (rpc != null && !busy) dialog.setNeutralButton("停止容器") { _,_ -> disconnect("手动停止") }
        dialog.show()
    }

    override fun onDestroy() {
        stopJob()
        handler.removeCallbacksAndMessages(null)
        rpc?.close()
        clearLogin()
        approval?.dismiss()
        super.onDestroy()
    }
}
