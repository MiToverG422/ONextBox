package com.mi.onextbox.lsp

import android.view.View
import android.widget.FrameLayout
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.util.WeakHashMap

// GONE views skip measurement. A threshold crossing, preference change or
// hot-unload must not reuse the last visible sample's text layouts.
internal fun FrameLayout.remeasureSpeedLabels() {
    if (visibility != View.VISIBLE) return
    for (i in 0 until childCount) getChildAt(i).forceLayout()
    requestLayout()
}

internal class NetworkSpeedVisibility(viewClass: Class<*>, stateClass: Class<*>) {
    private val copy = stateClass.getDeclaredMethod("copy")
    private val speed = stateClass.getDeclaredMethod("getSpeedText")
    private val visible = stateClass.getDeclaredMethod("getVisible")
    private val setVisible = stateClass.getDeclaredMethod("setVisible", Boolean::class.javaPrimitiveType)
    private val currentState = viewClass.getDeclaredField("mState").apply { isAccessible = true }
    private val nativeApply = ModernHookRuntime.requireModule().getInvoker(
        viewClass.getDeclaredMethod("applyNetworkState", stateClass),
    ).setType(XposedInterface.Invoker.Type.ORIGIN)
    private val hiddenStates = WeakHashMap<FrameLayout, Any>()

    init {
        require(copy.returnType == stateClass && currentState.type == stateClass)
        require(speed.returnType == Long::class.javaPrimitiveType && visible.returnType == Boolean::class.javaPrimitiveType)
    }

    fun hidden(view: FrameLayout) = hiddenStates.containsKey(view)

    fun filter(view: FrameLayout, state: Any?, settings: NetworkSpeedSettings.State): Any? {
        if (state == null || !settings.hideLowSpeed) {
            hiddenStates.remove(view)
            return state
        }
        if (visible.invoke(state) == true && NetworkSpeedRules.hideLowSpeed(
                speed.invoke(state) as Long, settings.hideLowSpeed, settings.lowSpeedThresholdKbps,
            )) {
            val original = copy.invoke(state)!!
            val filtered = copy.invoke(state)!!
            setVisible.invoke(filtered, false)
            hiddenStates[view] = original
            return filtered
        }
        hiddenStates.remove(view)
        return state
    }

    fun refresh(view: FrameLayout, settings: NetworkSpeedSettings.State) {
        val original = hiddenStates[view] ?: (if (settings.hideLowSpeed) currentState.get(view) else null) ?: return
        val filtered = filter(view, original, settings)
        nativeApply.invokeSpecial(view, filtered)
    }

    fun restore(view: FrameLayout) {
        val original = hiddenStates[view] ?: return
        nativeApply.invokeSpecial(view, original)
        hiddenStates.remove(view)
        view.remeasureSpeedLabels()
    }

    fun restoreAll() = hiddenStates.keys.toList().forEach(::restore)
}
