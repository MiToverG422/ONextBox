package com.mi.onextbox.lsp

import android.content.Context
import android.view.View
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.diagnostics.RuntimeDiagnostics
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.ref.WeakReference
import java.util.WeakHashMap

internal object HideNotificationClearSettings {
    const val KEY = "systemui_hide_notification_clear"
    fun enabled(context: Context) = LspPreferenceStore.prefs(context).getBoolean(KEY, false)
    fun enabledXposed() = HookConfigSnapshot.boolean(KEY, false) == true
    fun set(context: Context, value: Boolean) {
        check(LspPreferenceStore.prefs(context).edit().putBoolean(KEY, value).commit())
        LspConfig.syncReadableState(context)
    }
}

internal object HideNotificationClearHooker {
    private const val CONTROLLER = "com.oplus.systemui.notification.clearall.ClearAllController"
    private const val BUTTON = "com.oplus.systemui.notification.clearall.OplusClearAllButton"

    fun hook(loader: ClassLoader) = SystemUiHookActivation.installReversible(
        "notification-clear:hidden", setOf(HideNotificationClearSettings.KEY), HideNotificationClearSettings::enabledXposed,
        legacyTarget = { target -> target.declaringClass.name == CONTROLLER && target.name == "setVisible" &&
            target.parameterCount == 3 && target.parameterTypes[0].name == BUTTON },
    ) { late ->
        RuntimeDiagnostics.measure("HideNotificationClearHooker.hook") { install(loader, late) }
    }

    private fun install(loader: ClassLoader, late: Boolean) {
        runCatching {
            val type = ModernReflect.findClass(CONTROLLER, loader)
            val button = ModernReflect.findClass(BUTTON, loader)
            val target = type.getDeclaredMethod("setVisible", button, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            require(target.returnType == Void.TYPE)
            val requests = WeakHashMap<View, Pair<WeakReference<Any>, Boolean>>()
            var restoring = false
            fun refreshBound() {
                val owner = NotificationClearButtonHooker.boundController(loader, type, button) ?: return
                runCatching {
                    val view = ModernReflect.getObjectField(owner, "clearAll") as? View ?: return
                    val visible = requests[view]?.second
                        ?: (ModernReflect.callMethod(view, "getTargetVisible") as? Boolean)
                        ?: (view.visibility == View.VISIBLE)
                    target.invoke(owner, view, visible, false)
                }.onFailure { HookLog.w("ONextBox-HideNotificationClear", "Existing button refresh unavailable", it) }
            }
            // Both clear-button options used positional handles on this overload.
            // Reserve slot zero for sizing when restoring a pre-activation snapshot.
            val oldSizingOnly = !HotReloadLifecycle.hasRestoredState("systemui:activation:notification-clear:hidden") &&
                HotReloadLifecycle.hasRestoredState(NotificationClearButtonHooker.stateKey(loader))
            val slot = if (oldSizingOnly || ModernHotReloadSession.current?.hasPreviousPositionalSlot(target, 1) == true) 1 else 0
            ModernHookRegistry.installCompatMigrating("ONextBox-HideNotificationClear:visibility", target, slot, object : ModernMethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (restoring) return
                    val view = param.args[0] as? View ?: return
                    if (!HideNotificationClearSettings.enabledXposed()) {
                        requests.remove(view)
                        return
                    }
                    val owner = param.thisObject ?: return
                    requests[view] = WeakReference(owner) to (param.args[1] == true)
                    // Use native visibility and animation cleanup for the button.
                    param.args[1] = false
                    param.args[2] = false
                }
            })
            HotReloadLifecycle.register("notification-clear:hidden:views",
                detach = {
                    restoring = true
                    try {
                        requests.toMap().forEach { (view, request) ->
                            request.first.get()?.let { owner ->
                                runCatching { target.invoke(owner, view, request.second, false) }
                                    .onFailure { HookLog.w("ONextBox-HideNotificationClear", "Button restore unavailable", it) }
                            }
                        }
                    } finally {
                        requests.clear()
                        restoring = false
                    }
                },
                resumeAfterRejection = ::refreshBound,
            )
            if (late || HotReloadLifecycle.isStaging) HotReloadLifecycle.afterCommit(::refreshBound)
            type.declaredMethods.forEach { method ->
                runCatching { ModernHookRuntime.requireModule().deoptimize(method) }
                    .onFailure { HookLog.w("ONextBox-HideNotificationClear", "Deoptimization unavailable: ${method.name}", it) }
            }
        }.onFailure { HookLog.w("ONextBox-HideNotificationClear", "Native visibility hook unavailable; stock button retained", it) }
    }
}
