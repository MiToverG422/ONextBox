package com.mi.onextbox.lsp

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Constructor
import java.util.concurrent.atomic.AtomicBoolean

internal object StatusBarLayoutHooker {
    private const val TAG = "ONextBox-StatusBarLayout"
    private const val ICON_LIST = "com.android.systemui.statusbar.phone.ui.StatusBarIconList"
    private const val PADDING_PROVIDER = "com.oplus.systemui.statusbar.phone.StatusBarPaddingProvider"
    private const val GET_HOME_PADDING = "getHomeStatusBarLeftRightPadding"
    private val insetKeys = setOf(
        StatusBarLayoutSettings.MARGINS_ENABLED, StatusBarLayoutSettings.LEFT, StatusBarLayoutSettings.RIGHT,
        StatusBarLayoutSettings.VERTICAL_MARGINS_ENABLED, StatusBarLayoutSettings.TOP, StatusBarLayoutSettings.BOTTOM,
    )
    fun hook(loader: ClassLoader) {
        hook(loader, "status_bar_icon_container_height", true)
    }

    fun hookColorOs16(loader: ClassLoader) {
        hook(loader, "status_bar_system_icons_height", false)
    }

    fun hookOxygen15(loader: ClassLoader) {
        hook(loader, "status_bar_system_icons_height", true, oxygen15 = true)
    }

    private fun hook(loader: ClassLoader, iconHeightResource: String, mergedLayout: Boolean, oxygen15: Boolean = false) {
        SystemUiHookActivation.installReversible(
            "status-bar:order", setOf(StatusBarLayoutSettings.ORDER_ENABLED),
            StatusBarLayoutSettings::orderEnabledXposed,
            legacyTarget = {
                it is Constructor<*> && it.declaringClass.name == ICON_LIST &&
                    it.parameterTypes.contentEquals(arrayOf(Array<String>::class.java))
            },
        ) { hookOrder(loader) }
        val keys = if (mergedLayout) insetKeys + StatusBarIconLayout.keys + SystemUiAppearance.Mirror.key else insetKeys
        val insets = InsetSnapshot(mergedLayout)
        SystemUiHookActivation.installReversible(
            "status-bar:insets", keys, { insets.current().active },
            legacyTarget = {
                it.declaringClass.name == PADDING_PROVIDER && it.name == GET_HOME_PADDING &&
                    it.parameterTypes.map { type -> type.name } == listOf("java.lang.String", "kotlin.Pair", "kotlin.Pair")
            },
        ) { hookMargins(loader, iconHeightResource, keys, oxygen15, insets::current) }
    }

    private data class Insets(val horizontal: Pair<Int, Int>?, val vertical: Pair<Int, Int>?, val mirror: Boolean) {
        val active get() = horizontal != null || vertical != null
    }

    private class InsetSnapshot(private val mergedLayout: Boolean) {
        @Volatile private var cached: Pair<Any?, Insets>? = null

        fun current(): Insets {
            val revision = HookConfigSnapshot.identity
            cached?.let { if (it.first === revision) return it.second }
            val layout = if (mergedLayout) StatusBarIconLayout.current() else null
            val offsets = StatusBarLayoutSettings.marginsXposed().takeIf { layout?.nativeX != false }
            val vertical = StatusBarLayoutSettings.verticalMarginsXposed().takeIf { layout?.nativeY != false }
            return Insets(offsets, vertical, mergedLayout && SystemUiAppearance.Mirror.current() != 0)
                .also { cached = revision to it }
        }
    }

