package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import com.highcapable.yukihookapi.hook.xposed.bridge.event.registerFrameworkEvents
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onModuleLoaded
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onPackageReady
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onSystemServerStarting
import com.highcapable.yukihookapi.runtime.libxposed.entry.base.LibXposedBaseEntry
import io.github.libxposed.api.XposedModuleInterface

/**
 * Yuki owns process initialization and host dispatch. The existing API 102 session owns
 * every method handle and the v5 handoff. A second managed reload session would consume
 * a different state format and independently remove the previous generation's handles.
 *
 * The pinned runtime reserves this superclass for generated entries. Keep the manual
 * binding confined to this adapter so the v5 protocol stays interoperable.
 */
@SuppressLint("YukiHookInternalApi")
class YukiModuleEntry : LibXposedBaseEntry() {
    private val dispatcher = OosLspModuleEntry(this)
    private val hosts = YukiHostHooks(dispatcher)

    override fun createHookEntry(): YukiHookXposedModule = hosts

    override fun onHotReloading(param: XposedModuleInterface.HotReloadingParam): Boolean =
        initialized && dispatcher.onHotReloading(param)

    override fun onHotReloaded(param: XposedModuleInterface.HotReloadedParam) {
        // API 102 skips onModuleLoaded on replacement. Wait for Yuki to acknowledge
        // the event and restore outside its callback/error policy so failure reaches LSPosed.
        try {
            super.onModuleLoaded(param)
            check(initialized && hosts.restoreReady) { "YukiHook failed to initialize for hot reload" }
            dispatcher.onHotReloaded(param)
        } catch (failure: Throwable) {
            initialized = false
            throw failure
        }
    }
}

private class YukiHostHooks(private val dispatcher: OosLspModuleEntry) : YukiHookXposedModule {
    var restoreReady = false
        private set
    private var systemDispatch: Result<Unit>? = null

    override fun onInit() {
        // Configuration lives in the API 102 remote group. No broadcast channel or
        // additional host Application hooks are needed to deliver changes.
        YukiHook.configure { dataChannel = false }
        registerFrameworkEvents {
            onModuleLoaded { param ->
                if (param is XposedModuleInterface.HotReloadedParam) restoreReady = true
                else dispatcher.onModuleLoaded(param)
            }
            // The DSL logs callback failures. Propagate them at the framework boundary,
            // which runs synchronously after loadSystem, and handle any repeated loader.
            onSystemServerStarting { param ->
                val attempt = systemDispatch
                systemDispatch = null
                if (attempt == null) dispatcher.startSystemServer(param.classLoader) else attempt.getOrThrow()
            }
            // Yuki's loadApp deduplicates by package. Some hosts supply multiple final
            // class loaders for a package, so let the lifecycle mailbox deduplicate them.
            onPackageReady { param -> dispatcher.onPackageReady(param) }
        }
    }

    override fun onHook() = YukiHook.encase {
        loadSystem {
            systemDispatch = runCatching { dispatcher.startSystemServer(checkNotNull(hostClassLoader)) }
        }
    }
}
