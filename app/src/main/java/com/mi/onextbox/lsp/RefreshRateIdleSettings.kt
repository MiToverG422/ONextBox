package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.HookConfigSnapshot

/** "Let 165 Hz drop to 1 Hz when idle" (system_server, applies after a restart). */
internal object RefreshRateIdleSettings {
    const val KEY = "refresh_165_idle_downshift_enabled"

    fun enabled(context: Context) = LspPreferenceStore.prefs(context).getBoolean(KEY, false)
    fun set(context: Context, enabled: Boolean) {
        check(LspPreferenceStore.prefs(context).edit().putBoolean(KEY, enabled).commit())
        LspConfig.syncReadableState(context)
    }
    fun enabledXposed() = HookConfigSnapshot.boolean(KEY, false) == true
}
