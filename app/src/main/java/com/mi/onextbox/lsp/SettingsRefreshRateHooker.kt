package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernReflect
import com.mi.onextbox.lsp.compat.HookActivationScope
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Unlocks native refresh-rate choices while retaining the ColorOS preference UI and writer. */
internal object SettingsRefreshRateHooker {
    private const val TAG = "SettingsRefreshRate"
    private const val UTILS_CLASS = "com.oplus.settings.feature.display.ScreenRefreshUtils"
    private val hookedLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val reportedUnlock = AtomicBoolean(false)
    private val nativeExtremeRates = setOf(144, 165, 185)

    fun hook(classLoader: ClassLoader) {
        SystemUiHookActivation.installReversible("settings:refresh-menu", setOf(LspConfig.KEY_SETTINGS_UNLOCK_REFRESH_RATE),
            enabled = { LspConfig.isSettingsRefreshRateUnlockedXposed() },
            legacyTarget = { it.declaringClass.classLoader === classLoader &&
                it.declaringClass.name == UTILS_CLASS && it.name == "getExtremeRefreshLevelRate" },
        ) { install(classLoader) }
    }

    private fun install(classLoader: ClassLoader) {
        HookActivationScope.current?.own { hookedLoaders.remove(System.identityHashCode(classLoader)) }
        val loaderId = System.identityHashCode(classLoader)
        if (!hookedLoaders.add(loaderId)) return
        val utils = ModernReflect.findClassIfExists(UTILS_CLASS, classLoader)
        if (utils == null) {
            hookedLoaders.remove(loaderId)
            HookLog.w(TAG, "ColorOS refresh-rate utility unavailable")
            return
        }
        runCatching { SettingsRefreshRateSelectionHooker.hook(classLoader, utils) }
            .onFailure { HookLog.w(TAG, "native default-high selection guards unavailable", it) }
        runCatching {
            val hooks = ModernHookBridge.hookAllMethods(
                utils,
                "getExtremeRefreshLevelRate",
                HookInterceptor(
                    after = fun(param: HookCall) {
                        if (param.throwable != null ||
                            !LspConfig.isSettingsRefreshRateUnlockedXposed()
                        ) return
                        val configuredRate = param.result as? Int ?: return
                        if (configuredRate > 120) return
                        // ColorOS advertises the game's extreme rate separately from the
                        // disabled menu capability. Reuse that OEM value as the gate.
                        val advertisedRate = runCatching {
                            ModernReflect.callStaticMethod(utils, "getGameExceedRefreshRate") as? Int
                        }.getOrNull() ?: return
                        if (advertisedRate !in nativeExtremeRates) return
                        param.result = advertisedRate
                        if (reportedUnlock.compareAndSet(false, true)) {
                            HookLog.i(TAG, "native ColorOS extreme option enabled: $advertisedRate Hz")
                        }
                    },
                ),
            )
            if (hooks.isEmpty()) {
                hookedLoaders.remove(loaderId)
                HookLog.w(TAG, "getExtremeRefreshLevelRate unavailable")
            } else {
                HookLog.i(TAG, "native ColorOS extreme-rate capability hook installed")
            }
        }.onFailure {
            hookedLoaders.remove(loaderId)
            HookLog.w(TAG, "native refresh-rate hook registration failed", it)
        }
        runCatching { SettingsNativeRefreshRateMenu.hook(classLoader, utils) }
            .onFailure { HookLog.w(TAG, "native 90 Hz menu hooks unavailable", it) }
        runCatching { SettingsRefreshRateLabel.hook(classLoader) }
            .onFailure { HookLog.w(TAG, "extreme-rate label hooks unavailable", it) }
    }
}
