package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.HookConfigSnapshot

internal object SettingsHomeCleanupSettings {
    const val ACCOUNT = "settings_home_hide_account"
    const val GUIDE = "settings_home_hide_account_safety_guide"
    const val UPDATE = "settings_home_hide_update_reminder"
    const val DIRECT_ACCOUNT = "settings_oneplus_direct_account"
    val keys = setOf(ACCOUNT, GUIDE, UPDATE, DIRECT_ACCOUNT)

    fun enabled(context: Context, key: String): Boolean {
        require(key in keys)
        return LspPreferenceStore.prefs(context).getBoolean(key, false)
    }

    fun set(context: Context, key: String, enabled: Boolean) {
        require(key in keys)
        ModernXposedPreferenceSync.setBooleanAndSync(context, key, enabled)
    }

    fun enabledXposed(key: String): Boolean = key in keys && HookConfigSnapshot.boolean(key, false) == true
}
