package com.mi.onextbox.lsp

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.util.WeakHashMap

/** OOS 15 draws homeHandleColor directly and forwards gestures to handleValidTouchEvent. */
internal object Oxygen15HandleAutoHide {
    private const val HOST = "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle"
    private const val KEY = "navigation:o15-idle-handles"

    fun install(loader: ClassLoader) {
        val host = HostClassLookup.load(HOST, false, loader)
        val paintField = host.getDeclaredField("mPaint").apply { isAccessible = true }
        val draw = host.getDeclaredMethod("onDraw", Canvas::class.java)
        val touch = host.getDeclaredMethod("handleValidTouchEvent", MotionEvent::class.java)
        val handles = WeakHashMap<View, NavigationIdleFade>()
        val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                handles.remove(view)
                view.removeOnAttachStateChangeListener(this)
            }
        }

        fun watch(view: View): NavigationIdleFade = handles.getOrPut(view) {
            val fade = NavigationIdleFade(SystemClock.uptimeMillis())
            view.addOnAttachStateChangeListener(detachListener)
            view.postInvalidateDelayed(NavigationIdleFade.DELAY_MS)
            fade
        }
        HotReloadLifecycle.register(KEY, capture = { handles.keys.toList() }, detach = {
            handles.keys.toList().forEach { view ->
                view.removeOnAttachStateChangeListener(detachListener)
                view.invalidate()
            }
            handles.clear()
        }, restore = { state ->
            (state as? List<*>)?.filterIsInstance<View>()?.filter { it.isAttachedToWindow }?.forEach(::watch)
        })
        ModernHookRegistry.installFast("$KEY:touch", touch) { chain ->
            val view = chain.thisObject as View
            val action = (chain.getArg(0) as MotionEvent).actionMasked
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    watch(view).touchDown()
                    view.invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    watch(view).release(SystemClock.uptimeMillis())
                    view.postInvalidateDelayed(NavigationIdleFade.DELAY_MS)
                }
            }
            chain.proceed()
        }
        ModernHookRegistry.installFast("$KEY:draw", draw) { chain ->
            val view = chain.thisObject as View
            val fade = watch(view)
            val now = SystemClock.uptimeMillis()
            val opacity = fade.opacity(now)
            if (fade.isAnimating(now)) view.postInvalidateOnAnimation()
            if (opacity == 100) return@installFast chain.proceed()
            val paint = paintField.get(view) as Paint
            val originalAlpha = paint.alpha
            paint.alpha = ImmersiveNavigationRules.handleAlpha(originalAlpha, opacity)
            try { chain.proceed() } finally { paint.alpha = originalAlpha }
        }
        HotReloadLifecycle.afterCommit { SystemUiWindowViews.find(loader, host::isInstance).forEach(::watch) }
    }
}

internal class NavigationIdleFade(now: Long) {
    companion object {
        const val DELAY_MS = 3000L
        const val DURATION_MS = 250L
    }
    private var fadeAt = now + DELAY_MS
    private var touching = false

    fun touchDown() { touching = true }
    fun release(now: Long) {
        touching = false
        fadeAt = now + DELAY_MS
    }
    fun isAnimating(now: Long) = !touching && now >= fadeAt && now < fadeAt + DURATION_MS
    fun opacity(now: Long): Int {
        if (touching) return 100
        val elapsed = (now - fadeAt).coerceIn(0L, DURATION_MS)
        return 100 - (elapsed * 90 / DURATION_MS).toInt()
    }
}
