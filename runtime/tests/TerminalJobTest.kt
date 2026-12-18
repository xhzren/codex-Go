package io.github.xhzren.codexgo.probe

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Run with the production TerminalJob.kt on a Linux JVM, without an Android device. */
fun main() {
    fun shell(cmd: String) = ProcessBuilder("/bin/sh","-c",cmd).redirectErrorStream(true).start()
    fun run(cmd: String) = TerminalJob(::shell).run(cmd)

    check(TerminalJob.reviewable("pwd && ls -la"))
    for (invalid in listOf(" ", "x".repeat(4097), "ls\u0000", "ok\u202ehidden", "\u001b[0m")) {
        check(!TerminalJob.reviewable(invalid))
    }
    val success = run("pwd && ls -la")
    check(success.exit == 0 && success.output.contains("TerminalJobTest.kt"))
    val failure = run("printf failed >&2; exit 7")
    check(failure.exit == 7 && failure.output == "failed")
    val long = run("head -c 1000000 /dev/zero | tr '\\000' x")
    check(long.exit == 0 && long.output == "x".repeat(16384) + "\n[输出已截断]")
    check(TerminalJob(::shell).run("exec sleep 6",1).exit == 124)
    val started = CountDownLatch(1)
    val command = TerminalJob { shell(it).also { started.countDown() } }
    var result: TerminalJob.Result? = null
    val runner = thread { result = command.run("exec sleep 12") }
    check(started.await(3,TimeUnit.SECONDS))
    command.stop()
    runner.join(3000)
    check(!runner.isAlive && result?.exit == 130)
    val before = TerminalJob { error("must never start") }
    before.stop()
    check(before.run("pwd").exit == 130)
    println("PASS: review, output, error, truncation, timeout and cancellation")
}
