package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.content.Context
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect

internal object RotationSuggestionSettings {
    const val KEY = "systemui_hide_rotation_suggestion"
    fun enabled(context: Context) = LspPreferenceStore.prefs(context).getBoolean(KEY, false)
    fun enabledXposed() = HookConfigSnapshot.boolean(KEY, false) == true
    fun set(context: Context, value: Boolean) {
        check(LspPreferenceStore.prefs(context).edit().putBoolean(KEY, value).commit())
        LspConfig.syncReadableState(context)
    }
}

internal object RotationSuggestionHooker {
    private const val TAG = "ONextBox-RotationSuggestion"
    private const val CONTROLLER = "com.android.systemui.shared.rotation.RotationButtonController"

    fun hook(loader: ClassLoader) = SystemUiHookActivation.installReversible(
        "rotation:suggestion", setOf(RotationSuggestionSettings.KEY), RotationSuggestionSettings::enabledXposed,
        legacyTarget = { it.declaringClass.name == CONTROLLER && it.name == "setRotateSuggestionButtonState" },
    ) {
        runCatching {
            val type = ModernReflect.findClass(CONTROLLER, loader)
            val method = type.getDeclaredMethod("setRotateSuggestionButtonState", Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType)
            require(method.returnType == Void.TYPE)
            ModernHookRegistry.installFastMigrating("$TAG:visibility", method, 0, HookInterceptor(
                before = fun(param: HookCall) {
                    if (RotationSuggestionSettings.enabledXposed()) {
                        // Keep native hide/animation cleanup instead of dropping the entire callback.
                        param[0] = false
                        param[1] = true
                    }
                },
            ))
            // The vendor inlines FloatingRotationButton.show into this controller.
            // Deoptimize its local callers rather than intercepting global orientation policy.
            type.declaredMethods.forEach {
                runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
                    .onFailure { error -> HookLog.w(TAG, "Rotation UI deoptimization unavailable: ${it.name}", error) }
            }
            HookLog.i(TAG, "Rotation suggestion visibility hook installed")
        }.onFailure { HookLog.w(TAG, "Rotation suggestion adapter unavailable; stock behavior retained", it) }
    }
}
