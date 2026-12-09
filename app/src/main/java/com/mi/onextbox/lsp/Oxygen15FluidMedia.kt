package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.lang.ref.WeakReference

/** Media card observer in the OOS 15 standalone media controller service. */
internal object Oxygen15FluidMedia {
    const val PACKAGE = "com.oplus.mediacontroller"

    fun hook(loader: ClassLoader) {
        val type = loader.loadClass("h.q")
        val manager = loader.loadClass("com.oplus.media.OplusMediaControlManager")
        val managerField = type.declaredFields.single { it.type == manager }.apply { isAccessible = true }
        val currentPlayers = manager.getMethod("getCurrentPlayerInfoList")
        val update = type.getDeclaredMethod("b", List::class.java).apply { isAccessible = true }
        check(update.returnType == Void.TYPE && List::class.java.isAssignableFrom(currentPlayers.returnType))
        val player = loader.loadClass("com.oplus.media.OplusMediaPlayerInfo")
        val packageName = player.getMethod("getPackageName")
        var owner = WeakReference<Any?>(null)
        val refresh = Runnable {
            HotReloadLifecycle.withHook<Unit>({}) {
                val observer = owner.get() ?: return@withHook
                runCatching { update.invoke(observer, currentPlayers.invoke(managerField.get(observer))) }
                    .onFailure { HookLog.w("Oxygen15FluidMedia", "Failed to refresh media card", it) }
            }
        }
        ModernHookRegistry.installFast("o15:media-cloud:players", update) { chain ->
            if (owner.get() !== chain.thisObject) owner = WeakReference(chain.thisObject)
            val blocked = FluidCloudMediaSettings.blockedXposed()
            val players = chain.getArg(0) as? List<*>
            if (blocked.isEmpty() || players.isNullOrEmpty()) return@installFast chain.proceed()
            val filtered = FluidCloudMediaRules.filter(players, blocked) {
                if (player.isInstance(it)) packageName.invoke(it) as? String else null
            }
            if (filtered === players) chain.proceed() else chain.proceed(arrayOf(filtered))
        }
        val service = loader.loadClass("com.oplus.mediacontroller.SlMediaService")
        ModernHookRegistry.installFast("o15:media-cloud:destroy", service.getDeclaredMethod("onDestroy")) { chain ->
            owner.clear()
            chain.proceed()
        }
        HotReloadLifecycle.register("o15:media-cloud:observer", capture = { owner.get() }, detach = {
            owner.clear()
        }, restore = { saved -> owner = WeakReference(saved) })
        HostPagePreferenceRefresh("o15:media-cloud",
            setOf(FluidCloudMediaSettings.ENABLED, FluidCloudMediaSettings.PACKAGES), refresh::run).install()
    }
}
