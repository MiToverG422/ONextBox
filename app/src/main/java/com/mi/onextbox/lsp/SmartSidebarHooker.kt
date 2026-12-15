package com.mi.onextbox.lsp

import android.content.pm.LauncherActivityInfo
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicReference

internal object SmartSidebarHooker {
    private const val TAG = "ONextBox-Sidebar"

    fun hook(loader: ClassLoader, apkPath: String) {
        val prefix = "$TAG@${System.identityHashCode(loader)}"
        val stateKey = "$prefix:targets-v1"
        SystemUiHookActivation.installReversible(
            stateKey, SmartSidebarSettings.keys,
            enabled = { SmartSidebarSettings.keys.any(SmartSidebarSettings::active) },
        ) {
            val saved = DexTargetCache.restoredState(stateKey) as? Map<*, *>
            val restored = saved?.takeIf {
                it.containsKey(SmartSidebarTargets.SCHEMA) || it.containsKey(SmartSidebarTargets.LEGACY_SCHEMA)
            }?.mapNotNull { (name, value) ->
                (name as? String)?.let { it to (value as? Array<*>)?.filterIsInstance<Member>().orEmpty() }
            }?.toMap().orEmpty()
            val groups = if (restored["apps"].orEmpty().size >= 2 && restored["display"].orEmpty().size >= 2) {
                restored
            } else {
                // A partially resolved previous generation may still own working hooks.
                val resolved = runCatching {
                    HostDexMetadata.members(loader, apkPath, "smart-sidebar", SmartSidebarTargets.SCHEMA) {
                        SmartSidebarTargets.resolve(it, loader)
                    }
                }.getOrElse { error ->
                    if (restored.isEmpty()) throw error
                    HookLog.w(TAG, "Could not retry missing sidebar interfaces", error)
                    emptyMap()
                }
                restored + resolved.filterValues { it.isNotEmpty() } + (SmartSidebarTargets.SCHEMA to emptyList<Member>())
            }
            fun install(name: String, key: String, count: Int, action: (Array<Method>) -> Unit) {
                val methods = groups[name]?.filterIsInstance<Method>()?.toTypedArray() ?: return
                val owner = if (name == "apps") "$prefix:app-cache" else "$prefix:display"
                SystemUiHookActivation.installReversible(
                    owner, setOf(key), enabled = { SmartSidebarSettings.active(key) },
                    legacyTarget = { it == methods.firstOrNull() },
                ) {
                    require(methods.size >= count)
                    action(methods)
                    methods.drop(count).forEach {
                        runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
                            .onFailure { error -> HookLog.w(TAG, "Sidebar caller deoptimization failed", error) }
                    }
                    HookLog.i(TAG, "Sidebar $name restriction hooks installed")
                }
            }
            val hiddenMethod = (groups["apps"]?.getOrNull(2) as? Method)?.takeIf { it.name == "isHiddenFromLauncherIconList" }
            install("apps", SmartSidebarSettings.ALLOW_APPS, if (hiddenMethod == null) 2 else 3) { methods ->
                // v2 hot reload snapshots had method arrays only, with a named cache flag.
                val proxy = methods[1].declaringClass
                val loaded = (groups["loaded"]?.singleOrNull() as? Field ?: proxy.getDeclaredField("hasLoadedAllApp"))
                    .apply { isAccessible = true }
                require(loaded.declaringClass == proxy && loaded.type == Boolean::class.javaPrimitiveType &&
                    Modifier.isStatic(loaded.modifiers) && !Modifier.isFinal(loaded.modifiers))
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
            install("display", SmartSidebarSettings.ALLOW_IN_APPS, 2) { methods ->
                methods.take(2).forEachIndexed { index, method ->
                    ModernHookRegistry.installFast("$prefix:display:$index", method, XposedInterface.Hooker { chain ->
                        if (SmartSidebarSettings.active(SmartSidebarSettings.ALLOW_IN_APPS)) false else chain.proceed()
                    })
                }
            }
            HotReloadLifecycle.register(stateKey, capture = { groups.mapValues { it.value.toTypedArray() } })
        }
    }
}
