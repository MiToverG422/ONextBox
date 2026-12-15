package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** One invocation, including the outcome observed by a paired postprocessor. */
internal class HookCall(private val chain: XposedInterface.Chain) {
    val method: Executable get() = chain.executable
    val thisObject: Any? get() = chain.thisObject
    private var arguments: Array<Any?>? = null
    val args: Array<Any?> get() = arguments ?: chain.args.toTypedArray().also { arguments = it }
    val argumentsView: List<Any?> get() = arguments?.asList() ?: chain.args
    val argCount: Int get() = chain.args.size

    // Keep null overrides distinct from the absence of a write.
    operator fun get(index: Int): Any? {
        val edits = arguments
        return if (edits == null) chain.getArg(index) else edits[index]
    }
    operator fun set(index: Int, value: Any?) { args[index] = value }
    fun argOrNull(index: Int): Any? = if (index in 0 until argCount) this[index] else null

    private var answered = false
    private var value: Any? = null
    private var failure: Throwable? = null
    private var cleanup: MutableList<() -> Unit>? = null
    var result: Any?
        get() = value
        set(newValue) {
            value = newValue
            failure = null
            answered = true
        }
    var throwable: Throwable?
        get() = failure
        set(error) {
            failure = error
            if (error != null) answered = true
        }

    /** Per-call state, never shared across recursive calls or class loaders. */
    var attachment: Any? = null

    fun onExit(action: () -> Unit) {
        val actions = cleanup ?: ArrayList<() -> Unit>(2).also { cleanup = it }
        actions.add(action)
    }

    internal fun release() {
        val actions = cleanup ?: return
        cleanup = null
        for (i in actions.indices.reversed()) {
            try {
                actions[i]()
            } catch (error: Throwable) {
                HookInterceptor.report("cleanup", method, error)
            }
        }
    }

    internal fun rollbackBefore() {
        release()
        arguments = null
        answered = false
        value = null
        failure = null
    }

    internal fun proceedOrReturn(): Any? {
        if (answered) return outcome()
        val edits = arguments
        return if (edits == null) chain.proceed() else chain.proceed(edits)
    }

    internal fun record(value: Any?, failure: Throwable?) {
        this.value = value
        this.failure = failure
    }

    internal fun outcome(): Any? {
        failure?.let { throw it }
        return value
    }
}

/**
 * API 102 interceptor. A failing preprocessor cannot leak partially rewritten
 * arguments into the host. A failing postprocessor cannot replay the original
 * or swallow its exception. Direct hot paths can still use Chain without a frame.
 */
internal class HookInterceptor(
    private val before: ((HookCall) -> Unit)? = null,
    private val after: ((HookCall) -> Unit)? = null,
) : XposedInterface.Hooker {
    init { require(before != null || after != null) }

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val call = HookCall(chain)
        try {
            if (before != null) try {
                before.invoke(call)
            } catch (error: Throwable) {
                call.rollbackBefore()
                report("before", call.method, error)
            }
            if (after == null) return call.proceedOrReturn()
            var value: Any? = null
            var failure: Throwable? = null
            try {
                value = call.proceedOrReturn()
            } catch (original: Throwable) {
                failure = original
            }
            call.record(value, failure)
            try {
                after.invoke(call)
            } catch (error: Throwable) {
                call.record(value, failure)
                report("after", call.method, error)
            }
            return call.outcome()
        } finally {
            call.release()
        }
    }

    private data class FailureKey(val phase: String, val method: Executable, val errorType: Class<*>)

    companion object {
        private val failures = HookFailureLimiter<FailureKey>()

        fun report(phase: String, method: Executable, error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            // Diagnostics must not modify the outcome of a method already executed.
            runCatching {
                val suppressed = failures.record(
                    FailureKey(phase, method, error.javaClass), android.os.SystemClock.uptimeMillis(),
                ) ?: return
                com.mi.onextbox.diagnostics.RuntimeDiagnostics.event("callback_failure", method.toString(), "$phase: $error")
                ModernHookRuntime.log(
                    android.util.Log.ERROR, "ONextBox-LSP",
                    "$phase callback failed: ${method.declaringClass.name}#${method.name}" +
                        if (suppressed > 0) " ($suppressed repeated failures suppressed)" else "",
                    error,
                )
            }
        }
    }
}
