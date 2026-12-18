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
import android.widget.EditText
import java.io.File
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
    private var modeDialog: AlertDialog? = null
    private var mode = ApprovalMode.ASK
    private val patches = mutableMapOf<String,String>()
    private var session: String? = null
    private var turn: String? = null
    private var usage = ""
    private val insights by lazy { Insights(ui) }
    private val workspace by lazy { Workspace(this,ui,::projectChanged) }
    private val cwd get() = workspace.current.cwd
    private fun config(selected: ApprovalMode = mode) =
        selected.configure(JSONObject(toolConfig.replace("/root/project",cwd)).put("cwd",cwd),turn = false)

    private fun setMode(next: ApprovalMode) {
        modeDialog?.dismiss()
        modeDialog = null
        mode = next
        ui.emit("approvalMode",obj("mode" to next.key,"label" to next.label))
    }

    private fun chooseMode(key: String) {
        val next = ApprovalMode.values().find { it.key == key } ?: return
        if (modeDialog != null || !logged || busy || turn != null || approval != null) return
        if (next != ApprovalMode.FULL) return setMode(next)
        val selected = session
        val project = cwd
        val client = rpc
        val dialog = AlertDialog.Builder(this).setTitle("开启完全访问权限？")
            .setMessage("仅当前会话生效。Codex 可以不经逐次确认执行命令、联网、修改或删除本应用能访问的文件，包括其他项目。命令输出可能发给模型。\n\n不会授予新的安卓权限。切换会话、项目或重启后恢复「请求批准」。仅在信任任务和项目时开启。")
            .setNegativeButton("取消",null)
            .setPositiveButton("确认开启") { _,_ ->
                if (logged && !busy && turn == null && client === rpc && selected == session && project == cwd)
                    setMode(next)
            }.create()
        modeDialog = dialog
        dialog.setOnDismissListener { if (modeDialog === dialog) modeDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
    }

    private lateinit var conversations: Conversations
    private val prefs by lazy { getSharedPreferences("history",MODE_PRIVATE) }
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ProbeView(this,::action)
        conversations = Conversations(ui,cwd)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode in 301..302) workspace.result(requestCode,if (resultCode == RESULT_OK) data?.data else null)
    }

    private fun projectChanged() {
        setMode(ApprovalMode.ASK)
        session?.let { rpc?.call("thread/unsubscribe",obj("threadId" to it)) {} }
        session = null
        insights.reset()
        usage = ""
        conversations.reset()
        conversations = Conversations(ui,cwd)
        terminal = "未测试"
        ui.emit("clear",obj("project" to workspace.current.id))
        ui.state("已切换项目",cwd)
        restore()
    }

    private fun restore() {
        val last = prefs.getString(workspace.lastKey,null)
        val client = rpc
        if (logged && last != null && client != null) {
            lock(true)
            conversations.find(client,last) { found ->
                if (found) resume(last) else lock(false)
            }
        } else lock(false)
    }

    @Deprecated("WebView panels handle the back button first")
    override fun onBackPressed() = ui.back()

    private fun action(p: JSONObject) {
        val id = p.str("id")
        val client = rpc
        when (p.str("action")) {
            "ready" -> if (!ready) {
                ready = true
                workspace.publish()
                if (File(filesDir,"ubuntu/.installed").isFile) boot() else lock(false)
            }
            "copy" -> {
                val text = p.str("text")
                if (text.length <= 200000 && runCatching { copy(text) }.isSuccess)
                    ui.emit("toast",obj("text" to "已复制"))
                else ui.note("复制失败，请选择较短的文本")
            }
            "diagnostics" -> diagnostics()
            "limits" -> if (logged && client != null) insights.limits(client)
            "models" -> if (logged && client != null) insights.models(client)
            "chooseModel" -> if (logged && !busy) insights.choose(p)
            "list" -> if (client != null && logged) conversations.list(client,p)
            "older" -> if (client != null && logged && session == id && p.str("cursor").isNotEmpty()) {
                conversations.page(client,id,p.str("cursor")) { page ->
                    if (session == id) {
                        if (page != null) ui.emit("history",page)
                        else {
                            ui.emit("olderFailed")
                            ui.note("读取历史失败，请重试")
                        }
                    }
                }
            }
            "stop" -> {
                val active = turn ?: return
                if (stopping) return
                stopping = true
                job?.stop()
                ui.state("正在停止","等待本轮结束")
                lock(true)
                call("turn/interrupt",obj("threadId" to session,"turnId" to active)) {}
            }
            "workspace" -> if ((!busy && !workspace.working) || p.str("op") == "storage") workspace.handle(p)
            else -> if (!busy && !workspace.working) when (p.str("action")) {
                "approvalMode" -> chooseMode(p.str("mode"))
                "account" -> account()
                "check" -> if (client != null) checkShell()
                "shutdown" -> disconnect("已手动停止，可重新启动")
                "restart" -> { disconnect("正在重启"); boot() }
                "send" -> sendText(p.str("text"))
                "new" -> if (logged) newSession()
                "open","rename","delete" -> if (logged && client != null && id in conversations.titles) {
                    when (p.str("action")) {
                        "open" -> if (session != id) resume(id)
                        "rename" -> edit(client,id,false)
                        "delete" -> edit(client,id,true)
                    }
                }
            }
        }
    }

    private fun account() {
        when {
            rpc == null -> boot()
            logged -> AlertDialog.Builder(this).setMessage("退出当前 ChatGPT 账号？容器中的文件和会话记录会保留，本页草稿将清空。")
                .setNegativeButton("取消",null).setPositiveButton("退出") { _,_ ->
                    lock(true)
                    call("account/logout") {
                        setMode(ApprovalMode.ASK)
                        select(null)
                        prefs.edit().clear().apply()
                        logged = false
                        insights.reset(account = true)
                        conversations.reset()
                        ui.emit("clear",obj("forget" to true))
                        readAccount()
                    }
                }.show()
            loginId != null -> pendingLogin()
            else -> login()
        }
    }

    private fun edit(client: Rpc, id: String, delete: Boolean) {
        val old = conversations.titles[id] ?: return
        val dialog = AlertDialog.Builder(this).setNegativeButton("取消",null)
        val input = EditText(this).apply {
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(100))
            setText(old)
            selectAll()
        }
        if (delete) dialog.setTitle("永久删除会话？").setMessage("「$old」的本机聊天记录将无法恢复。项目文件会保留。")
        else dialog.setTitle("重命名会话").setView(input)
        dialog.setPositiveButton(if (delete) "删除" else "保存") { _,_ ->
            if (client !== rpc || !logged || busy) return@setPositiveButton
            val name = input.text.toString().trim()
            if (!delete && name.isEmpty()) return@setPositiveButton ui.note("标题不能为空")
            val params = obj("threadId" to id)
            if (!delete) params.put("name",name)
            lock(true)
            call(if (delete) "thread/delete" else "thread/name/set",params) {
                conversations.reset()
                if (delete) {
                    if (session == id) newSession(unsubscribe = false)
                    ui.emit("forget",obj("id" to id))
                } else {
                    conversations.titles[id] = name
                    if (session == id) ui.emit("title",obj("id" to id,"title" to name))
                }
                ui.emit("toast",obj("text" to if (delete) "已删除会话" else "已保存标题"))
                lock(false)
            }
        }.show()
    }

    private fun select(id: String?, unsubscribe: Boolean = true) {
        val previous = session
        session = id
        prefs.edit().putString(workspace.lastKey,id).apply()
        usage = ""
        if (unsubscribe && previous != null && previous != id)
            rpc?.call("thread/unsubscribe",obj("threadId" to previous)) {}
    }

    private fun newSession(unsubscribe: Boolean = true) {
        insights.reset()
        setMode(ApprovalMode.ASK)
        select(null,unsubscribe)
        ui.emit("clear")
        ui.state("已准备新会话","发送第一条消息后保存")
        lock(false)
    }

    private fun resume(id: String) {
        val client = rpc ?: return
        lock(true)
        ui.state("正在恢复会话","仅加载本机历史")
        val args = config(ApprovalMode.ASK).apply {
            remove("dynamicTools") // Only thread/start accepts these. Codex persists the original tool definitions.
            put("threadId",id)
            put("excludeTurns",true)
            put("cwd",cwd)
        }
        call("thread/resume",args) { result ->
            if (result.optJSONObject("thread")?.str("id") != id) {
                ui.note("会话编号不匹配，已取消打开")
                lock(false)
                return@call
            }
            conversations.page(client,id) { page ->
                if (page != null) {
                    setMode(ApprovalMode.ASK)
                    select(id)
                    insights.reset()
                    ui.emit("clear",obj("id" to id,"title" to conversations.titles[id]))
                    insights.thread(result)
                    ui.emit("history",page)
                    ui.state("会话已恢复","本机工作区 · $cwd")
                } else {
                    client.call("thread/unsubscribe",obj("threadId" to id)) {}
                    ui.note("无法载入历史，请重试")
                    ui.state("历史加载失败",cwd)
                }
                lock(false)
            }
        }
    }

    private fun lock(value: Boolean) {
        busy = value
        val label = when {
            rpc == null -> if (value) "启动中" else "启动容器"
            logged -> "退出账号"
            loginId != null -> "继续登录"
            else -> "登录 ChatGPT"
        }
        ui.controls(label,rpc != null,logged,busy,turn != null,stopping)
    }

    private fun clearLogin() {
        loginDialog?.dismiss()
        loginDialog = null
        loginUrl = null
        loginId = null
    }

    private fun disconnect(reason: String) {
        setMode(ApprovalMode.ASK)
        patches.clear()
        rpc?.close()
        rpc = null
        guest = null
        stopJob()
        clearLogin()
        approval?.dismiss()
        approval = null
        logged = false
        insights.reset(account = true)
        session = null
        turn = null
        usage = ""
        conversations.reset()
        ui.emit("clear",obj("forget" to true))
        ui.state("容器已停止",reason)
        stage = reason
        lock(false)
    }

    private fun boot() {
        lock(true)
        ui.state("正在启动","正在准备本机 Ubuntu 容器")
        ui.emit("clear",obj("forget" to true))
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
                    val message = "$stage\n${it.message?.take(620) ?: it.javaClass.simpleName}"
                    lastIssue = category(it.message.orEmpty())
                    disconnect("$stage · ${it.javaClass.simpleName}")
                    ui.note(message)
                    return@runOnUiThread
                }
                guest = container
                workspace.publish()
                stage = "app-server 初始化"
                val client = Rpc(process,{ fn -> runOnUiThread { fn() } },
                    { ms,fn -> handler.postDelayed({fn()},ms) },::event,::disconnect)
                rpc = client
                client.start()
                call("initialize",obj("capabilities" to obj("experimentalApi" to true),"clientInfo" to obj("name" to "codex_go_probe",
                    "title" to "Codex Go","version" to "0.4.0-alpha.2"))) {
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
            val wasLogged = logged
            logged = it.optJSONObject("account")?.optString("type") == "chatgpt"
            if (logged) {
                clearLogin()
                ui.state("ChatGPT 已登录",usage.ifEmpty { "本机 Codex 已连接 · $cwd" })
                if (!wasLogged) return@call restore()
            } else ui.state("容器运行中",if (loginId == null) "请在系统浏览器登录，发送消息会使用 Codex 额度" else "请在浏览器完成登录后返回")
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
        val files = workspace.current
        val current = TerminalJob { container.shell(it,files) }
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
            insights.tool("denied")
            ui.note("已拒绝命令，未执行。")
            respond(false,"User declined the command. Do not retry.")
        }
        fun runApproved() {
            approval = null
            if (!active() || job != null) {
                respond(false,"Turn no longer active.")
            } else {
                insights.tool("started")
                ui.state("正在执行命令","Ubuntu · 最长 60 秒")
                ui.emit("command",obj("running" to true,"command" to command,"status" to "执行中","output" to ""))
                execute(command) { result ->
                    insights.tool("exit",result.exit)
                    val text = "Exit code: ${result.exit}\n${result.output}"
                    ui.emit("command",obj("command" to command,"status" to "退出 ${result.exit}","output" to text))
                    ui.state("Codex 正在处理","终端退出码 ${result.exit}")
                    respond(result.exit == 0,text)
                }
            }
        }
        if (mode.automatic(command)) return runApproved()
        val dialog = AlertDialog.Builder(this).setTitle("允许在 Ubuntu 中执行一次？")
            .setMessage("起始目录 $cwd\n此命令可访问工作区外的应用文件和网络，输出会发送给模型。只允许你理解的命令。\n\n$command")
            .setNegativeButton("拒绝") { _,_ -> decline() }
            .setOnCancelListener { decline() }
            .setPositiveButton("允许一次") { _,_ ->
                runApproved()
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
        approval = dialog
    }

    private fun sendText(raw: String) {
        val text = raw.trim()
        if (!logged || busy || modeDialog != null || text.isEmpty()) return
        if (runCatching { workspace.current.root }.isFailure) {
            ui.note("项目目录不可用，请切换项目")
            return
        }
        lock(true)
        ui.state("正在发送","每轮只提交本次输入")
        fun startTurn(id: String) {
            if (session != id) {
                select(id)
                ui.emit("title",obj("id" to id,"title" to text.take(60)))
            }
            ui.note(text,true)
            val input = JSONArray().put(obj("type" to "text","text" to text))
            val args = obj("threadId" to id,"input" to input)
            mode.configure(args,turn = true)
            insights.applyTo(args)
            call("turn/start",args) {
                turn = it.optJSONObject("turn")?.optString("id")
                turn?.let(insights::started)
                ui.state("Codex 正在处理","等待回复或操作确认")
                lock(true)
            }
        }
        session?.let { startTurn(it) } ?: call("thread/start",config()) {
            val id = it.optJSONObject("thread")?.str("id")
            if (id.isNullOrEmpty()) disconnect("没有收到线程 ID") else {
                insights.thread(it)
                startTurn(id)
            }
        }
    }

    private fun request(m: JSONObject,method: String,p: JSONObject) {
        val id = m.get("id")
        val client = rpc ?: return
        fun reply(result: JSONObject) = client.send(obj("id" to id,"result" to result))
        when (method) {
            "item/tool/call" -> terminalRequest(p,::reply)
            "item/commandExecution/requestApproval","item/fileChange/requestApproval","item/permissions/requestApproval" -> {
                val grant = method == "item/permissions/requestApproval"
                val file = method == "item/fileChange/requestApproval"
                val permissions = p.optJSONObject("permissions")
                fun active() = logged && !stopping && turn != null && job == null &&
                    p.str("threadId") == session && p.str("turnId") == turn && rpc === client
                fun decide(allow: Boolean) {
                    val yes = allow && active()
                    if (grant) reply(obj("permissions" to (if (yes) permissions else obj()),"scope" to "turn"))
                    else reply(obj("decision" to if (yes) "accept" else "decline"))
                }
                if (!active() || approval != null) return decide(false)
                val command = p.str("command")
                val network = p.optJSONObject("networkApprovalContext")
                val details = when {
                    grant -> permissions?.toString(2)
                    file -> patches[p.str("itemId")]
                    command.isNotBlank() || network != null ->
                        listOfNotNull(command,network?.toString(2),p.optJSONObject("additionalPermissions")?.toString(2)).joinToString("\n")
                    else -> null
                }
                if (details.isNullOrBlank() || details.length > 16000 ||
                    (file && p.str("grantRoot").isNotEmpty()) ||
                    (command.isNotBlank() && !TerminalJob.reviewable(command))) {
                    ui.note("无法完整核对操作或授权范围，已拒绝。")
                    return decide(false)
                }
                // A remaining server request is never a generic grant for future commands.
                val dialog = AlertDialog.Builder(this)
                    .setTitle(if (grant) "允许本轮使用这些权限？" else if (file) "允许本次文件修改？" else "允许本次操作？")
                    .setMessage("请核对范围，可能涉及工作区外的文件或网络。\n${p.str("cwd")}\n$details")
                    .setNegativeButton("拒绝") { _,_ -> approval = null; decide(false) }
                    .setPositiveButton(if (grant) "允许本轮" else "允许一次") { _,_ -> approval = null; decide(true) }
                    .setOnCancelListener { approval = null; decide(false) }.show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
                approval = dialog
            }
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
        val patch = p.optJSONObject("item")
        if (patch?.str("type") == "fileChange" && turn != null && p.str("turnId") == turn) {
            val id = patch.str("id")
            if (method == "item/started" && id.isNotEmpty()) {
                val changes = patch.optJSONArray("changes")
                if (changes != null && changes.length() > 0) patches[id] = changes.toString(2)
            } else if (method == "item/completed") patches.remove(id)
        }
        when (method) {
            "item/started" -> when (p.optJSONObject("item")?.str("type")) {
                "reasoning" -> ui.state("正在思考","等待回复")
                "agentMessage" -> ui.state("正在回复","接收消息中")
                "dynamicToolCall" -> ui.state("准备调用工具","请核对命令")
            }
            "item/agentMessage/delta" -> ui.delta(p.optString("delta"))
            "item/completed" -> {
                val item = p.optJSONObject("item") ?: return
                when (item.optString("type")) {
                    "agentMessage" -> ui.complete(item.optString("text"))
                    "commandExecution" -> ui.note("命令 · ${item.optString("status")} · ${item.optInt("exitCode",-1)}")
                }
            }
            "model/rerouted" -> insights.reroute(p)
            "thread/tokenUsage/updated" -> {
                insights.usage(p)
                val total = p.optJSONObject("tokenUsage")?.optJSONObject("total") ?: return
                usage = "累计 token  输入 ${total.optLong("inputTokens")}  其中缓存 ${total.optLong("cachedInputTokens")}  输出 ${total.optLong("outputTokens")}"
                ui.emit("usage",obj("text" to usage,"short" to "${total.optLong("inputTokens")+total.optLong("outputTokens")} tokens"))
                if (!busy) ui.state("会话就绪",usage)
            }
            "turn/completed" -> {
                val result = p.optJSONObject("turn") ?: return
                if (turn != null && result.optString("id") != turn) return
                patches.clear()
                insights.finished(result)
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
        val report = "Codex Go 0.4.0-alpha.2 · Android ${Build.VERSION.SDK_INT} · ${Build.SUPPORTED_ABIS.firstOrNull()}\n" +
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
        findViewById<android.view.ViewGroup>(android.R.id.content).removeAllViews()
        modeDialog?.dismiss()
        ui.destroy()
        super.onDestroy()
    }
}
