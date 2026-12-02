package com.mi.onextbox.lsp

import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.IdentityHashMap

internal object PinSwipeInputHooker {
    private const val TAG = "ONextBox-PinSwipe"
    private const val DIAL = "com.coui.appcompat.passworddial.COUIPasswordDial"
    private const val KEY = "com.coui.appcompat.passworddial.key.PasswordDialKeyView"
    private val feature = LspConfig.KeyguardFeature.SwipePinInput
    private val hosts = setOf("com.oplus.keyguard.security.view.OplusKeyguardPinView",
        "com.oplus.keyguard.security.view.OplusKeyguardFixedPinView")
    private class Gesture(val dial: ViewGroup, val keys: List<View>, event: MotionEvent,
        val slop: Int, first: Int) {
        val state = PinSwipeGesture(first)
        val feedback = PinSwipeNativeClick()
        val x = event.rawX
        val y = event.rawY
        private val downTime = event.downTime
        private val source = event.source
        private val meta = event.metaState
        var cancelled = false

        fun cancelInitialPress(key: View) {
            if (cancelled || state.sliding || !key.isAttachedToWindow) return
            val cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL,
                key.width / 2f, key.height / 2f, meta).apply { this.source = this@Gesture.source }
            try { key.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
        }
    }
    private val gestures = IdentityHashMap<View, Gesture>()
    private var dispatchingNativeTouch = false
    private fun enabled() = LspConfig.isKeyguardFeatureEnabledXposed(feature)

    fun hook(loader: ClassLoader) = SystemUiHookActivation.installReversible(TAG, setOf(feature.key), ::enabled) {
        install(loader)
    }

    private fun install(loader: ClassLoader) {
        runCatching {
            val keyClass = ModernReflect.findClass(KEY, loader)
            ModernHookRegistry.installFast("$TAG:release-click", View::class.java.getDeclaredMethod("performClick")) { chain ->
                if (PinSwipeNativeClick.suppressesClick(chain.thisObject)) false else chain.proceed()
            }
            ModernHookRegistry.installCompat(TAG, keyClass.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java),
                object : ModernMethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (dispatchingNativeTouch) return
                        val key = param.thisObject as? View ?: return
                        val event = param.args[0] as? MotionEvent ?: return
                        if (handle(key, event)) param.result = true
                    }
                })
            val dialClass = ModernReflect.findClass(DIAL, loader)
            ModernHookRegistry.installCompat("$TAG:detach", dialClass.getDeclaredMethod("onDetachedFromWindow"),
                object : ModernMethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        gestures.entries.removeAll {
                            if (it.value.dial !== param.thisObject) false
                            else { nativeTouch { it.value.feedback.release(cancelled = true) }; true }
                        }
                    }
                })
            HotReloadLifecycle.register(TAG, detach = ::cancelGestures)
        }.onFailure {
            ModernHookRegistry.unhook(TAG)
            ModernHookRegistry.unhookPrefix("$TAG:")
            cancelGestures()
            HookLog.w(TAG, "PIN swipe unavailable; native input retained", it)
        }
    }

    private fun cancelGestures() {
        val active = gestures.entries.map { it.key to it.value }
        gestures.clear()
        active.forEach { (key, gesture) ->
            try {
                nativeTouch {
                    gesture.feedback.release(cancelled = true)
                    gesture.cancelInitialPress(key)
                }
            } finally {
                key.parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }

    private fun dialFor(key: View): ViewGroup? {
        var parent = key.parent
        var dial: ViewGroup? = null
        while (parent is View) {
            if (parent.javaClass.name == DIAL) dial = parent as? ViewGroup
            if (parent.javaClass.name in hosts) return dial
            parent = parent.parent
        }
        return null
    }

    private fun keysIn(root: ViewGroup): List<View> = buildList {
        fun visit(view: View) {
            if (view.javaClass.name == KEY) add(view)
            else if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(root)
    }

    private fun available(view: View): Boolean {
        if (!view.isAttachedToWindow || !view.isShown || !view.isClickable) return false
        var current: View? = view
        while (current != null) {
            if (!current.isEnabled || current.alpha <= 0f) return false
            current = current.parent as? View
        }
        return true
    }
    private fun cancelNative(key: View, event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        try { nativeTouch { key.dispatchTouchEvent(cancel) } } finally { cancel.recycle() }
    }

    private inline fun nativeTouch(block: () -> Unit) {
        val previous = dispatchingNativeTouch
        dispatchingNativeTouch = true
        try { block() } finally { dispatchingNativeTouch = previous }
    }

    private fun handle(key: View, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gestures.remove(key)?.let { nativeTouch { it.feedback.release(cancelled = true) } }
            if (!enabled() || !available(key) || event.pointerCount != 1 ||
                key.context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return false
            val dial = dialFor(key) ?: return false
            val keys = keysIn(dial)
            if (keys.size != 10 || keys.any { !available(it) }) return false
            gestures[key] = Gesture(dial, keys, event,
                ViewConfiguration.get(key.context).scaledTouchSlop, keys.indexOf(key))
            key.parent?.requestDisallowInterceptTouchEvent(true)
            return false
        }
        val gesture = gestures[key] ?: return false
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            gestures.remove(key)
            nativeTouch { gesture.feedback.release(cancelled = action == MotionEvent.ACTION_CANCEL) }
            key.parent?.requestDisallowInterceptTouchEvent(false)
            return gesture.state.sliding || gesture.cancelled
        }
        if (gesture.cancelled) return true
        if (!enabled() || event.pointerCount != 1 || !gesture.dial.isShown || !available(key)) {
            nativeTouch { gesture.feedback.release(cancelled = true) }
            cancelNative(key, event)
            gesture.cancelled = true
            return true
        }
        if (action != MotionEvent.ACTION_MOVE) return gesture.state.sliding
        val bounds = Rect()
        fun sample(x: Float, y: Float) {
            val hit = gesture.keys.indexOfFirst { candidate ->
                available(candidate) && candidate.getGlobalVisibleRect(bounds) && bounds.contains(x.toInt(), y.toInt())
            }
            val dx = x - gesture.x
            val dy = y - gesture.y
            val wasSliding = gesture.state.sliding
            val clicks = gesture.state.move(hit, dx * dx + dy * dy > gesture.slop * gesture.slop)
            if (hit < 0) nativeTouch { gesture.feedback.release() }
            if (!wasSliding && gesture.state.sliding) {
                nativeTouch { PinSwipeNativeClick.releaseInitial(key, event) }
                key.parent?.requestDisallowInterceptTouchEvent(true)
            }
            for ((position, index) in clicks.withIndex()) {
                val target = gesture.keys[index]
                if (!enabled() || !gesture.dial.isShown || !available(target)) break
                // The initial DOWN already played feedback before the swipe took over.
                val reuseInitialDown = !wasSliding && position == 0
                nativeTouch { gesture.feedback.perform(target, event, reuseInitialDown) }
            }
        }
        for (i in 0 until event.historySize) {
            sample(event.getHistoricalX(i) + event.rawX - event.x,
                event.getHistoricalY(i) + event.rawY - event.y)
        }
        sample(event.rawX, event.rawY)
        return gesture.state.sliding
    }
}
