package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.mi.onextbox.lsp.LspConfig.NetworkSpeedFeature as Feature
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object NetworkSpeedHooker {
    private const val TAG = "ONextBox-NetworkSpeed"
    private const val APPEARANCE = "network-speed:appearance"
    internal const val CONTROLLER = "com.oplus.systemui.statusbar.phone.netspeed.OplusNetworkSpeedControllerExImpl"
    internal const val VIEW = "com.oplus.systemui.statusbar.phone.netspeed.widget.NetworkSpeedView"
    internal const val STATE = "com.oplus.systemui.statusbar.phone.netspeed.NetworkSpeedIconState"
    private val appearances = WeakHashMap<FrameLayout, NetworkSpeedAppearance>()
    private val hosts = WeakHashMap<FrameLayout, Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val appearanceKeys = Feature.entries.filter { it != Feature.CustomRefreshInterval }.mapTo(hashSetOf()) { it.key }

    fun hook(loader: ClassLoader) {
        SystemUiHookActivation.installReversible(
            "network-speed:refresh-interval", setOf(Feature.CustomRefreshInterval.key),
            { LspConfig.isNetworkSpeedFeatureEnabledXposed(Feature.CustomRefreshInterval) },
            legacyTarget = { it.declaringClass.name == CONTROLLER && it.name == "postUpdateNetworkSpeedDelay" &&
                it.parameterTypes.contentEquals(arrayOf(java.lang.Long.TYPE)) },
        ) { installRefreshInterval(loader) }
        SystemUiHookActivation.installReversible(APPEARANCE, appearanceKeys, {
            val settings = NetworkSpeedSettings.snapshot()
            settings.customAppearance || settings.hideLowSpeed
        }) { installAppearance(loader) }
    }

    private fun installRefreshInterval(loader: ClassLoader) {
        runCatching {
            val type = Reflect.findClass(CONTROLLER, loader)
            val delay = Reflect.findDeclaredMethodExact(type, "postUpdateNetworkSpeedDelay", Long::class.javaPrimitiveType!!)
            ModernHookRegistry.installFastMigrating("network-speed:refresh", delay, 0) { chain ->
                val original = chain.getArg(0) as Long
                val settings = NetworkSpeedSettings.snapshot()
                val replacement = NetworkSpeedRules.refreshDelay(original, settings.customRefresh, settings.intervalMs)
                if (replacement == original) chain.proceed() else chain.proceed(arrayOf(replacement))
            }
        }.onFailure { HookLog.w(TAG, "Native refresh interface unavailable; original interval retained", it) }.getOrThrow()
    }

    private fun installAppearance(loader: ClassLoader) {
        runCatching {
            val type = Reflect.findClass(VIEW, loader)
            type.getDeclaredField("mSpeedNumber")
            type.getDeclaredField("mSpeedUnit")
            val stateType = Reflect.findClass(STATE, loader)
            val visibility = runCatching { NetworkSpeedVisibility(type, stateType) }
                .onFailure { HookLog.w(TAG, "Low-speed visibility interface unavailable; native visibility retained", it) }.getOrNull()
            // Config and font callbacks can call applyNetworkState on the same view.
            // Only the outer call may capture or restore its native layout.
            val updating = hashSetOf<FrameLayout>()
            fun finish(host: FrameLayout, settings: NetworkSpeedSettings.State, wasHidden: Boolean) {
                if (visibility?.hidden(host) == true || host.visibility != View.VISIBLE || host !in hosts) return
                if (wasHidden) host.remeasureSpeedLabels()
                if (settings.customAppearance || settings.hideLowSpeed) apply(host, settings)
            }
            fun refresh(host: FrameLayout, settings: NetworkSpeedSettings.State) {
                if (!updating.add(host)) return
                try {
                    val wasHidden = visibility?.hidden(host) == true
                    restore(host)
                    runCatching { visibility?.refresh(host, settings) }
                        .onFailure { HookLog.w(TAG, "Network-speed visibility refresh failed", it) }
                    finish(host, settings, wasHidden)
                } finally {
                    updating.remove(host)
                }
            }
            val methods = mutableListOf(
                Reflect.findDeclaredMethodExact(type, "applyNetworkState", stateType),
                Reflect.findDeclaredMethodExact(type, "onFinishInflate"),
            )
            val detachMethod = type.declaredMethods.firstOrNull { it.name == "onDetachedFromWindow" && it.parameterCount == 0 }
            val attachListener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) {
                    restore(view)
                    visibility?.restore(view as FrameLayout)
                    hosts.remove(view)
                    view.removeOnAttachStateChangeListener(this)
                }
            }
            fun track(host: FrameLayout) {
                if (hosts.put(host, Unit) == null && detachMethod == null) host.addOnAttachStateChangeListener(attachListener)
            }
            type.declaredMethods.firstOrNull { it.name == "onAttachedToWindow" && it.parameterCount == 0 }?.let(methods::add)
            listOf("onConfigurationChanged", "onConfigChanged").forEach { name ->
                runCatching { Reflect.findDeclaredMethodExact(type, name, Configuration::class.java) }.getOrNull()?.let(methods::add)
            }
            runCatching { Reflect.findDeclaredMethodExact(type, "onDensityOrFontScaleChanged") }.getOrNull()?.let(methods::add)
            methods += type.declaredMethods.filter { it.name == "setFontTypeface" }
            methods.forEach { method ->
                val networkUpdate = method.name == "applyNetworkState"
                ModernHookRegistry.installFastMigrating("network-speed:${method.name}:${method.parameterCount}", method, 0) { chain ->
                    val host = chain.thisObject as? FrameLayout ?: return@installFastMigrating chain.proceed()
                    val outer = updating.add(host)
                    try {
                        if (outer) {
                            track(host)
                            restore(host)
                        }
                        val wasHidden = visibility?.hidden(host) == true
                        val settings = NetworkSpeedSettings.snapshot()
                        val result = if (networkUpdate && visibility != null) {
                            val incoming = chain.getArg(0)
                            val filtered = visibility.filter(host, incoming, settings)
                            if (filtered === incoming) chain.proceed() else chain.proceed(arrayOf(filtered))
                        } else chain.proceed()
                        if (outer) finish(host, settings, wasHidden)
                        result
                    } finally {
                        if (outer) updating.remove(host)
                    }
                }
            }
            if (detachMethod != null) ModernHookRegistry.installFastMigrating("network-speed:detach",
                detachMethod, 0, HookInterceptor(
                    before = fun(param: HookCall) {
                        restore(param.thisObject)
                        visibility?.restore(param.thisObject as FrameLayout)
                        hosts.remove(param.thisObject)
                    },
                ))
            var lastSettings: NetworkSpeedSettings.State? = null
            var discover = true
            var preferences: SharedPreferences? = null
            val active = AtomicBoolean()
            val updateHosts = Runnable {
                if (active.get() && !HotReloadLifecycle.isRetiring) runCatching {
                    val settings = NetworkSpeedSettings.snapshot()
                    if (discover) {
                        discover = false
                        SystemUiWindowViews.find(loader, type::isInstance).filterIsInstance<FrameLayout>()
                            .forEach(::track)
                    }
                    if (lastSettings != settings) {
                        lastSettings = settings
                        hosts.keys.toList().forEach { refresh(it, settings) }
                    }
                }.onFailure { HookLog.w(TAG, "Existing speed views will update on their next native callback", it) }
            }
            fun scheduleRefresh() {
                main.removeCallbacks(updateHosts)
                main.post(updateHosts)
            }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (active.get() && (key == null || key in appearanceKeys || key == NetworkSpeedSettings.FONT_SIZE ||
                    key == NetworkSpeedSettings.LOW_SPEED_THRESHOLD || key == MODERN_PREFERENCES_REVISION_KEY)
                ) scheduleRefresh()
            }
            fun observe() {
                active.set(true)
                if (preferences == null) preferences = ModernHookRuntime.remotePreferences("lsp_features")?.also {
                    it.registerOnSharedPreferenceChangeListener(listener)
                }
                lastSettings = null
                scheduleRefresh()
            }
            HotReloadLifecycle.register(APPEARANCE,
                capture = { hosts.keys.toTypedArray() },
                detach = {
                    active.set(false)
                    preferences?.unregisterOnSharedPreferenceChangeListener(listener)
                    preferences = null
                    main.removeCallbacks(updateHosts)
                    appearances.keys.toList().forEach(::restore)
                    visibility?.restoreAll()
                    if (detachMethod == null) hosts.keys.toList().forEach { it.removeOnAttachStateChangeListener(attachListener) }
                    hosts.clear()
                },
                restore = { state ->
                    (state as? Array<*>)?.filterIsInstance<FrameLayout>()?.forEach(::track)
                },
                resumeAfterRejection = ::observe,
            )
            HotReloadLifecycle.afterCommit(::observe)
            HookLog.i(TAG, "Native network-speed interfaces installed")
        }.onFailure { HookLog.w(TAG, "Native display interface unavailable; original appearance retained", it) }.getOrThrow()
    }

    private fun restore(receiver: Any?) {
        val view = receiver as? FrameLayout ?: return
        appearances.remove(view)?.restore()
    }

    private fun apply(view: FrameLayout, settings: NetworkSpeedSettings.State) {
        if (HotReloadLifecycle.isRetiring) return
        runCatching {
            val number = Reflect.getObjectField(view, "mSpeedNumber") as? TextView ?: return@runCatching
            val unit = Reflect.getObjectField(view, "mSpeedUnit") as? TextView ?: return@runCatching
            if (view.layoutParams == null || number.layoutParams !is FrameLayout.LayoutParams) return@runCatching
            // Inflation and hidden updates can leave both labels empty. That is not a single-line request.
            if (number.text.isNullOrBlank() || unit.text.isNullOrBlank()) return@runCatching
            val style = NetworkSpeedAppearance(view, number, unit)
            appearances[view] = style
            style.apply(settings.hidePerSecond, settings.hideUnits, settings.singleLine, settings.followFontWeight,
                settings.fontSizeDp.takeIf { settings.customFontSize })
        }.onFailure {
            restore(view)
            HookLog.w(TAG, "Network-speed display update failed; original appearance restored", it)
        }
    }
}
