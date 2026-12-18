package io.github.xhzren.codexgo.probe

import org.json.JSONObject

/** Defaults to the original interactive policy. Never persist elevated access. */
internal enum class ApprovalMode(val key: String, val label: String, val policy: String, val reviewer: String) {
    ASK("ask","请求批准","untrusted","user"),
    ASSIST("assist","帮我批准","on-request","auto_review"),
    FULL("full","完全访问权限","never","user");

    // Set all three fields together, especially when reverting a previously unrestricted thread.
    fun configure(args: JSONObject, turn: Boolean): JSONObject {
        args.put("approvalPolicy",policy).put("approvalsReviewer",reviewer)
        if (turn) {
            val sandbox = if (this == FULL) obj("type" to "dangerFullAccess")
                else obj("type" to "workspaceWrite","networkAccess" to false)
            args.put("sandboxPolicy",sandbox)
        } else args.put("sandbox",if (this == FULL) "danger-full-access" else "workspace-write")
        return args
    }

    // android_terminal is a dynamic host tool. It does not pass through Codex's sandbox reviewer.
    // Match the whole command. No shell expansion, redirects, paths, scripts or arbitrary arguments.
    fun automatic(command: String): Boolean {
        if (!TerminalJob.reviewable(command) || this == ASK) return false
        if (this == FULL) return true
        val parts = command.split("&&")
        return parts.size <= 4 && parts.all { simple.matches(it.trim(' ')) }
    }

    companion object {
        private val simple = Regex("""(?:pwd|whoami|uname(?: +-[msr])?|ls(?: +-[aAlh1]{1,6}){0,3}(?: +\.)?)""")
    }
}
