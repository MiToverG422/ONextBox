package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/**
 * ONextBox's independently designed adapter from its before/after callbacks to
 * the API 102 interceptor chain.
 */
internal object ModernHookBridge {
    private data class FailureKey(val phase: String, val method: Executable, val errorType: Class<*>)
    private val failures = HookFailureLimiter<FailureKey>()
    /**
     * Direct API 102 path for methods called at frame/policy frequency. Unlike [hookMethod], this
     * does not allocate a compatibility MethodHookParam or copy the immutable argument list.
     */
    fun hookMethodFast(
        executable: Executable,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle = hookMethodFast(executable, null, hooker)

    fun hookMethodFast(
        executable: Executable,
        hookId: String?,
        hooker: XposedInterface.Hooker,
        legacySlot: Int? = null,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
    ): XposedInterface.HookHandle {
        executable.isAccessible = true
        val profile = AdaptationHookGate.bind()
        val owner = HookActivationScope.current
        return ModernHotReloadSession.install(executable, hookId, legacySlot = legacySlot, priority = priority, hooker = { chain ->
            if (owner?.active == false || !AdaptationHookGate.isActive(profile)) chain.proceed()
            else HotReloadLifecycle.withInfrastructureHook({ chain.proceed() }) { hooker.intercept(chain) }
        })
    }

    /** Recovery/real-value protection only: must remain active while feature hooks are gated. */
    fun hookInfrastructureFast(
        executable: Executable,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle {
        executable.isAccessible = true
        return ModernHotReloadSession.install(executable) { chain ->
            HotReloadLifecycle.withInfrastructureHook({ chain.proceed() }) { hooker.intercept(chain) }
        }
    }

    fun hookMethod(
        executable: Executable,
        callback: ModernMethodHook,
    ): XposedInterface.HookHandle = hookMethod(executable, callback, null)

    fun hookMethod(
        executable: Executable,
        callback: ModernMethodHook,
        hookId: String?,
        legacySlot: Int? = null,
    ): XposedInterface.HookHandle {
        executable.isAccessible = true
        val profile = AdaptationHookGate.bind()
        val owner = HookActivationScope.current
        return ModernHotReloadSession.install(executable, hookId, legacySlot = legacySlot, hooker = { chain ->
            if (owner?.active == false || !AdaptationHookGate.isActive(profile)) chain.proceed()
            else HotReloadLifecycle.withInfrastructureHook({ chain.proceed() }) { intercept(chain, callback) }
        })
    }

    fun hookAllMethods(
        hookClass: Class<*>,
        methodName: String,
        callback: XposedInterface.Hooker,
    ): Set<XposedInterface.HookHandle> = installGroup(
        hookClass.declaredMethods.filter { it.name == methodName }, callback,
    )

    fun hookAllConstructors(
        hookClass: Class<*>,
        callback: XposedInterface.Hooker,
    ): Set<XposedInterface.HookHandle> = installGroup(hookClass.declaredConstructors.asList(), callback)

    /** A rejected overload must not leave an unowned subset of a group in the host. */
    private fun installGroup(
        targets: List<Executable>,
        callback: XposedInterface.Hooker,
    ): Set<XposedInterface.HookHandle> {
        val handles = linkedSetOf<XposedInterface.HookHandle>()
        try {
            for (target in targets) handles += hookMethodFast(target, callback)
        } catch (failure: Throwable) {
            for (handle in handles.toList().asReversed()) {
                runCatching { handle.unhook() }.onFailure {
                    if (it !== failure) failure.addSuppressed(it)
                }
            }
            throw failure
        }
        return handles
    }

    fun hookAllMethods(
        hookClass: Class<*>,
        methodName: String,
        callback: ModernMethodHook,
    ): Set<XposedInterface.HookHandle> = hookClass.declaredMethods
        .asSequence()
        .filter { it.name == methodName }
        .map { hookMethod(it, callback) }
        .toSet()

    fun hookAllConstructors(
        hookClass: Class<*>,
        callback: ModernMethodHook,
    ): Set<XposedInterface.HookHandle> = hookClass.declaredConstructors
        .asSequence()
        .map { hookMethod(it, callback) }
        .toSet()

    private fun intercept(
        chain: XposedInterface.Chain,
        callback: ModernMethodHook,
    ): Any? {
        val param = ModernMethodHook.MethodHookParam(
            method = chain.executable,
            thisObject = chain.thisObject,
            args = chain.args.toTypedArray(),
        )

        val beforeSucceeded = runCallback("before", chain.executable) {
            callback.beforeHookedMethod(param)
        }
        if (!beforeSucceeded) param.resetAfterBeforeFailure()

        var result: Any? = null
        var throwable: Throwable? = null
        if (param.returnEarly) {
            result = param.result
            throwable = param.throwable
        } else {
            try {
                result = chain.proceed(param.args)
            } catch (error: Throwable) {
                throwable = error
            }
        }

        param.beginAfter(result, throwable)
        val afterSucceeded = runCallback("after", chain.executable) {
            callback.afterHookedMethod(param)
        }
        if (!afterSucceeded) param.beginAfter(result, throwable)
        return param.resultOrThrow()
    }

    private inline fun runCallback(
        phase: String,
        executable: Executable,
        block: () -> Unit,
    ): Boolean {
        return runCatching(block).fold(
            onSuccess = { true },
            onFailure = { error ->
                val suppressed = failures.record(
                    FailureKey(phase, executable, error.javaClass), android.os.SystemClock.uptimeMillis(),
                )
                if (suppressed != null) com.mi.onextbox.diagnostics.RuntimeDiagnostics.event(
                    "callback_failure", executable.toString(), "$phase: $error")
                if (suppressed != null) ModernHookRuntime.log(
                    priority = android.util.Log.ERROR,
                    tag = "ONextBox-LSP",
                    message = "$phase callback failed: ${executable.declaringClass.name}#${executable.name}" +
                        if (suppressed > 0) " ($suppressed repeated failures suppressed)" else "",
                    throwable = error,
                )
                false
            },
        )
    }
}
