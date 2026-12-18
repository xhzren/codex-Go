package io.github.xhzren.codexgo.probe

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import android.widget.EditText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

internal class Workspace(
    private val app: Activity,
    private val ui: ProbeView,
    private val switched: () -> Unit
) {
    private val prefs = app.getSharedPreferences("projects",Activity.MODE_PRIVATE)
    private val ubuntu = File(app.filesDir,"ubuntu")
    private fun project(id: String) = ProjectFiles(ubuntu,id) { Os.lstat(it.path).st_nlink == 1L }
    var current = project(prefs.getString("active","default") ?: "default")
        private set
    val lastKey get() = if (current.id == "default") "last" else "last-${current.id}"
    private val labels = mutableMapOf("default" to "默认项目").apply {
        prefs.all.forEach { (k,v) -> if (k.startsWith("label-") && v is String) put(k.removePrefix("label-"),v) }
    }
    private var pendingPath: String? = null
    private var scanning = false
    var working = false
        private set

    fun publish() {
        val rows = JSONArray()
        for ((id,label) in labels) rows.put(obj("id" to id,"label" to label,"cwd" to project(id).cwd))
        ui.emit("projects",obj("id" to current.id,"label" to labels[current.id],"cwd" to current.cwd,
            "installed" to File(ubuntu,".installed").isFile,"rows" to rows))
    }

    private fun toast(s: String) = ui.emit("toast",obj("text" to s))
    private fun failure(t: Throwable) {
        val message = when (t) {
            is IllegalArgumentException, is IllegalStateException -> t.message
            is java.nio.file.FileAlreadyExistsException -> "已有同名文件，未覆盖"
            is SecurityException -> "无权访问所选文件"
            else -> null
        }
        toast(message ?: "操作失败，请检查文件、权限和剩余空间")
    }

    private fun select(id: String) {
        check(id in labels)
        val next = project(id)
        next.root // verify before changing the selection
        if (id == current.id) return
        current = next
        prefs.edit().putString("active",id).apply()
        switched()
        publish()
        toast("已切换到 ${labels[id]}")
    }

    private fun prompt(title: String, previous: String = "", accept: (String) -> Unit) {
        val field = EditText(app).apply {
            setSingleLine()
            setText(previous)
            selectAll()
        }
        val dialog = AlertDialog.Builder(app).setTitle(title).setView(field)
            .setNegativeButton("取消",null).setPositiveButton("确定",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = field.text.toString().trim()
            runCatching {
                require(name.isNotEmpty() && name.length <= 160) { "请输入 1 至 160 个字符" }
                accept(name)
                dialog.dismiss()
            }.onFailure { field.error = it.message ?: "请换一个名称" }
        }
    }

    private fun label(id: String?) {
        if (id != null && id !in labels) return
        prompt(if (id == null) "新建项目" else "重命名项目",labels[id].orEmpty()) { value ->
            require(value.length <= 36 && value.none { it.isISOControl() || it.category == CharCategory.FORMAT || it in "/\\" }) {
                "请输入不含斜线的项目名，最多 36 个字符"
            }
            require(labels.none { (k,v) -> k != id && v.equals(value,true) }) { "已有同名项目" }
            val key = id ?: "p" + UUID.randomUUID().toString().takeLast(12)
            if (id == null) project(key).createProject()
            labels[key] = value
            prefs.edit().putString("label-$key",value).apply()
            if (id == null) select(key) else publish()
        }
    }

    private fun scan() {
        if (scanning) return
        scanning = true
        val files = current
        thread(name = "storage-size") {
            val sizes = runCatching { files.storage() }.getOrNull()
            app.runOnUiThread {
                scanning = false
                if (!app.isDestroyed) {
                    if (files !== current) scan()
                    else ui.emit("storage",obj("project" to sizes?.first,"ubuntu" to sizes?.second,
                        "free" to app.filesDir.usableSpace))
                }
            }
        }
    }

    private fun work(task: () -> JSONObject) {
        if (working) return
        working = true
        ui.emit("fileBusy",obj("value" to true))
        thread(name = "project-files") {
            val result = runCatching(task)
            app.runOnUiThread {
                working = false
                if (app.isDestroyed || app.isFinishing) return@runOnUiThread
                ui.emit("fileBusy",obj("value" to false))
                result.onSuccess { ui.emit("files",it) }.onFailure(::failure)
            }
        }
    }

    private fun listing(path: String, offset: Int = 0, message: String = ""): JSONObject {
        val list = current.entries(path)
        val rows = JSONArray()
        list.drop(offset).take(200).forEach {
            rows.put(obj("name" to it.name,"kind" to it.kind,"size" to it.size))
        }
        return obj("path" to path,"rows" to rows,"offset" to offset,"count" to list.size,"message" to message)
    }

    fun handle(p: JSONObject) {
        val op = p.str("op")
        if (op == "storage") return scan()
        if (p.str("project") != current.id || working || pendingPath != null) return
        val path = p.str("path")
        val name = p.str("name")
        runCatching {
            when (op) {
                "createProject" -> label(null)
                "renameProject" -> label(p.str("id"))
                "select" -> select(p.str("id"))
                "list" -> work { listing(path,p.optInt("offset").coerceAtLeast(0)) }
                "read" -> work {
                    val doc = current.read(path,name)
                    obj("path" to path,"file" to name,"text" to doc.text,"revision" to doc.revision)
                }
                "save" -> work {
                    current.save(path,name,p.getString("text"),p.str("revision"))
                    listing(path,message = "已保存")
                }
                "file","dir" -> prompt(if (op == "dir") "新建文件夹" else "新建文件") { value ->
                    work {
                        current.create(path,value,op == "dir")
                        if (op == "dir") listing(path,message = "已创建文件夹")
                        else obj("path" to path,"file" to value,"text" to "","revision" to current.read(path,value).revision)
                    }
                }
                "remove" -> AlertDialog.Builder(app).setTitle("永久删除？")
                    .setMessage("${labels[current.id]} / ${if (path.isEmpty()) "" else "$path/"}$name\n删除后无法恢复。仅可删除文件或空文件夹。")
                    .setNegativeButton("取消",null).setPositiveButton("删除") { _,_ ->
                        work {
                            current.remove(path,name,p.str("kind") == "dir")
                            listing(path,message = "已删除")
                        }
                    }.show()
                "import" -> picker(false,path)
                "export" -> AlertDialog.Builder(app).setTitle("导出整个项目？")
                    .setMessage("将「${labels[current.id]}」保存为 ZIP，包含隐藏文件和 .git，可能含有密钥。链接和特殊文件会跳过。请选可信位置并使用新文件名。")
                    .setNegativeButton("取消",null).setPositiveButton("选择位置") { _,_ -> picker(true,path) }.show()
                else -> Unit
            }
        }.onFailure(::failure)
    }

    private fun picker(export: Boolean, path: String) {
        val intent = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(if (export) "application/zip" else "*/*")
        if (export) intent.putExtra(Intent.EXTRA_TITLE,"${labels[current.id]}.zip")
        pendingPath = path
        runCatching { app.startActivityForResult(intent,if (export) 302 else 301) }.onFailure {
            pendingPath = null
            toast("无法打开系统文件选择器")
        }
    }

    fun result(code: Int, uri: Uri?) {
        val path = pendingPath ?: return
        pendingPath = null
        if (uri == null || uri.scheme != "content") return
        val resolver = app.contentResolver
        if (code == 301) {
            work {
                val name = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: error("无法读取文件名")
                val stream = resolver.openInputStream(uri) ?: error("无法打开文件")
                stream.use { current.importFile(path,name,it) }
                listing(path,message = "已导入 $name")
            }
        } else if (code == 302) {
            work {
                val output = resolver.openOutputStream(uri,"wt") ?: error("无法创建 ZIP")
                val skipped = try { output.use { current.export(it) } }
                    catch (e: Exception) { error("导出失败，目标 ZIP 可能不完整，请勿使用") }
                obj("message" to if (skipped == 0) "项目 ZIP 已导出" else "已导出，跳过 $skipped 个链接或特殊项")
            }
        }
    }
}
