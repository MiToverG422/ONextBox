package com.mi.onextbox.lsp

import android.content.res.Configuration
import android.util.TypedValue
import android.view.View
import com.mi.onextbox.lsp.compat.HotReloadLifecycle

/** OOS 15 SystemUI snapshots these resources in the handle constructor. */
internal object Oxygen15HandleDimensions {
    fun install(loader: ClassLoader) {
        val host = HostClassLookup.load("com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle", false, loader)
        fun field(name: String) = host.getDeclaredField(name).apply { isAccessible = true }
        val radius = field("mRadius")
        val bottom = field("mHandleBottom")
        val height = field("mHeight")
        val pulseHeight = field("mAdditionalHeightForAnimation")
        val portrait = field("mPortraitWidth")
        val landscape = field("mLandscapeWidth")

        fun update(view: View, restore: Boolean) {
            val res = view.resources
            fun dimension(name: String, pkg: String = "com.android.systemui", offset: Boolean = false): Int? {
                val id = res.getIdentifier(name, "dimen", pkg)
                if (id == 0) return null
                if (!restore) return if (offset) res.getDimensionPixelOffset(id) else res.getDimensionPixelSize(id)
                // Read the host value even while our resource hooks are being detached.
                val raw = TypedValue()
                res.getValue(id, raw, true)
                return if (offset) TypedValue.complexToDimensionPixelOffset(raw.data, res.displayMetrics)
                    else TypedValue.complexToDimensionPixelSize(raw.data, res.displayMetrics)
            }
            dimension("navigation_handle_radius")?.let { radius.setInt(view, it) }
            dimension("navigation_handle_bottom")?.let { bottom.setInt(view, it) }
            dimension("navigation_handle_height", offset = true)?.takeIf { it > 0 }?.let {
                height.setInt(view, it)
                pulseHeight.setFloat(view, it * 2.3f)
            }
            val newPortrait = dimension("navigation_gesture_view_width", "oplus")
            val newLandscape = dimension("navigation_gesture_view_landscape_width", "oplus")
            if (newPortrait != null && newLandscape != null) {
                val oldPortrait = portrait.getInt(view)
                val oldLandscape = landscape.getInt(view)
                portrait.setInt(view, newPortrait)
                landscape.setInt(view, newLandscape)
                val params = view.layoutParams
                if (params != null) {
                    val newWidth = when {
                        params.width == oldPortrait && oldPortrait != oldLandscape -> newPortrait
                        params.width == oldLandscape && oldPortrait != oldLandscape -> newLandscape
                        params.width != oldPortrait -> params.width
                        res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE -> newLandscape
                        else -> newPortrait
                    }
                    if (params.width != newWidth) { params.width = newWidth; view.layoutParams = params }
                }
            }
            view.invalidate()
        }
        fun refresh(restore: Boolean) = SystemUiWindowViews.find(loader, host::isInstance).forEach { update(it, restore) }
        val owner = "navigation:o15-handle-dimensions"
        val keys = setOf(LspConfig.KEY_IMMERSIVE_NAVIGATION, LspConfig.KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH,
            "navigation_handle_length_dp") + ImmersiveNavigationRules.Geometry.entries.map { it.key }
        HotReloadLifecycle.register(owner, detach = { refresh(true) })
        HostPagePreferenceRefresh(owner, keys) { refresh(false) }.install()
    }
}
