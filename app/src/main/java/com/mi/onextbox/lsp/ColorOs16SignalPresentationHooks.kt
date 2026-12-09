package com.mi.onextbox.lsp

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernMethodHook
import java.util.WeakHashMap
import java.lang.ref.WeakReference

/** C16 mobile binders render named Views; C17's Os17Binding/Compose contracts do not apply. */
internal object ColorOs16SignalPresentationHooks {
    fun hookRoaming(loader: ClassLoader) = install(loader, "roaming",
        setOf("mobile_roaming", "mobile_roaming_large", "mobile_roaming_space"),
        LspConfig::isSystemUiHideMobileRoamingIndicatorEnabledXposed)

    fun hookActivity(loader: ClassLoader) = install(loader, "activity",
        setOf("data_inout", "data_inout_alone", "mobile_in", "mobile_out"),
        LspConfig::isSystemUiHideNetworkActivityIndicatorEnabledXposed)

    fun hookOxygen15(loader: ClassLoader) {
        SystemUiHookActivation.installReversible("o15:roaming", setOf("systemui_hide_mobile_roaming_indicator"),
            LspConfig::isSystemUiHideMobileRoamingIndicatorEnabledXposed) {
            install(loader, "roaming", setOf("mobile_roaming", "mobile_roaming_large", "mobile_roaming_space"),
                LspConfig::isSystemUiHideMobileRoamingIndicatorEnabledXposed, discover = true)
        }
        SystemUiHookActivation.installReversible("o15:activity", setOf("systemui_hide_network_activity_indicator"),
            LspConfig::isSystemUiHideNetworkActivityIndicatorEnabledXposed) {
            install(loader, "activity", setOf("data_inout", "data_inout_alone", "mobile_in", "mobile_out"),
                LspConfig::isSystemUiHideNetworkActivityIndicatorEnabledXposed, discover = true)
            install(loader, "wifi-activity", setOf("wifi_in", "wifi_out", "wifi_inout"),
                LspConfig::isSystemUiHideNetworkActivityIndicatorEnabledXposed, wifi = true, discover = true)
        }
    }

    private fun install(loader: ClassLoader, key: String, names: Set<String>, enabled: () -> Boolean, wifi: Boolean = false, discover: Boolean = false) {
        val className = if (wifi) "com.android.systemui.statusbar.pipeline.wifi.ui.binder.WifiViewBinder"
            else "com.android.systemui.statusbar.pipeline.mobile.ui.binder.MobileIconBinder"
        val binder = HostClassLookup.load(className, false, loader)
        val bind = binder.declaredMethods.single { it.name == "bind" && it.parameterCount == (if (wifi) 2 else 4) &&
            it.parameterTypes[0] == ViewGroup::class.java }
        val guards = WeakHashMap<View, Guard>()
        fun watch(root: View) {
            if (!guards.containsKey(root)) guards[root] = Guard(root, names, enabled).also { it.start() }
        }
        if (discover) {
            val viewName = if (wifi) "com.android.systemui.statusbar.pipeline.wifi.ui.view.ModernStatusBarWifiView"
                else "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView"
            val nativeView = HostClassLookup.load(viewName, false, loader)
            val vendorName = if (wifi) "OplusModernStatusBarWifiView" else "OplusModernStatusBarMobileView"
            val vendorView = HostClassLookup.load("com.oplus.systemui.statusbar.phone.signal.widget.$vendorName", false, loader)
            val constructor = vendorView.getDeclaredConstructor(android.content.Context::class.java, android.util.AttributeSet::class.java)
            ModernHookRegistry.installCompat("o15:$key:vendor-view", constructor, object : ModernMethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.throwable == null) (param.thisObject as? View)?.let(::watch)
                }
            })
            HotReloadLifecycle.afterCommit {
                SystemUiWindowViews.find(loader) { nativeView.isInstance(it) || vendorView.isInstance(it) }.forEach(::watch)
            }
        }
        val stateKey = "c16:mobile-$key-views"
        HotReloadLifecycle.register(stateKey,
            capture = { guards.keys.toTypedArray() },
            detach = { guards.values.toList().forEach(Guard::close); guards.clear() },
            restore = { (it as? Array<*>)?.filterIsInstance<View>()?.forEach(::watch) })
        ModernHookRegistry.installCompat("$stateKey:bind", bind, object : ModernMethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.throwable == null) (param.args[0] as? View)?.let(::watch)
            }
        })
    }

    private class Guard(root: View, private val names: Set<String>, private val enabled: () -> Boolean) :
        View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
        private val rootRef = WeakReference(root)
        private val originals = WeakHashMap<View, Int>()
        private var targetIds: IntArray? = null
        private var observer: ViewTreeObserver? = null

        fun start() { rootRef.get()?.addOnAttachStateChangeListener(this); attach(); apply() }
        private fun attach() {
            val root = rootRef.get() ?: return
            val current = root.viewTreeObserver
            if (current !== observer) {
                detachObserver()
                observer = current
                current.addOnGlobalLayoutListener(this)
            }
        }
        override fun onViewAttachedToWindow(view: View) { attach(); apply() }
        override fun onViewDetachedFromWindow(view: View) = detachObserver()
        override fun onGlobalLayout() = apply()

        private fun apply() {
            if (HotReloadLifecycle.isRetiring || !enabled()) { restore(); return }
            val root = rootRef.get() ?: return
            val ids = targetIds ?: names.mapNotNull {
                root.resources.getIdentifier(it, "id", "com.android.systemui").takeIf { id -> id != 0 }
            }.toIntArray().also { targetIds = it }
            for (id in ids) {
                val view = root.findViewById<View>(id) ?: continue
                if (view.visibility != View.GONE) {
                    originals[view] = view.visibility
                    view.visibility = View.GONE
                }
            }
        }
        private fun restore() {
            originals.forEach { (view, visibility) -> if (view.visibility == View.GONE) view.visibility = visibility }
            originals.clear()
        }
        private fun detachObserver() {
            observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            observer = null
        }
        fun close() { rootRef.get()?.removeOnAttachStateChangeListener(this); detachObserver(); restore() }
    }
}
