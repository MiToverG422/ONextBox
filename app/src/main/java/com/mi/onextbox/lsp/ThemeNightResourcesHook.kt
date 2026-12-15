package com.mi.onextbox.lsp

import android.os.Process
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import java.util.concurrent.atomic.AtomicBoolean

internal object ThemeNightResourcesHook {
    private const val KEY = "theme-store:night-resources"
    private val registered = AtomicBoolean()
    private val prepared = AtomicBoolean()
    private fun enabled() = HookConfigSnapshot.boolean(ThemeStoreSettings.NIGHT_RESOURCES, false) == true

    fun installForSystemUi(loader: ClassLoader) = install(loader)

    fun install(loader: ClassLoader) {
        // These classes live on the boot class path. Secondary packages share one observer.
        if (!registered.compareAndSet(false, true)) return
        SystemUiHookActivation.installReversible(
            KEY, setOf(ThemeStoreSettings.NIGHT_RESOURCES), ::enabled,
            legacyTarget = { it.name == "rejectTheme" && it.declaringClass.name == "android.content.res.OplusBaseFile" },
        ) {
            val base = Class.forName("android.content.res.OplusBaseFile", false, loader)
            val ext = Class.forName("android.content.res.IResourcesImplExt", false, loader)
            val reject = base.getDeclaredMethod("rejectTheme", ext, String::class.java)
            val checkUpdate = Class.forName("android.content.res.OplusThemeResources", false, loader)
                .getDeclaredMethod("checkUpdate")
            val defaultTheme = Class.forName("com.oplus.theme.OplusThirdPartUtil", false, loader)
                .getDeclaredMethod("getDefaultTheme", Int::class.javaPrimitiveType)
            require(reject.returnType == Boolean::class.javaPrimitiveType && defaultTheme.returnType == reject.returnType)
            val userId = Process.myUid() / 100000
            ModernHookRegistry.installFast(KEY, reject) { chain ->
                val rejected = chain.proceed()
                if (rejected == true && enabled() &&
                    runCatching { defaultTheme.invoke(null, userId) == false }.getOrDefault(false)) false
                else rejected
            }
            // Preserve the v5 resource key across handoff without a second listener.
            HotReloadLifecycle.register(KEY, capture = { prepared.get() }, restore = { prepared.set(it == true) })
            HotReloadLifecycle.afterCommit {
                if (enabled() && prepared.compareAndSet(false, true)) {
                    runCatching { ModernHookRuntime.requireModule().deoptimize(checkUpdate) }
                        .onFailure {
                            prepared.set(false)
                            HookLog.w("ONextBox-Theme", "Unable to prepare theme updates", it)
                        }
                }
            }
        }
    }
}
