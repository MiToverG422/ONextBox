package com.mi.onextbox.lsp

import android.content.pm.LauncherActivityInfo
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicReference

internal object SmartSidebarHooker {
    private const val TAG = "ONextBox-Sidebar"

    fun hook(loader: ClassLoader, apkPath: String) {
        val prefix = "$TAG@${System.identityHashCode(loader)}"
        val stateKey = "$prefix:targets-v1"
        runCatching {
            val saved = DexTargetCache.restoredState(stateKey) as? Map<*, *>
            val restored = saved?.takeIf { it.containsKey(SmartSidebarTargets.SCHEMA) }?.mapNotNull { (name, value) ->
                (name as? String)?.let { it to ((value as? Array<*>)?.filterIsInstance<Method>()?.toTypedArray() ?: emptyArray()) }
            }?.toMap().orEmpty()
            val groups = if (restored["apps"].orEmpty().size >= 2 && restored["display"].orEmpty().size >= 2) {
                restored
            } else {
                // A partially resolved previous generation may still own working hooks.
                val resolved = runCatching {
                    HostDexMetadata.methods(loader, apkPath, "smart-sidebar", SmartSidebarTargets.SCHEMA) {
                        SmartSidebarTargets.resolve(it, loader)
                    }
                }.getOrElse { error ->
                    if (restored.isEmpty()) throw error
                    HookLog.w(TAG, "Could not retry missing sidebar interfaces", error)
                    emptyMap()
                }
                restored + resolved.filterValues { it.isNotEmpty() } + (SmartSidebarTargets.SCHEMA to emptyArray<Method>())
            }
            fun install(name: String, count: Int, action: (Array<Method>) -> Unit) {
                val methods = groups[name] ?: return
                runCatching {
                    require(methods.size >= count)
                    action(methods)
                    methods.drop(count).forEach {
                        runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
                            .onFailure { error -> HookLog.w(TAG, "Sidebar caller deoptimization failed", error) }
                    }
                    HookLog.i(TAG, "Sidebar $name restriction hooks installed")
                }.onFailure {
                    ModernHookRegistry.unhookPrefix("$prefix:$name:")
                    HookLog.w(TAG, "Sidebar $name hooks unavailable; native behavior retained", it)
                }
            }
            val hiddenMethod = groups["apps"]?.getOrNull(2)?.takeIf { it.name == "isHiddenFromLauncherIconList" }
            install("apps", if (hiddenMethod == null) 2 else 3) { methods ->
                val loaded = methods[1].declaringClass.getDeclaredField("hasLoadedAllApp").apply { isAccessible = true }
                require(loaded.type == Boolean::class.javaPrimitiveType && Modifier.isStatic(loaded.modifiers))
                val lastEnabled = AtomicReference<Boolean?>(null)
                ModernHookRegistry.installFast("$prefix:apps:available", methods[0], XposedInterface.Hooker { chain ->
                    val native = chain.proceed()
                    if (native == false && SmartSidebarSettings.active(SmartSidebarSettings.ALLOW_APPS) &&
                        runCatching { !(chain.getArg(0) as? LauncherActivityInfo)?.label.isNullOrBlank() }.getOrDefault(false)) true
                    else native
                })
                if (hiddenMethod != null) ModernHookRegistry.installFast("$prefix:apps:hidden", hiddenMethod, XposedInterface.Hooker { chain ->
                    if (SmartSidebarSettings.active(SmartSidebarSettings.ALLOW_APPS)) false else chain.proceed()
                })
                ModernHookRegistry.installFast("$prefix:apps:reload", methods[1], XposedInterface.Hooker { chain ->
                    val enabled = SmartSidebarSettings.active(SmartSidebarSettings.ALLOW_APPS)
                    if (lastEnabled.getAndSet(enabled) != enabled) loaded.setBoolean(null, false)
                    chain.proceed()
                })
                HotReloadLifecycle.register("$prefix:app-cache", detach = { loaded.setBoolean(null, false) })
            }
            install("display", 2) { methods ->
                methods.take(2).forEachIndexed { index, method ->
                    ModernHookRegistry.installFast("$prefix:display:$index", method, XposedInterface.Hooker { chain ->
                        if (SmartSidebarSettings.active(SmartSidebarSettings.ALLOW_IN_APPS)) false else chain.proceed()
                    })
                }
            }
            HotReloadLifecycle.register(stateKey, capture = { groups })
        }.onFailure { HookLog.w(TAG, "Sidebar interfaces unavailable; native behavior retained", it) }
    }
}