    private fun hookOrder(loader: ClassLoader) {
        val type = ModernReflect.findClass(ICON_LIST, loader)
        val slots = type.getDeclaredField("mSlots").apply { isAccessible = true }
        val slot = ModernReflect.findClass("${type.name}\$Slot", loader)
        val name = slot.getMethod("getName")
        val constructor = type.getDeclaredConstructor(Array<String>::class.java)
        val reached = AtomicBoolean()
        ModernHookRegistry.installCompatMigrating("$TAG:order", constructor, 0, object : ModernMethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.throwable != null || !StatusBarLayoutSettings.orderEnabledXposed()) return
                // Run after construction so explicit custom order wins over the legacy C16 preset.
                val list = slots.get(param.thisObject) as? MutableList<*> ?: return
                val names = list.map { name.invoke(it) as String }
                val sortedNames = StatusBarLayoutRules.reorder(names, StatusBarLayoutSettings.orderXposed())
                val buckets = list.groupBy { name.invoke(it) as String }.mapValues { it.value.toMutableList() }
                val sorted = sortedNames.map { buckets.getValue(it).removeAt(0) }
                @Suppress("UNCHECKED_CAST")
                (list as MutableList<Any?>).apply { clear(); addAll(sorted) }
                if (reached.compareAndSet(false, true)) HookLog.i(TAG, "Native status-bar slots reordered")
            }
        })
        HookLog.i(TAG, "Native icon-order hook installed")
    }

    private fun hookMargins(loader: ClassLoader, iconHeightResource: String, keys: Set<String>, oxygen15: Boolean, resolve: () -> Insets) {
        val type = ModernReflect.findClass(PADDING_PROVIDER, loader)
        val pair = if (oxygen15) android.util.Pair::class.java else ModernReflect.findClass("kotlin.Pair", loader)
        val method = if (oxygen15) type.getDeclaredMethod("getHomeStatusBarPadding", pair)
            else type.getDeclaredMethod(GET_HOME_PADDING, String::class.java, pair, pair)
        val context = type.getDeclaredField("context").apply { isAccessible = true }
        val first = if (oxygen15) null else pair.getMethod("getFirst")
        val second = if (oxygen15) null else pair.getMethod("getSecond")
        val reached = AtomicBoolean()
        val verticalReached = AtomicBoolean()
        val verticalFailure = AtomicBoolean()
        ModernHookRegistry.installCompatMigrating("$TAG:margins", method, 0, object : ModernMethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.throwable != null) return
                val insets = resolve()
                val offsets = insets.horizontal
                val vertical = insets.vertical
                if (offsets == null && vertical == null) return
                val original = param.result as? Rect ?: return
                val ownerContext = context.get(param.thisObject) as Context
                val density = ownerContext.resources.displayMetrics.density
                // Always start with native geometry. Neither axis accumulates offsets
                // on a View, and the separate keyguard padding path is untouched.
                val result = Rect(original)
                if (offsets != null) {
                    val cutouts = param.args[if (oxygen15) 0 else 2]
                    if (cutouts != null) {
                        val leftSafe = ((if (cutouts is android.util.Pair<*, *>) cutouts.first else first!!.invoke(cutouts)) as Number).toInt()
                        val rightSafe = ((if (cutouts is android.util.Pair<*, *>) cutouts.second else second!!.invoke(cutouts)) as Number).toInt()
                        val reversed = insets.mirror &&
                            ownerContext.resources.configuration.layoutDirection != View.LAYOUT_DIRECTION_RTL
                        result.left = StatusBarLayoutRules.padding(original.left, if (reversed) offsets.second else offsets.first, density, leftSafe)
                        result.right = StatusBarLayoutRules.padding(original.right, if (reversed) offsets.first else offsets.second, density, rightSafe)
                        if (reached.compareAndSet(false, true)) HookLog.i(TAG, "Native home status-bar side margins adjusted")
                    }
                }
                if (vertical != null) runCatching {
                    // The provider refreshes this height for the current rotation and
                    // display before returning the Rect. Retain the native icon height.
                    val height = (ModernReflect.getObjectField(requireNotNull(param.thisObject), "statusBarHeight") as Number).toInt()
                    val resources = ownerContext.resources
                    val iconId = resources.getIdentifier(iconHeightResource, "dimen", "com.android.systemui")
                    if (iconId == 0) return@runCatching
                    val padding = StatusBarLayoutRules.verticalPadding(original.top, original.bottom,
                        vertical.first, vertical.second, density, height, resources.getDimensionPixelSize(iconId))
                    result.top = padding.first
                    result.bottom = padding.second
                    if (verticalReached.compareAndSet(false, true)) HookLog.i(TAG, "Native home status-bar vertical margins adjusted")
                }.onFailure {
                    if (verticalFailure.compareAndSet(false, true)) HookLog.w(TAG, "Vertical margins unavailable; native geometry retained", it)
                }
                param.result = result
            }
        })
        ModernReflect.findClassIfExists("com.oplus.systemui.statusbar.phone.PhoneStatusBarViewExImpl", loader)
            ?.declaredMethods?.filter { it.name == "updateContentsPadding" }?.forEach {
                runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
                    .onFailure { error -> HookLog.w(TAG, "Padding caller deoptimization unavailable", error) }
            }
        observePadding(loader, keys, resolve)
        HookLog.i(TAG, "Native side/vertical-margin hook installed")
    }

    private fun observePadding(loader: ClassLoader, keys: Set<String>, resolve: () -> Insets) {
        val bar = ModernReflect.findClassIfExists("com.android.systemui.statusbar.phone.PhoneStatusBarView", loader) ?: return
        val extension = bar.declaredMethods.firstOrNull { it.name == "getPhoneStatusBarViewEx" && it.parameterCount == 0 }
            ?.apply { isAccessible = true } ?: return
        val update = extension.returnType.methods.firstOrNull { it.name == "updateContentsPadding" && it.parameterCount == 0 }
            ?: return
        fun refreshViews() {
            SystemUiWindowViews.find(loader, bar::isInstance).forEach { view ->
                runCatching { extension.invoke(view)?.let { update.invoke(it) } }
            }
        }

        val main = Handler(Looper.getMainLooper())
        var applied: Insets? = null
        val active = AtomicBoolean()
        val refresh = Runnable {
            if (active.get() && !HotReloadLifecycle.isRetiring) {
                val current = resolve()
                if (current != applied) {
                    applied = current
                    refreshViews()
                }
            }
        }
        fun scheduleRefresh() {
            main.removeCallbacks(refresh)
            main.post(refresh)
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (active.get() && (key == null || key in keys || key == MODERN_PREFERENCES_READY_KEY ||
                    key == MODERN_PREFERENCES_REVISION_KEY)) scheduleRefresh()
        }
        var preferences: SharedPreferences? = null
        fun observe() {
            active.set(true)
            applied = null
            if (preferences == null) {
                preferences = ModernHookRuntime.remotePreferences("lsp_features")?.also {
                    it.registerOnSharedPreferenceChangeListener(listener)
                }
            }
            scheduleRefresh()
        }
        HotReloadLifecycle.register("status-bar:inset-views",
            detach = {
                active.set(false)
                preferences?.unregisterOnSharedPreferenceChangeListener(listener)
                preferences = null
                main.removeCallbacks(refresh)
                refreshViews()
            },
            resumeAfterRejection = ::observe,
        )
        HotReloadLifecycle.afterCommit(::observe)
    }
}
