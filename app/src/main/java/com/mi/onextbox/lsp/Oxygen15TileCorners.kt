package com.mi.onextbox.lsp

import android.content.Context
import android.view.View
import android.view.ViewOutlineProvider
import com.mi.onextbox.lsp.QsTileCornerSettings.Size
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.function.Function

internal object Oxygen15TileCorners {
    private const val OWNER = "o15:tile-corners"
    private val keys = setOf(QsTileCornerSettings.ENABLED, Size.OneXOne.key, Size.TwoXOne.key)

    fun hook(loader: ClassLoader) = SystemUiHookActivation.installReversible(
        OWNER, keys, { radius(Size.OneXOne) != null || radius(Size.TwoXOne) != null },
    ) { install(loader) }

    private fun radius(size: Size) = QsTileCornerSettings.radiusXposed(size)

    private fun install(loader: ClassLoader) {
        val tile = loader.loadClass("com.oplus.systemui.qs.base.tile.OplusQSTileBaseView")
        val highlight = loader.loadClass("com.oplus.systemui.qs.base.tile.OplusQSHighlightTileView")
        val info = loader.loadClass("com.oplus.systemui.qs.base.widget.QsViewInfoProvider")
        val getBackground = info.getMethod("getBackgroundView")
        val getProxy = tile.getMethod("getBackgroundProxy")
        val highlightProxy = highlight.getDeclaredField("mBackgroundProxy").apply { isAccessible = true }
        val proxy = getProxy.returnType
        val ownerField = proxy.getDeclaredField("qsView").apply { isAccessible = true }
        val ensure = proxy.getDeclaredMethod("ensureBgOutlineProvider")
        val provider = ensure.returnType
        val factory = provider.getMethod("getQsViewRoundRectOutlineProvider", View::class.java,
            Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Function::class.java)
        val invalidate = provider.getMethod("invalidateOutline")
        val smooth = provider.getMethod("refreshSmoothRound")
        val entries = WeakHashMap<View, Pair<WeakReference<ViewOutlineProvider>, WeakReference<ViewOutlineProvider>>>()
        fun size(owner: Any?) = when {
            highlight.isInstance(owner) -> Size.TwoXOne
            tile.isInstance(owner) -> Size.OneXOne
            else -> null
        }
        fun restore(view: View) {
            val (native, custom) = entries.remove(view) ?: return
            if (custom.get() != null && view.outlineProvider === custom.get()) {
                view.outlineProvider = native.get()
                native.get()?.let {
                    invalidate.invoke(it)
                    smooth.invoke(it)
                }
                view.invalidateOutline()
            }
        }
        val onLayout = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int,
                oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                if (r - l != oldR - oldL || b - t != oldB - oldT)
                    entries[view]?.second?.get()?.let { invalidate.invoke(it) }
            }
        }
        ModernHookRegistry.installFast("$OWNER:outline", ensure) { chain ->
            val native = chain.proceed() as? ViewOutlineProvider ?: return@installFast null
            val owner = ownerField.get(chain.thisObject)
            val target = size(owner) ?: return@installFast native
            val view = getBackground.invoke(owner) as? View ?: return@installFast native
            if (radius(target) == null) {
                view.removeOnLayoutChangeListener(onLayout)
                restore(view)
                return@installFast native
            }
            entries[view]?.takeIf { it.first.get() === native }?.second?.get()?.let { return@installFast it }
            val host = WeakReference(view)
            val shape = Function<Context, Float> {
                val v = host.get()
                if (v == null) 0f else QsTileCornerRules.pixels(radius(target) ?: 0, v.width, v.height) ?: 0f
            }
            val custom = factory.invoke(null, view, true, false, shape) as ViewOutlineProvider
            entries[view] = WeakReference(native) to WeakReference(custom)
            view.removeOnLayoutChangeListener(onLayout)
            view.addOnLayoutChangeListener(onLayout)
            custom
        }
        val refresh = Runnable {
            SystemUiWindowViews.find(loader) { size(it) != null }.forEach { tileView ->
                val view = getBackground.invoke(tileView) as? View ?: return@forEach
                // The ROM disables outlines for some bitmap themes.
                if (!provider.isInstance(view.outlineProvider)) return@forEach
                val proxyObject = (if (highlight.isInstance(tileView)) highlightProxy.get(tileView) else getProxy.invoke(tileView))
                    ?: return@forEach
                val outline = ensure.invoke(proxyObject) as? ViewOutlineProvider ?: return@forEach
                view.outlineProvider = outline
                invalidate.invoke(outline)
                smooth.invoke(outline)
                view.invalidateOutline()
            }
        }
        HotReloadLifecycle.register("$OWNER:layers", detach = {
            entries.keys.toList().forEach { it.removeOnLayoutChangeListener(onLayout); restore(it) }
        })
        HostPagePreferenceRefresh(OWNER, keys, refresh::run).install()
    }
}
