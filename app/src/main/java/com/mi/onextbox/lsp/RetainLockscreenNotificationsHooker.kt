package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.diagnostics.RuntimeDiagnostics
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface

internal object RetainLockscreenNotificationsSettings {
    const val KEY = "systemui_retain_lockscreen_notifications"
    fun enabled(context: Context) = LspPreferenceStore.prefs(context).getBoolean(KEY, false)
    fun enabledXposed() = HookConfigSnapshot.boolean(KEY, false) == true
    fun set(context: Context, value: Boolean) =
        ModernXposedPreferenceSync.setBooleanAndSync(context, KEY, value)
}

internal object RetainLockscreenNotificationsHooker {
    private const val TAG = "ONextBox-LockscreenNotifications"
    private const val PROVIDER = "com.oplus.systemui.statusbar.notification.interruption.OplusKeyguardNotificationVisibilityProviderExImpl"
    private val checkingLockscreen = ThreadLocal<Boolean>()

    fun hook(loader: ClassLoader, oxygen15: Boolean = false) = SystemUiHookActivation.installReversible(
        TAG, setOf(RetainLockscreenNotificationsSettings.KEY), RetainLockscreenNotificationsSettings::enabledXposed,
        legacyTarget = { it.declaringClass.name == PROVIDER && it.name == "shouldHideNotification" && it.parameterCount == 1 },
    ) {
        RuntimeDiagnostics.measure("RetainLockscreenNotificationsHooker.hook") { install(loader, oxygen15) }
    }

    private fun install(loader: ClassLoader, oxygen15: Boolean) {
        runCatching {
            val entry = loader.loadClass("com.android.systemui.statusbar.notification.collection.NotificationEntry")
            val provider = loader.loadClass(PROVIDER)
            val visibility = provider.getDeclaredMethod("shouldHideNotification", entry)
            val ageCheck = if (oxygen15) {
                loader.loadClass("com.android.systemui.statusbar.notification.helper.NotificationCommHelper")
                    .getDeclaredMethod("getLastGoKeyguardTime")
            } else {
                loader.loadClass("com.oplus.systemui.notification.debug.OplusNotificationDebug")
                    .getDeclaredMethod("getSkipCheckPostedBeforeLock")
            }
            require(visibility.returnType == Boolean::class.javaPrimitiveType &&
                ageCheck.returnType == (if (oxygen15) Long::class.javaPrimitiveType else Boolean::class.javaPrimitiveType))
            ModernHookRegistry.installFastMigrating("$TAG:age-check", ageCheck, 0, XposedInterface.Hooker { chain ->
                if (checkingLockscreen.get() != true) chain.proceed()
                else if (oxygen15) 0L else true
            })
            ModernHookRegistry.installFastMigrating("$TAG:visibility", visibility, 0, XposedInterface.Hooker { chain ->
                val enabled = RetainLockscreenNotificationsSettings.enabledXposed()
                val previous = checkingLockscreen.get()
                if (!enabled && previous == null) return@Hooker chain.proceed()
                checkingLockscreen.set(enabled)
                try { chain.proceed() }
                finally {
                    if (previous == null) checkingLockscreen.remove() else checkingLockscreen.set(previous)
                }
            })
            runCatching { ModernHookRuntime.requireModule().deoptimize(visibility) }
                .onFailure { HookLog.w(TAG, "Visibility deoptimization unavailable", it) }
            HookLog.i(TAG, "Lockscreen notification age check adapter installed")
        }.onFailure { HookLog.w(TAG, "Lockscreen notification age check unavailable; stock behavior retained", it) }
    }
}
