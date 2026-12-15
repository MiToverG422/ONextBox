package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** All business interceptors run through the same API 102 ownership and callback gates. */
internal object ModernHookBridge {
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
}
