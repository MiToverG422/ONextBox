package com.mi.onextbox.lsp

import android.content.ComponentName
import android.content.res.Resources
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object Oxygen15Recents {
    private fun enabled(feature: LauncherFeature) = LspConfig.isLauncherFeatureEnabledXposed(feature)

    fun corners(loader: ClassLoader) {
        val type = loader.loadClass("com.android.launcher3.util.SmoothRoundedProperties")
        ModernHookRegistry.installFast("o15:recent-radius", type.getDeclaredMethod("getTaskViewRadius")) { chain ->
            val dp = LspConfig.getRecentTaskRadiusDpXposed()
            if (LspConfig.isRecentTaskRadiusEnabledXposed() && dp >= 0) dp * Resources.getSystem().displayMetrics.density
            else chain.proceed()
        }
    }

    fun memory(loader: ClassLoader) {
        val type = loader.loadClass("com.oplus.quickstep.memory.MemoryInfoManager")
        for (name in listOf("isAllowMemoryInfoDisplay", "needMemoryDetail")) {
            ModernHookRegistry.installFast("o15:memory:$name", type.getDeclaredMethod(name)) { chain ->
                if (enabled(LauncherFeature.RecentMemory)) true else chain.proceed()
            }
        }
    }

    fun clearButton(loader: ClassLoader) {
        val panel = loader.loadClass("com.oplus.quickstep.views.OplusClearAllPanelView")
        val button = loader.loadClass("com.android.launcher.views.PressFeedbackButton")
        val getter = panel.getDeclaredMethod("getClearPressButton")
        val force = button.getDeclaredMethod("setVisibilityByForce", Int::class.javaPrimitiveType)
        val feedback = button.getDeclaredField("mPressFeedbackHandler").apply { isAccessible = true }
        val drawBackground = feedback.type.getMethod("drawPressedColor", Canvas::class.java)
        val icons = WeakHashMap<TextView, android.graphics.drawable.Drawable>()
        fun belongs(view: View) = view.id != View.NO_ID && generateSequence(view.parent) { it.parent }
            .any(panel::isInstance) && runCatching { view.resources.getResourceEntryName(view.id) == "btn_clear" }.getOrDefault(false)

        val panels = WeakHashMap<View, IntArray>()
        var restoring = false
        fun apply(owner: View) {
            val view = getter.invoke(owner) as? TextView ?: return
            val params = view.layoutParams ?: return
            val original = panels.getOrPut(owner) { intArrayOf(view.visibility, params.width, -1) }
            if (params.width != original[2]) original[1] = params.width
            if (enabled(LauncherFeature.HideClearButton)) {
                force.invoke(view, View.INVISIBLE)
            } else if (enabled(LauncherFeature.OldClearButton)) {
                if (view.visibility == View.INVISIBLE) force.invoke(view, original[0])
                val size = if (params.height > 0) params.height else (48 * view.resources.displayMetrics.density).roundToInt()
                original[2] = size
                if (params.width != size) { params.width = size; view.layoutParams = params }
                view.invalidate()
            }
        }
        HotReloadLifecycle.register("o15:clear-panels", capture = { panels.keys.toList() }, detach = {
            restoring = true
            try {
                panels.forEach { (owner, original) ->
                    val view = getter.invoke(owner) as? TextView ?: return@forEach
                    if (view.layoutParams.width == original[2]) {
                        val params = view.layoutParams
                        params.width = original[1]
                        view.layoutParams = params
                    }
                    force.invoke(view, original[0])
                    view.invalidate()
                }
            } finally { panels.clear(); restoring = false }
        }, restore = { (it as? List<*>)?.filterIsInstance<View>()?.forEach(::apply) })
        fun refresh() {
            SystemUiWindowViews.find(loader, panel::isInstance).forEach(::apply)
        }
        HotReloadLifecycle.afterCommit(::refresh)
        HostPagePreferenceRefresh("o15:clear-panel", setOf(LauncherFeature.HideClearButton.key, LauncherFeature.OldClearButton.key),
            afterHookChangesOnly = true, refresh = ::refresh).install()
        for (name in listOf("onFinishInflate", "updateClearAllSize", "onConfigurationChanged")) {
            val method = panel.declaredMethods.single { it.name == name }
            ModernHookRegistry.installFast("o15:clear-panel:$name", method) { chain ->
                val result = chain.proceed()
                apply(chain.thisObject as View)
                result
            }
        }
        for (name in listOf("setVisibility", "setVisibilityByForce")) {
            ModernHookRegistry.installFast("o15:clear:$name", button.getDeclaredMethod(name, Int::class.javaPrimitiveType)) { chain ->
                val view = chain.thisObject as View
                if (restoring || !enabled(LauncherFeature.HideClearButton) || !belongs(view)) return@installFast chain.proceed()
                val request = chain.getArg(0) as Int
                // apply() also calls setVisibilityByForce. Track the host's public visibility requests only.
                if (name == "setVisibility") generateSequence(view.parent) { it.parent }.firstOrNull(panel::isInstance)?.let {
                    panels[it as View]?.set(0, request)
                }
                if (request == View.VISIBLE) chain.proceed(arrayOf<Any>(View.INVISIBLE)) else chain.proceed()
            }
        }
        val click = panel.getDeclaredMethod("lambda\$setOnClearClickListener\$5", View.OnClickListener::class.java, View::class.java)
        ModernHookRegistry.installFast("o15:clear-click", click) { chain ->
            if (enabled(LauncherFeature.HideClearButton)) null else chain.proceed()
        }
        ModernHookRegistry.installFast("o15:clear-icon", button.getDeclaredMethod("onDraw", Canvas::class.java)) { chain ->
            val view = chain.thisObject as TextView
            if (!enabled(LauncherFeature.OldClearButton) || !belongs(view)) return@installFast chain.proceed()
            val icon = icons.getOrPut(view) { LauncherClearIconDrawing.createIcon(view) }
            val x = (view.width - icon.intrinsicWidth) / 2
            val y = (view.height - icon.intrinsicHeight) / 2
            icon.setBounds(x, y, x + icon.intrinsicWidth, y + icon.intrinsicHeight)
            val canvas = chain.getArg(0) as Canvas
            drawBackground.invoke(feedback.get(view), canvas)
            icon.draw(canvas)
            null
        }
    }

    fun topGesture(loader: ClassLoader) {
        val panel = loader.loadClass("com.oplus.quickstep.rapidreaction.widget.DoubleTriggerPanelView")
        val split = loader.loadClass(panel.name + "\$SelectionOptions").enumConstants.orEmpty()
            .filterIsInstance<Enum<*>>().single { it.name == "SPLIT_WINDOW" }.ordinal
        val support = panel.getDeclaredMethod("setAppSupportRapidType", String::class.java, ComponentName::class.java,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java)
        ModernHookRegistry.installFast("o15:gesture-support", support) { chain ->
            if (LauncherGestureSettings.topXposed() && chain.getArg(3) == split)
                chain.proceed(Array<Any?>(6) { if (it == 4) false else chain.getArg(it) })
            else chain.proceed()
        }
        val offset = panel.getDeclaredField("centerPointHorizontalOffset").apply { isAccessible = true }
        val rotation = panel.getDeclaredField("currentRotation").apply { isAccessible = true }
        val rtl = panel.getDeclaredField("isRtl").apply { isAccessible = true }
        val floating = panel.getDeclaredField("isAppSupportFloatWindow").apply { isAccessible = true }
        val select = panel.getDeclaredMethod("calculateSelectedArea")
        ModernHookRegistry.installFast("o15:gesture-area", select) { chain ->
            val view = chain.thisObject as View
            if (!LauncherGestureSettings.topXposed() || !floating.getBoolean(view) || view.width <= 0) return@installFast chain.proceed()
            val right = !rtl.getBoolean(view) != (rotation.getInt(view) == 3)
            val native = offset.getInt(view)
            val towardFloating = if (right) native else -native
            val boundary = view.width * (0.5f - LauncherGestureSettings.widthXposed() / 100f)
            if (towardFloating < boundary) return@installFast chain.proceed()
            offset.setInt(view, if (right) view.width else -view.width)
            try { chain.proceed() } finally { offset.setInt(view, native) }
        }
        val attached = WeakHashMap<View, Float>()
        fun suppress(view: View) {
            if (LauncherGestureSettings.topXposed()) { attached.putIfAbsent(view, view.transitionAlpha); view.transitionAlpha = 0f }
        }
        HotReloadLifecycle.register("o15:gesture-panel", capture = { attached.keys.toList() },
            detach = { attached.forEach { (view, alpha) -> view.transitionAlpha = alpha }; attached.clear() },
            restore = { (it as? List<*>)?.filterIsInstance<View>()?.forEach(::suppress) })
        HotReloadLifecycle.afterCommit { SystemUiWindowViews.find(loader, panel::isInstance).forEach(::suppress) }
        for (name in listOf("onAttachedToWindow", "updateViewVisibility")) {
            ModernHookRegistry.installFast("o15:gesture-panel:$name", panel.getDeclaredMethod(name)) { chain ->
                chain.proceed().also { suppress(chain.thisObject as View) }
            }
        }
    }
}
