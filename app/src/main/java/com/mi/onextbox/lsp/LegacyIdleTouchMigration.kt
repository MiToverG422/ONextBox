package com.mi.onextbox.lsp

import android.os.Handler
import android.os.Looper
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Proxy

/** One-time handover from PR 35, whose proxy was retained only by the default DisplayContent. */
internal class LegacyIdleTouchMigration(owner: String, installedLegacyPick: Boolean) {
    private val key = "$owner:legacy"
    @Volatile var pending = installedLegacyPick || HotReloadLifecycle.restoredState(key) == true
        private set

    fun observe(loader: ClassLoader?, onReleased: () -> Unit) {
        if (!pending) {
            HotReloadLifecycle.register(key, capture = { false })
            return
        }
        var savedPolicy = HotReloadLifecycle.restoredState("global-extreme-refresh-observer")
        val main = Handler(Looper.getMainLooper())
        val transfer = Runnable {
            if (!pending || HotReloadLifecycle.isRetiring) return@Runnable
            val done = runCatching { release(loader, savedPolicy ?: SettingsGlobalExtremeRefreshRateHooker.primaryPolicy()) }
            if (done.isSuccess) {
                pending = false
                savedPolicy = null
                onReleased()
            } else {
                HookLog.w("RefreshRateIdle", "Restart system_server once to release the unverified legacy touch listener",
                    done.exceptionOrNull()!!)
            }
        }
        fun enqueue() {
            main.removeCallbacks(transfer)
            if (pending) main.post(transfer)
        }
        HotReloadLifecycle.register(key, capture = { pending },
            detach = { main.removeCallbacks(transfer) }, resumeAfterRejection = ::enqueue)
        // The OEM's policy handler is on main. The extra FIFO turn runs AFTER any registration the
        // retired pick queued, and only after commit, so a rejected replacement leaves the old owner intact.
        HotReloadLifecycle.afterCommit(::enqueue)
    }

    private fun release(loader: ClassLoader?, policy: Any?) {
        val display = if (policy != null) {
            val handler = ModernReflect.getObjectField(policy, "mHandler") as Handler
            check(handler.looper === Looper.myLooper() && ModernReflect.getIntField(policy, "mDisplayId") == 0)
            checkNotNull(ModernReflect.getObjectField(policy, "mDisplayContent"))
        } else {
            // A staged hook may never have been called. The live default display is authoritative
            // even when the OEM refresh policy has not published a replayable owner yet.
            val wmType = ModernReflect.findClass("com.android.server.wm.WindowManagerService", loader)
            val service = ModernReflect.findClass("android.os.ServiceManager", loader)
            val wm = checkNotNull(ModernReflect.callStaticMethod(service, "checkService", "window")?.takeIf(wmType::isInstance))
            val lock = checkNotNull(ModernReflect.getObjectField(wm, "mGlobalLock"))
            synchronized(lock) { checkNotNull(ModernReflect.callMethod(wm, "getDefaultDisplayContentLocked")) }
        }
        val displayType = ModernReflect.findClass("com.android.server.wm.DisplayContent", loader)
        val dispatcherType = ModernReflect.findClass("com.android.server.wm.PointerEventDispatcher", loader)
        check(displayType.isInstance(display))
        val dispatcher = checkNotNull(ModernReflect.getObjectField(display, "mPointerEventDispatcher")?.takeIf(dispatcherType::isInstance))
        val listeners = ModernReflect.getObjectField(display, "mListeners") as ArrayList<*>
        val dispatchListeners = ModernReflect.getObjectField(dispatcher, "mListeners") as ArrayList<*>
        val type = Class.forName("android.view.WindowManagerPolicyConstants\$PointerEventListener", false, display.javaClass.classLoader)
        val unregister = ModernReflect.findMethodExact(display.javaClass, "unregisterPointerEventListener", arrayOf(type))
        fun owned() = verifiedOwners(synchronized(listeners) { listeners.toList() },
            synchronized(dispatchListeners) { dispatchListeners.toList() }) { isPredecessor(it, type, OosLspModuleEntry::class.java) }
        val old = owned()
        for (listener in old) {
            unregister.invoke(display, listener)
            if (policy != null) cancelLegacyTimeout(policy, listener)
        }
        check(owned().isEmpty())
        if (policy != null) runCatching { ModernReflect.callMethod(policy, "requestUpadate", "onextbox-165-idle") }
    }

    private fun cancelLegacyTimeout(policy: Any, listener: Any) {
        // An unobfuscated predecessor exposes its exact timer. A shrinker may rename it; in that
        // case the retired listener's last two-second timeout can only request one native re-pick.
        runCatching {
            val oldLoader = Proxy.getInvocationHandler(listener).javaClass.classLoader
            val handler = ModernReflect.getObjectField(policy, "mHandler") as Handler
            val previous = Class.forName(RefreshRateIdleHooker::class.java.name, false, oldLoader)
            fun read(name: String) = previous.getDeclaredField(name).apply { isAccessible = true }.get(null)
            if (read("boundPolicy") === policy && read("handler") === handler) {
                handler.removeCallbacks(read("expiry") as Runnable)
            }
        }
    }

    companion object {
        internal fun verifiedOwners(display: List<*>, dispatcher: List<*>, matches: (Any) -> Boolean): List<Any> {
            val old = display.filterNotNull().filter(matches)
            val dispatched = dispatcher.filterNotNull().filter(matches)
            check(old.size == dispatched.size && old.all { target -> dispatched.any { it === target } }) {
                "C17 pointer registries disagree about the previous module's registrations"
            }
            return old
        }

        internal fun isPredecessor(listener: Any, pointerType: Class<*>, moduleEntry: Class<*>): Boolean {
            if (!Proxy.isProxyClass(listener.javaClass) || !listener.javaClass.interfaces.contentEquals(arrayOf(pointerType))) return false
            val loader = Proxy.getInvocationHandler(listener).javaClass.classLoader ?: return false
            if (loader === moduleEntry.classLoader) return false
            val entry = runCatching { Class.forName(moduleEntry.name, false, loader) }.getOrNull() ?: return false
            return entry.classLoader === loader && entry !== moduleEntry && listener.toString() == "ONextBox165IdleListener"
        }
    }
}
