package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Restores the CN branches of SpecialFeatureFragment (auxiliary features), not AccessibilitySettings. */
internal object SettingsDomesticAuxiliaryHooker {
    private const val TAG = "ONextBox-AuxiliarySettings"
    private const val FRAGMENT = "com.oplus.settings.feature.spfunction.SpecialFeatureFragment"
    private val scopeDepth = ThreadLocal<Int>()
    private val controllers = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
    private val hookedMethods = ConcurrentHashMap.newKeySet<Method>()
    private val reported = AtomicBoolean(false)
    private val controllerMethods = setOf(
        "getAvailabilityStatus", "isAvailable", "displayPreference", "updateState",
        "onResume", "handlePreferenceTreeClick",
    )
    private val internationalPowerKeys = setOf("power_button", "shut_down_settings", "google_asssist")

    fun isDomesticScopeActive(): Boolean = (scopeDepth.get() ?: 0) > 0

    fun hook(loader: ClassLoader) {
        SystemUiHookActivation.installReversible("settings:domestic-auxiliary",
            setOf("settings_international_enabled", "settings_restore_domestic_auxiliary_functions"),
            enabled = LspConfig::isSettingsRestoreDomesticAuxiliaryFunctionsEnabledXposed,
            legacyTarget = { it.declaringClass.classLoader === loader && it.declaringClass.name == FRAGMENT &&
                it.name in setOf("onCreate", "createPreferenceControllers", "displayTile") },
        ) { install(loader) }
    }

    private fun install(loader: ClassLoader) {
        val fragment = ModernReflect.findClassIfExists(FRAGMENT, loader) ?: return
        val activation = checkNotNull(HookActivationScope.current)
        activation.own {
            controllers.clear()
            hookedMethods.clear()
        }
        // A visible fragment will not call createPreferenceControllers again on APK replacement.
        HotReloadLifecycle.registerReplay("settings:domestic-auxiliary:controllers", capture = {
            arrayOf<Any>(hookedMethods.toTypedArray(), synchronized(controllers) {
                controllers.entries.map { (owner, domestic) -> arrayOf(owner, domestic) }.toTypedArray()
            })
        }, replay = { saved ->
            val state = saved as? Array<*>
            (state?.getOrNull(0) as? Array<*>)?.filterIsInstance<Method>()?.forEach { method ->
                if (method.name in controllerMethods) installScope(method, fragmentMethod = false)
            }
            (state?.getOrNull(1) as? Array<*>)?.forEach { item ->
                val row = item as? Array<*> ?: return@forEach
                val controller = row.getOrNull(0) ?: return@forEach
                controllers[controller] = row.getOrNull(1) as? Boolean ?: return@forEach
            }
        })
        fragment.declaredMethods.filter {
            it.name in setOf("onCreate", "createPreferenceControllers", "displayTile")
        }.forEach { method ->
            installScope(method, fragmentMethod = true)
        }

        // C17 caches this CN/EXP decision in Kotlin Lazy. Re-evaluate only the region
        // part inside our page; the official primary-user restriction still applies.
        val autofill = ModernReflect.findClassIfExists(
            "com.oplus.settings.feature.spfunction.AutofillPreferenceController\$Companion", loader,
        )
        val multiUser = ModernReflect.findClassIfExists("com.oplus.settings.multiuser.MultiUserUtils", loader)
        if (autofill != null && multiUser != null) {
            runCatching {
                ModernHookBridge.hookAllMethods(autofill, "isHideAutofill", HookInterceptor(
                    before = fun(param: HookCall) {
                        if (!isDomesticScopeActive()) return
                        param.result = ModernReflect.callStaticMethod(multiUser, "isNotSystemUser")
                    },
                ))
            }.onFailure { HookLog.w(TAG, "Unable to restore cached autofill availability", it) }
        }

        // isExpVersion can be inlined into these helpers, even with the caller deoptimized.
        mapOf(
            "com.oplus.settings.feature.convenient.controller.RedEnvelopeController" to setOf("isSupport"),
            "com.oplus.settings.feature.convenient.controller.RedEnvelopeController\$Companion" to setOf("isSupport"),
            "com.oplus.settings.feature.spfunction.AutofillPreferenceController" to setOf("isHideAutofill"),
            "com.oplus.settings.feature.spfunction.AutofillPreferenceController\$Companion" to setOf("isHideAutofill"),
            "com.oplus.settings.feature.convenient.controller.PowerButtonPreferenceController\$Companion" to
                setOf("isPowerButtonSupport"),
            "com.oplus.settings.feature.othersettings.aipower.AiPowerSettingPreferenceController\$Companion" to
                setOf("isNotSupportAiPower"),
            "com.oplus.settings.utils.SettingsUtils" to setOf("isGoogleAsssistSupport", "isExportUpgradeProject"),
        ).forEach { (name, names) ->
            ModernReflect.findClassIfExists(name, loader)?.declaredMethods?.filter {
                it.name in names
            }?.forEach { method ->
                runCatching { ModernHookRuntime.requireModule().deoptimize(method) }
                    .onFailure { HookLog.w(TAG, "Unable to deoptimize $name#${method.name}", it) }
            }
        }
        HookLog.i(TAG, "Domestic auxiliary page hooks registered")
    }

