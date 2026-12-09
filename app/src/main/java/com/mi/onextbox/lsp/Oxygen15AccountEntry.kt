package com.mi.onextbox.lsp

import android.content.Context
import android.content.Intent
import com.mi.onextbox.lsp.compat.ModernHookRegistry

internal object Oxygen15AccountEntry {
    fun install(loader: ClassLoader) {
        val key = SettingsHomeCleanupSettings.DIRECT_ACCOUNT
        SystemUiHookActivation.installReversible("o15:direct-account", setOf(key),
            { SettingsHomeCleanupSettings.enabledXposed(key) }) {
            val controller = loader.loadClass("com.oplus.settings.feature.homepage.user.UserPreferenceController")
            val intentMethod = controller.getDeclaredMethod("getSimpleIntent", Context::class.java)
            ModernHookRegistry.installFast("o15:direct-account:intent", intentMethod) { chain ->
                val original = chain.proceed() as? Intent ?: return@installFast null
                val context = chain.getArg(0) as Context
                val direct = Intent("com.usercenter.action.activity.firstin").setPackage("com.oneplus.account")
                    .setFlags(original.flags)
                direct.resolveActivity(context.packageManager)?.let { direct.setComponent(it) } ?: original
            }
        }
    }
}
