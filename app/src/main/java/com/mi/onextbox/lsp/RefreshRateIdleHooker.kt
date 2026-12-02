package com.mi.onextbox.lsp

import android.os.Handler
import android.view.Display
import android.view.MotionEvent
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * system_server side of RefreshRateIdleRules.
 *
 * OplusRefreshRatePolicyImpl.defaultPickPreferredId() returns the final rate id (after the OEM DC limit)
 * that getPreferredModeIdInternal turns into the display mode. While idle, a 165 Hz result becomes 120 Hz.
 * Touches come from a pointer listener on the default display; changes are applied with the OEM's own
 * requestUpadate(reason) on the policy handler.
 */
internal object RefreshRateIdleHooker {
    private const val TAG = "ONextBox-LSP"
    private const val CLS_POLICY = "com.android.server.wm.OplusRefreshRatePolicyImpl"
    private const val LISTENER = "android.view.WindowManagerPolicyConstants\$PointerEventListener"
    private const val REASON = "onextbox-165-idle"

    private val state = RefreshRateIdleRules.State()
    @Volatile private var boundPolicy: Any? = null
    @Volatile private var handler: Handler? = null
    @Volatile private var requestUpdate: Method? = null
    @Volatile private var failureLogged = false
    @Volatile private var pickSeen = false

    private val expiry = Runnable { if (state.expire()) update() }

    fun hook(classLoader: ClassLoader?, packageName: String): Int {
        val installed = runCatching {
            val policy = ModernReflect.findClass(CLS_POLICY, classLoader)
            val pick = ModernReflect.findMethodExact(policy, "defaultPickPreferredId", emptyArray())
            check(pick.returnType == Int::class.javaPrimitiveType)
            requestUpdate = ModernReflect.findMethodExact(policy, "requestUpadate", arrayOf(String::class.java))
            ModernHookRegistry.installFast("refresh-165-idle:pick", pick, XposedInterface.Hooker(::intercept))
            // defaultPickPreferredId is tiny and ART inlines it into its callers, which bypasses the hook.
            for (name in listOf("getPreferredModeIdInternal", "getPreferredModeId")) {
                runCatching {
                    val caller = ModernReflect.findMethodExact(
                        policy, name, arrayOf(Float::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
                    )
                    check(ModernHookRuntime.requireModule().deoptimize(caller)) { "deoptimize returned false" }
                }.onFailure { HookLog.w(TAG, "165 Hz idle caller deoptimization unavailable: $name", it) }
            }
        }.onFailure { HookLog.w(TAG, "165 Hz idle hook unavailable in $packageName", it) }.isSuccess
        if (installed) HookLog.i(TAG, "165 Hz idle hook installed in $packageName")
        return if (installed) 1 else 0
    }

    private fun intercept(chain: XposedInterface.Chain): Any? {
        val raw = chain.proceed()
        val result = raw as? Int ?: return raw
        if (!pickSeen) { pickSeen = true; HookLog.i(TAG, "165 Hz idle pick reached (rate id $result)") }
        return runCatching {
            if (!active()) {
                if (state.reset()) update()
                return@runCatching result
            }
            val policy = chain.thisObject ?: return@runCatching result
            if (ModernReflect.getIntField(policy, "mDisplayId") != Display.DEFAULT_DISPLAY) return@runCatching result
            if (boundPolicy !== policy) bind(policy)
            RefreshRateIdleRules.pick(result, state.idle)
        }.onFailure {
            if (!failureLogged) { failureLogged = true; HookLog.w(TAG, "165 Hz idle skipped", it) }
        }.getOrDefault(result)
    }

    /**
     * Part of "unlock native extreme refresh rate": the same switch that adds 165 Hz to the Settings menu.
     * The older forced-165 hook and the "no LTPO downshift" option both win over this feature.
     */
    private fun active(): Boolean = LspConfig.isSettingsRefreshRateUnlockedXposed() &&
        !LspConfig.isExtremeRefresh165EnabledXposed() &&
        !SettingsFixedRefreshRateHooker.hasFixedSelection()

    private fun bind(policy: Any) {
        boundPolicy = policy
        val policyHandler = ModernReflect.getObjectField(policy, "mHandler") as Handler
        handler = policyHandler
        val display = checkNotNull(ModernReflect.getObjectField(policy, "mDisplayContent"))
        val listenerType = Class.forName(LISTENER, false, display.javaClass.classLoader)
        val listener = Proxy.newProxyInstance(listenerType.classLoader, arrayOf(listenerType)) { proxy, method, args ->
            when (method.name) {
                "onPointerEvent" -> { (args?.firstOrNull() as? MotionEvent)?.let(::onPointer); null }
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "ONextBox165IdleListener"
                else -> null
            }
        }
        val register = ModernReflect.findMethodExact(display.javaClass, "registerPointerEventListener", arrayOf(listenerType))
        // Registering touches the input dispatcher's listener list; do it off the caller's (WM) lock.
        policyHandler.post {
            runCatching { register.invoke(display, listener) }
                .onSuccess { HookLog.i(TAG, "165 Hz idle listener registered") }
                .onFailure { HookLog.w(TAG, "165 Hz idle listener unavailable", it); boundPolicy = null }
        }
        // Start the idle countdown even if the screen is not touched after boot.
        policyHandler.postDelayed(expiry, RefreshRateIdleRules.IDLE_DELAY_MS)
    }

    private fun onPointer(event: MotionEvent) {
        val h = handler ?: return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> {
                h.removeCallbacks(expiry)
                if (state.touch()) update()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                state.release()
                h.removeCallbacks(expiry)
                h.postDelayed(expiry, RefreshRateIdleRules.IDLE_DELAY_MS)
            }
        }
    }

    private fun update() {
        val policy = boundPolicy ?: return
        val method = requestUpdate ?: return
        val h = handler ?: return
        h.post { runCatching { method.invoke(policy, REASON) } }
    }
}
