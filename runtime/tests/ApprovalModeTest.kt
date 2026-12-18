package io.github.xhzren.codexgo.probe

import org.json.JSONObject

fun main() {
    val start = JSONObject()
    val turn = JSONObject()
    fun verify(mode: ApprovalMode, policy: String, reviewer: String, sandbox: String, kind: String) {
        mode.configure(start, turn = false)
        mode.configure(turn, turn = true)
        for (request in listOf(start, turn)) {
            check(request.getString("approvalPolicy") == policy)
            check(request.getString("approvalsReviewer") == reviewer)
        }
        check(start.getString("sandbox") == sandbox)
        val active = turn.getJSONObject("sandboxPolicy")
        check(active.getString("type") == kind)
        if (mode != ApprovalMode.FULL) check(!active.getBoolean("networkAccess"))
    }

    val ask = ApprovalMode.ASK
    val assist = ApprovalMode.ASSIST
    val full = ApprovalMode.FULL
    verify(full,"never","user","danger-full-access","dangerFullAccess")
    verify(assist,"on-request","auto_review","workspace-write","workspaceWrite")
    verify(ask,"untrusted","user","workspace-write","workspaceWrite")

    for (command in listOf("pwd", " ls -la . ", "pwd && ls -la", "whoami&&uname -m&&pwd&&ls -A -1")) {
        check(!ask.automatic(command) && assist.automatic(command) && full.automatic(command))
    }
    for (command in listOf("cat file", "touch file", "ls /", "ls ..", "ls -R", "curl example.org",
            "pwd && ls /", "pwd || ls", "pwd > file", "ls *", "pwd &&", "pwd\nls", "pwd; ls", "ls $(pwd)",
            "ls \$HOME", "pwd &&pwd&&pwd&&pwd&&pwd", "ls | pwd", "/bin/sh -c pwd")) {
        check(!ask.automatic(command) && !assist.automatic(command) && full.automatic(command))
    }
    for (command in listOf("", "  ", "pwd\u0000", "ls\u202e", "ls " + " ".repeat(4096))) {
        check(ApprovalMode.values().none { it.automatic(command) })
    }
    println("PASS: approval profiles, restricted reset, exact terminal allowlist and hard limits")
}
