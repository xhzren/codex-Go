package io.github.xhzren.codexgo.probe

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** App-managed projects keep a stable cwd across display-name changes. */
internal class ProjectFiles(private val ubuntu: File, val id: String, private val singleLink: (File) -> Boolean) {
    init { require(id == "default" || id.matches(Regex("p[0-9a-f]{12}"))) }

    val cwd = if (id == "default") "/root/project" else "/root/projects/$id"
    private val home get() = directory(File(directory(ubuntu),"root"))
    val root: File get() = if (id == "default") directory(File(home,"project"))
        else directory(File(directory(File(home,"projects")),id))

    fun createProject() {
        require(id != "default")
        val parent = File(home,"projects")
        if (!parent.exists()) parent.mkdir()
        check(File(directory(parent),id).mkdir()) { "无法创建项目目录" }
    }

    private fun directory(f: File): File {
        check(Files.isDirectory(f.toPath(),NOFOLLOW_LINKS) && f.canonicalFile == f.absoluteFile) { "目录不存在或包含链接" }
        return f
    }

    private fun allowed(s: String) = s.isNotBlank() && s != "." && s != ".." &&
        s.none { it == '/' || it == '\\' || it.isISOControl() || it.category == CharCategory.FORMAT } &&
        s.toByteArray().size <= 255

    private fun child(dir: File, name: String): File {
        require(allowed(name)) { "名称无效，请勿使用路径、控制字符或超长文件名" }
        return File(dir,name)
    }

    private fun folder(path: String): File {
        var dir = root
        if (path.isNotEmpty()) for (part in path.split('/')) dir = directory(child(dir,part))
        return dir
    }

    private fun ordinary(f: File) = Files.isRegularFile(f.toPath(),NOFOLLOW_LINKS) && singleLink(f)
    private fun regular(path: String, name: String): File {
        val f = child(folder(path),name)
        check(ordinary(f)) { "仅支持普通文件，不读取链接" }
        return f
    }

    data class Entry(val name: String, val kind: String, val size: Long)
    fun entries(path: String): List<Entry> {
        val files = folder(path).listFiles() ?: error("无法读取目录")
        return files.map { f ->
            val kind = when {
                !allowed(f.name) -> "skip"
                Files.isDirectory(f.toPath(),NOFOLLOW_LINKS) -> "dir"
                ordinary(f) -> "file"
                else -> "skip"
            }
            Entry(f.name,kind,if (kind == "file") f.length() else 0)
        }.sortedWith(compareBy<Entry> { it.kind }.thenBy { it.name.lowercase() })
    }

    fun create(path: String, name: String, dir: Boolean) {
        val f = child(folder(path),name)
        check(if (dir) f.mkdir() else f.createNewFile()) { "同名项目已存在或无法写入" }
    }

    fun remove(path: String, name: String, dir: Boolean) {
        val f = if (dir) directory(child(folder(path),name)) else regular(path,name)
        if (dir) check(f.list()?.isEmpty() == true) { "仅可删除空文件夹" }
        check(f.delete()) { "无法删除，请刷新后重试" }
    }

    private fun copy(input: InputStream, out: OutputStream, limit: Long, message: String): Long {
        val buf = ByteArray(32768)
        var n = 0L
        while (true) {
            val count = input.read(buf)
            if (count == -1) return n
            n += count
            check(n <= limit) { message }
            out.write(buf,0,count)
        }
    }

    data class Document(val text: String, val revision: String)
    private val textLimit = 256L * 1024
    fun read(path: String, name: String): Document {
        val bytes = ByteArrayOutputStream()
        Files.newInputStream(regular(path,name).toPath(),NOFOLLOW_LINKS).use {
            copy(it,bytes,textLimit,"编辑器支持 256 KiB 以内的文本")
        }
        val data = bytes.toByteArray()
        val text = runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString() }.getOrNull()
        check(text != null && '\u0000' !in text) { "仅支持 UTF-8 文本，二进制文件可随项目导出" }
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        return Document(text,sha)
    }

    fun save(path: String, name: String, text: String, revision: String) {
        val f = regular(path,name)
        val original = read(path,name)
        check(original.revision == revision) { "文件已被修改，请返回重新打开" }
        val content = if ("\r\n" in original.text && '\n' !in original.text.replace("\r\n",""))
            text.replace("\r\n","\n").replace("\n","\r\n") else text
        val data = content.toByteArray()
        check(data.size <= textLimit && '\u0000' !in content) { "请保存 256 KiB 以内的 UTF-8 文本" }
        val tmp = File.createTempFile(".codex-edit-", ".tmp",f.parentFile)
        try {
            tmp.outputStream().use { it.write(data); it.fd.sync() }
            Files.setPosixFilePermissions(tmp.toPath(),Files.getPosixFilePermissions(f.toPath(),NOFOLLOW_LINKS))
            check(read(path,name).revision == revision) { "文件内容已更改" }
            Files.move(tmp.toPath(),f.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun importFile(path: String, name: String, input: InputStream) {
        val dest = child(folder(path),name)
        check(!Files.exists(dest.toPath(),NOFOLLOW_LINKS)) { "存在同名文件，未覆盖" }
        val tmp = File.createTempFile(".codex-import-", ".tmp",dest.parentFile)
        try {
            tmp.outputStream().use { copy(input,it,128L*1024*1024,"单个导入文件不能超过 128 MiB") }
            Files.move(tmp.toPath(),dest.toPath())
        } finally { tmp.delete() }
    }

    /** No link traversal, including hard links to files outside the project. */
    fun export(out: OutputStream): Int {
        var skipped = 0
        var count = 0
        var remaining = 1024L*1024*1024
        ZipOutputStream(out.buffered()).use { zip ->
            fun visit(path: String, depth: Int) {
                check(depth <= 80) { "目录层级过深" }
                for (e in entries(path)) {
                    check(++count <= 50000) { "项目超过 5 万项" }
                    val entry = if (path.isEmpty()) e.name else "$path/${e.name}"
                    if (e.kind == "skip") { skipped++; continue }
                    val dir = e.kind == "dir"
                    zip.putNextEntry(ZipEntry(if (dir) "$entry/" else entry))
                    if (!dir) Files.newInputStream(regular(path,e.name).toPath(),NOFOLLOW_LINKS).use {
                        remaining -= copy(it,zip,remaining,"项目原始大小超过 1 GiB")
                    }
                    zip.closeEntry()
                    if (dir) visit(entry,depth+1)
                }
            }
            visit("",0)
        }
        return skipped
    }

    // Count regular file lengths only. Do not traverse the guest's virtual links.
    fun storage(): Pair<Long,Long> {
        fun bytes(f: File, depth: Int): Long {
            if (Files.isRegularFile(f.toPath(),NOFOLLOW_LINKS)) return f.length()
            if (depth > 128 || !Files.isDirectory(f.toPath(),NOFOLLOW_LINKS)) return 0
            return f.listFiles()?.sumOf { bytes(it,depth+1) } ?: 0L
        }
        return bytes(root,0) to bytes(directory(ubuntu),0)
    }
}
