package com.mi.onextbox.lsp

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal object KeyguardGestureHandle {
    private const val OWNER = "keyguard-gesture-handle"
    private const val HOST = "com.oplus.systemui.keyguard.ui.view.OplusKeyguardBottomAreaView"
    private const val CONTROLLER = "com.android.systemui.statusbar.StatusBarStateControllerImpl"
    private const val NAVIGATION = "com.android.systemui.navigationbar.views.NavigationBar"
    private val feature = LspConfig.KeyguardFeature.GestureHandle
    private var area = WeakReference<FrameLayout>(null)
    private var handle = WeakReference<Handle>(null)
    private var status = WeakReference<Any>(null)
    private var navigationHidden: Boolean? = null
    private fun enabled() = LspConfig.isKeyguardFeatureEnabledXposed(feature)

    fun hook(loader: ClassLoader, oxygen15: Boolean = false) = SystemUiHookActivation.installReversible(
        OWNER, setOf(feature.key), ::enabled,
        legacyTarget = { target ->
            target is Method && when (target.declaringClass.name) {
                HOST -> target.name == "onAttachedToWindow" && target.parameterCount == 0
                CONTROLLER -> target.name == "setIsDozing" && isStateTarget(target)
                NAVIGATION -> target.name == "setWindowState" && target.parameterCount == 3
                else -> false
            }
        },
    ) {
        install(loader, oxygen15)
    }

    private fun isStateTarget(method: Method) =
        (method.name == "setState" && method.parameterCount == 2) ||
            (method.name == "setIsDozing" && method.parameterCount == 1)

    private fun install(loader: ClassLoader, oxygen15: Boolean) {
        val host = Reflect.findClassIfExists(if (oxygen15) "com.android.systemui.statusbar.phone.KeyguardBottomAreaView" else HOST, loader) ?: return
        val controller = Reflect.findClassIfExists(CONTROLLER, loader) ?: return
        val nav = Reflect.findClassIfExists(if (oxygen15) "com.android.systemui.navigationbar.NavigationBar" else NAVIGATION, loader)
        fun after(method: Method, action: (XposedInterface.Chain) -> Unit) {
            // Appearance and the lockscreen handle migrate their independent setState
            // after-actions as a pair when both old slots are present.
            ModernHookRegistry.installFastMigrating("$OWNER:${method.name}", method, 0) { chain ->
                val result = chain.proceed()
                if (enabled()) action(chain)
                result
            }
        }
        after(host.getDeclaredMethod(if (oxygen15) "onFinishInflate" else "onAttachedToWindow")) { chain ->
            val view = chain.thisObject as FrameLayout
            if (oxygen15 && !view.isAttachedToWindow) {
                view.post {
                    if (enabled() && view.isAttachedToWindow && view.display?.displayId == android.view.Display.DEFAULT_DISPLAY) {
                        area = WeakReference(view)
                        refresh()
                    }
                }
            } else if (view.display?.displayId == android.view.Display.DEFAULT_DISPLAY) {
                area = WeakReference(view)
                refresh()
            }
        }
        controller.declaredMethods.filter(::isStateTarget).forEach { method ->
            after(method) { chain ->
                val owner = chain.thisObject ?: return@after
                status = WeakReference(owner)
                refresh()
            }
        }
        nav?.declaredMethods?.firstOrNull { it.name == "setWindowState" && it.parameterCount == 3 }?.let { method ->
            after(method) { chain ->
                if (chain.getArg(0) == android.view.Display.DEFAULT_DISPLAY && chain.getArg(1) == 2) {
                    navigationHidden = chain.getArg(2) == 2
                    refresh()
                }
            }
        }
        fun restore(saved: Any?) {
            val values = saved as? Array<*>
            status = WeakReference(values?.getOrNull(0))
            navigationHidden = values?.getOrNull(1) as? Boolean
            area = WeakReference(values?.getOrNull(2) as? FrameLayout)
            refresh()
        }
        HotReloadLifecycle.register(OWNER, capture = { arrayOf(status.get(), navigationHidden, area.get()) }, detach = {
            removeHandle()
            area.clear()
            status.clear()
            navigationHidden = null
        }, restore = ::restore, resumeAfterRejection = ::refresh)
        HotReloadLifecycle.afterCommit {
            if (!HotReloadLifecycle.hasRestoredState(OWNER)) refresh()
        }
    }

    private fun refresh() {
        if (!HotReloadLifecycle.isRetiring) runCatching { update() }.onFailure {
            removeHandle()
            HookLog.w(OWNER, "Could not update lock screen handle", it)
        }
    }

    private fun update() {
        if (!enabled()) {
            if (handle.get() != null) removeHandle()
            return
        }
        val host = area.get()?.takeIf { it.isAttachedToWindow } ?: android.view.inspector.WindowInspector.getGlobalWindowViews()
            .firstNotNullOfOrNull { root ->
                val id = root.resources.getIdentifier("keyguard_bottom_area", "id", "com.android.systemui")
                (root.findViewById<View>(id) as? FrameLayout)?.takeIf { it.display?.displayId == android.view.Display.DEFAULT_DISPLAY }
            }?.also { area = WeakReference(it) } ?: return
        val controller = status.get() ?: run {
            val loader = host.javaClass.classLoader
            val dependency = Reflect.findClass("com.android.systemui.Dependency", loader).getField("sDependency").get(null)
                ?: return
            Reflect.callMethod(dependency, "getDependencyInner",
                Reflect.findClass("com.android.systemui.plugins.statusbar.StatusBarStateController", loader))
                ?.also { status = WeakReference(it) } ?: return
        }
        var view = handle.get()
        if (view?.parent !== host) {
            removeHandle()
            view = Handle(host.context)
            host.addView(view)
            handle = WeakReference(view)
        }
        val lockScreen = Reflect.callMethod(controller, "getState") == 1 && Reflect.callMethod(controller, "isDozing") == false
        view.showOnKeyguard(lockScreen, navigationHidden)
    }

    private fun removeHandle() {
        handle.get()?.let { (it.parent as? FrameLayout)?.removeView(it) }
        handle.clear()
    }

    private class Handle(context: Context) : View(context) {
        private var onKeyguard = false
        private var systemBarHidden: Boolean? = null
        private var gestural = false
        private val shape = GradientDrawable()
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = INVISIBLE
            background = shape
            applyStyle()
        }

        private fun dimen(name: String, pkg: String, fallbackDp: Int): Int {
            val id = resources.getIdentifier(name, "dimen", pkg)
            return if (id != 0) resources.getDimensionPixelSize(id)
            else (fallbackDp * resources.displayMetrics.density).roundToInt()
        }

        private fun applyStyle() {
            val navMode = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
            gestural = navMode != 0 && resources.getInteger(navMode) == 2
            val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val width = dimen(if (landscape) "navigation_gesture_view_landscape_width" else "navigation_gesture_view_width", "oplus", 108)
            val height = dimen("navigation_handle_height", "com.android.systemui", 4)
            layoutParams = FrameLayout.LayoutParams(width, height, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dimen("navigation_handle_bottom", "com.android.systemui", 2)
            }
            shape.cornerRadius = dimen("navigation_handle_radius", "com.android.systemui", 2).toFloat()
            val hints = runCatching {
                context.getSystemService(WallpaperManager::class.java)?.getWallpaperColors(WallpaperManager.FLAG_LOCK)?.colorHints
            }.getOrNull() ?: 0
            shape.setColor(if (hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) Color.BLACK else Color.WHITE)
        }

        fun showOnKeyguard(show: Boolean, navigationHidden: Boolean?) {
            onKeyguard = show
            systemBarHidden = navigationHidden
            updateVisibility(rootWindowInsets)
        }

        private fun updateVisibility(insets: WindowInsets?) {
            val hidden = systemBarHidden ?: (insets?.isVisible(WindowInsets.Type.navigationBars()) == false)
            visibility = if (gestural && onKeyguard && hidden) VISIBLE else INVISIBLE
        }

        override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
            updateVisibility(rootWindowInsets ?: insets)
            return super.onApplyWindowInsets(insets)
        }

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            applyStyle()
        }
    }
}
