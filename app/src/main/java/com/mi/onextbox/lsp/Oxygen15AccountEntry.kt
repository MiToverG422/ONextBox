package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.ModernHookRegistry

internal object Oxygen15AccountEntry {
    fun install(loader: ClassLoader) {
        val key = SettingsHomeCleanupSettings.DIRECT_ACCOUNT
        SystemUiHookActivation.installReversible("o15:direct-account", setOf(key),
            { SettingsHomeCleanupSettings.enabledXposed(key) }) {
            val utils = loader.loadClass("com.oplus.settings.utils.SystemInfoUtil")
            // The homepage chooses between the membership and account controllers using this probe.
            val probe = utils.getDeclaredMethod("isExistMemberShip")
            ModernHookRegistry.installFast("o15:direct-account:membership-probe", probe) { false }
            val runtime = com.mi.onextbox.lsp.compat.ModernHookRuntime.requireModule()
            listOf("isMemberRccShow", "supporMemberCenter", "isO2Show").forEach { name ->
                runCatching { runtime.deoptimize(utils.getDeclaredMethod(name)) }
            }
            // The stock getter caches its first decision, sometimes before a hot toggle.
            // Re-evaluate its original predicate while the membership probe is hidden.
            runCatching {
                val userUtils = loader.loadClass("com.oplus.settings.feature.homepage.user.UserCenterUtils")
                val initializer = loader.loadClass(userUtils.name + "\$isAvailableStatic\$2")
                val instance = initializer.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
                val evaluate = initializer.declaredMethods.single { it.name == "invoke" && !it.isBridge && it.parameterCount == 0 }
                    .apply { isAccessible = true }
                runtime.deoptimize(evaluate)
                ModernHookRegistry.installFast("o15:direct-account:availability", userUtils.getDeclaredMethod("isAvailableStatic")) { chain ->
                    runCatching { evaluate.invoke(instance) as Boolean }.getOrElse { chain.proceed() }
                }
                runtime.deoptimize(userUtils.getDeclaredMethod("isAvailable", android.content.Context::class.java))
            }.onFailure { HookLog.w("Oxygen15Settings", "Account visibility cache refresh unavailable", it) }
        }
    }
}