    private fun rememberControllers(result: Any?) {
        (result as? Iterable<*>)?.filterNotNull()?.forEach { controller ->
            val key = runCatching {
                ModernReflect.callMethod(controller, "getPreferenceKey") as? String
            }.getOrNull()
            controllers[controller] = key !in internationalPowerKeys
            // The actual page supplies its controller list, so additions in later Settings
            // versions retain their original availability rules without a forced list of entries.
            var type: Class<*>? = controller.javaClass
            while (type != null && type != Any::class.java) {
                type.declaredMethods.filter {
                    it.name in controllerMethods && !Modifier.isAbstract(it.modifiers)
                }.forEach { method -> installScope(method, fragmentMethod = false) }
                type = type.superclass
            }
        }
    }

    private fun installScope(method: Method, fragmentMethod: Boolean) {
        val activation = checkNotNull(HookActivationScope.current)
        if (!hookedMethods.add(method)) return
        runCatching {
            if (!ModernHookRuntime.requireModule().deoptimize(method)) {
                HookLog.w(TAG, "Caller deoptimization unavailable: ${method.declaringClass.name}#${method.name}")
            }
            ModernHookBridge.hookMethodFast(method) { chain ->
                val domestic = if (fragmentMethod) true else controllers[chain.thisObject]
                val selected = domestic != null &&
                    LspConfig.isSettingsRestoreDomesticAuxiliaryFunctionsEnabledXposed()
                val previous = scopeDepth.get()
                if (selected) {
                    // Reset the enclosing fragment's CN scope for power entries. Simply
                    // excluding these controllers would still inherit onCreate's CN scope.
                    scopeDepth.set(if (domestic == true) (previous ?: 0) + 1 else 0)
                    if (domestic == true && reported.compareAndSet(false, true)) {
                        HookLog.i(TAG, "Restoring CN auxiliary options")
                    }
                }
                try {
                    val result = chain.proceed()
                    if (fragmentMethod && method.name == "createPreferenceControllers") {
                        runCatching { activation.run { rememberControllers(result) } }
                            .onFailure { HookLog.w(TAG, "Unable to register auxiliary controllers", it) }
                    }
                    result
                } finally {
                    if (selected) {
                        if (previous == null) scopeDepth.remove() else scopeDepth.set(previous)
                    }
                }
            }
        }.onFailure {
            hookedMethods.remove(method)
            HookLog.w(TAG, "Unable to scope ${method.declaringClass.name}#${method.name}", it)
        }
    }
}
