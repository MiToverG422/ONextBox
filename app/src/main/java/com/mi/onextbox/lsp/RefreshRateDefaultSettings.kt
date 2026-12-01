package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.HookConfigSnapshot

/** Chosen default high refresh rate in Hz (0 = off). */
internal object RefreshRateDefaultSettings {
    const val KEY = "refresh_rate_default_hz"

    fun normalize(hz: Int) = if (hz in RefreshRateDefaultRules.CHOICES_HZ) hz else 0
    fun get(context: Context) = normalize(LspPreferenceStore.prefs(context).getInt(KEY, 0))
    fun set(context: Context, hz: Int) {
        check(LspPreferenceStore.prefs(context).edit().putInt(KEY, normalize(hz)).commit())
        LspConfig.syncReadableState(context)
    }
    fun hzXposed(): Int = normalize(HookConfigSnapshot.int(KEY, 0) ?: 0)
}
