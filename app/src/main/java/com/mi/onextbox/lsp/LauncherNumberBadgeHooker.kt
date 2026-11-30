package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry

/**
 * Number badges for every app (ColorOS 17).
 *
 * Stock only shows number badges for apps that report a count themselves and are on the supported list.
 * - com.oplus.notificationmanager: NotificationBackend.isNumBadgeSupportForPackage → true, so the
 *   badge settings no longer treat apps as "unsupported" in number mode.
 * - com.android.launcher (OplusDotInfo, not obfuscated): in number mode, fall back to the notification
 *   count when the app reported no number.
 * Turning the switch off leaves the stock behaviour untouched.
 */
internal object LauncherNumberBadgeHooker {
    private const val TAG = "LauncherNumberBadge"

    private fun enabled() = HookConfigSnapshot.boolean(LauncherFeature.AllNumberBadge.key, false)
        ?: LspConfig.isLauncherFeatureEnabledXposed(LauncherFeature.AllNumberBadge)

    fun hookNotificationManager(loader: ClassLoader) {
        runCatching {
            val backend = loader.loadClass("com.oplus.notificationmanager.NotificationBackend")
            backend.declaredMethods.filter { it.name == "isNumBadgeSupportForPackage" }.forEachIndexed { i, m ->
                ModernHookRegistry.installFast("$TAG:support$i", m) { chain ->
                    if (enabled()) true else chain.proceed()
                }
            }
        }.onFailure { HookLog.w(TAG, "Notification badge support hook unavailable", it) }
    }

    fun hookLauncher(loader: ClassLoader) {
        runCatching {
            val info = loader.loadClass("com.android.launcher3.dot.OplusDotInfo")
            val fakeField = info.getDeclaredField("mIsFakeNumberBadge").apply { isAccessible = true }
            val showNumber = info.getMethod("showBadgeNumber")
            val totalCount = info.getMethod("getTotalCount")
            fun numberMode(dot: Any) = showNumber.invoke(dot) == true
            fun total(dot: Any) = totalCount.invoke(dot) as? Int ?: 0

            // Use the instance flag only (not the overseas build flag) so the count-from-notifications path runs.
            info.declaredMethods.filter { it.name == "isFakeNumberBadge" && it.parameterTypes.isEmpty() }
                .forEachIndexed { i, m ->
                    ModernHookRegistry.installFast("$TAG:fake$i", m) { chain ->
                        val dot = chain.thisObject
                        if (!enabled() || dot == null) chain.proceed() else fakeField.getBoolean(dot)
                    }
                }
            // Number mode but the app reported 0 → show the notification count.
            info.declaredMethods.filter { it.name == "getNumberCount" && it.parameterTypes.isEmpty() }
                .forEachIndexed { i, m ->
                    ModernHookRegistry.installFast("$TAG:count$i", m) { chain ->
                        val result = chain.proceed()
                        val dot = chain.thisObject
                        if (!enabled() || dot == null || (result as? Int ?: 0) > 0) return@installFast result
                        runCatching { if (numberMode(dot)) total(dot).takeIf { it > 0 } else null }.getOrNull() ?: result
                    }
                }
            info.declaredMethods.filter { it.name == "canShowBadgeNumber" && it.parameterTypes.isEmpty() }
                .forEachIndexed { i, m ->
                    ModernHookRegistry.installFast("$TAG:canShow$i", m) { chain ->
                        val result = chain.proceed()
                        val dot = chain.thisObject
                        if (!enabled() || dot == null || result != false) return@installFast result
                        if (runCatching { numberMode(dot) && total(dot) > 0 }.getOrDefault(false)) true else result
                    }
                }
        }.onFailure { HookLog.w(TAG, "Launcher number badge hook unavailable", it) }
    }
}
