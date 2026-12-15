package com.mi.onextbox.lsp

import com.mi.onextbox.ui.common.ShellLogger

/** Serialized writes for the system refresh-rate observers and native mode selection. */
internal object LspMirrorCommands {
    @Synchronized fun execute(tag: String, commands: List<String>): Boolean {
        if (commands.isEmpty()) return true
        val script = "(set -e;\n" + commands.joinToString("\n") + "\n)"
        val success = runCatching {
            ShellLogger.exec(tag, script).isSuccess ||
                ShellLogger.exec("$tag su", "su -c ${quote(script)}").isSuccess
        }.getOrDefault(false)
        if (!success) ConfigSyncStatus.failed(tag)
        return success
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
