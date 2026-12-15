package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernRemotePreferences

/** Use the live LSPosed snapshot, falling back only to the framework preference group. */
internal object LspXposedReads {
    val preferences by lazy(LazyThreadSafetyMode.PUBLICATION) { ModernRemotePreferences("lsp_features") }

    fun boolean(key: String, defaultValue: Boolean): Boolean {
        HookConfigSnapshot.boolean(key, defaultValue)?.let { return it }
        return runCatching { preferences.getBoolean(key, defaultValue) }.getOrDefault(defaultValue)
    }
}
