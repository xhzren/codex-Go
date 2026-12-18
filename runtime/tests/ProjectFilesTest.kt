package io.github.xhzren.codexgo.probe

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

fun main() {
    val tmp = Files.createTempDirectory("codex-project-test")
    try {
        val ubuntu = tmp.toFile().canonicalFile
        fun files(id: String) = ProjectFiles(ubuntu,id) {
            (Files.getAttribute(it.toPath(),"unix:nlink") as Number).toLong() == 1L
        }
        fun reject(task: () -> Any?) = check(runCatching(task).isFailure)
        val previous = File(ubuntu,"root/project")
        check(previous.mkdirs())
        val a = files("default")
        val b = files("p01ab23456789")
        File(previous,"a.txt").writeText("old")
        b.createProject()
        check(a.root == previous && a.cwd == "/root/project")
        check(b.root != previous && b.cwd == "/root/projects/p01ab23456789")
        b.create("","a.txt",false)
        val f = File(b.root,"a.txt")
        f.writeText("第一行\r\n第二行\r\n")
        f.setExecutable(true)
        val doc = b.read("","a.txt")
        b.save("","a.txt","新内容\n",doc.revision)
        check(f.readText() == "新内容\r\n" && f.canExecute())
        reject { b.save("","a.txt","overwritten",doc.revision) }
        reject { b.importFile("","a.txt","collision".byteInputStream()) }
        check(f.readText() == "新内容\r\n" && a.read("","a.txt").text == "old")
        b.create("","资料",true)
        b.importFile("资料","icon.bin",byteArrayOf(0,1,2).inputStream())
        reject { b.read("资料","icon.bin") }
        reject { b.remove("","资料",true) }
        reject { b.save("","a.txt","x".repeat(262145),b.read("","a.txt").revision) }
        for (name in listOf("",".","..","/abs","../traversal","file/path","file\\path","a\u202eb")) {
            reject { b.create("",name,false) }
            reject { b.importFile("",name,"private".byteInputStream()) }
        }
        reject { b.entries("../project") }
        reject { files("../outside") }
        val secret = File(ubuntu,"secret").apply { writeText("secret") }
        Files.createSymbolicLink(File(b.root,"unsafe").toPath(),secret.toPath())
        Files.createSymbolicLink(File(b.root,"outside").toPath(),previous.toPath())
        Files.createLink(File(b.root,"hard").toPath(),secret.toPath())
        reject { b.read("","unsafe") }
        reject { b.read("","hard") }
        reject { b.read("outside","a.txt") }
        reject { b.remove("","unsafe",false) }
        check(b.entries("").count { it.kind == "skip" } == 3)
        val bytes = ByteArrayOutputStream()
        check(b.export(bytes) == 3)
        val entries = mutableMapOf<String,ByteArray>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        check(entries.keys == setOf("a.txt","资料/","资料/icon.bin"))
        check(entries["资料/icon.bin"]!!.contentEquals(byteArrayOf(0,1,2)))
        check(entries["a.txt"]!!.contentEquals(f.readBytes()))
        val sizes = b.storage()
        check(sizes.first > 0 && sizes.second > sizes.first)
        b.remove("资料","icon.bin",false)
        b.remove("","资料",true)
        b.remove("","a.txt",false)
        check(!f.exists() && secret.readText() == "secret")
        println("PASS: workspace paths, CRUD, no clobber, CRLF, mode, bounds, links, import, ZIP and storage")
    } finally {
        Files.walk(tmp).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
    }
}
