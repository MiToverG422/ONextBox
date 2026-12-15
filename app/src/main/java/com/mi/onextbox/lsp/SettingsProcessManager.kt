package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.content.Context
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect

internal object SettingsProcessManager {
    const val KEY = "settings_show_process_manager"
    fun enabled(context: Context) = LspPreferenceStore.prefs(context).getBoolean(KEY, false)
    fun set(context: Context, enabled: Boolean) = ModernXposedPreferenceSync.setBooleanAndSync(context, KEY, enabled)
    fun availability(original: Int, enabled: Boolean, applicationPage: Boolean): Int =
        if (!enabled) original else if (applicationPage) 0 else 3

    fun hook(loader: ClassLoader) {
        val targets = listOf(
            "com.oplus.settings.feature.appmanager.controller.RunningApplicationsNewPreferenceController" to true,
            "com.oplus.settings.feature.spfunction.RunningApplicationsPreferenceController" to false,
        )
        SystemUiHookActivation.installReversible("settings:process-manager", setOf(KEY),
            enabled = { HookConfigSnapshot.boolean(KEY, false) == true },
            legacyTarget = { method -> method.name == "getAvailabilityStatus" && method.declaringClass.classLoader === loader &&
                targets.any { (owner, _) -> owner == method.declaringClass.name } },
        ) { install(loader, targets) }
    }

    private fun install(loader: ClassLoader, targets: List<Pair<String, Boolean>>) {
        // Resolve the native page and both placement controllers before changing visibility.
        runCatching {
            ModernReflect.findClass("com.oplus.settings.feature.process.RunningApplicationActivity", loader)
            val methods = targets.map { (name, appPage) ->
                ModernReflect.findClass(name, loader).getDeclaredMethod("getAvailabilityStatus") to appPage
            }
            check(methods.all { it.first.returnType == Int::class.javaPrimitiveType })
            methods.forEach { (method, appPage) ->
                ModernHookRegistry.installFast("ONextBox-ProcessManager:$appPage", method, HookInterceptor(
                    after = fun(param: HookCall) {
                        if (param.throwable != null || HookConfigSnapshot.boolean(KEY, false) != true) return
                        val original = param.result as? Int ?: return
                        param.result = availability(original, true, appPage)
                    },
                ))
            }
        }.onFailure {
            ModernHookRegistry.unhookPrefix("ONextBox-ProcessManager:")
            HookLog.w("ONextBox-ProcessManager", "Native process manager entry unavailable", it)
        }
    }
}
