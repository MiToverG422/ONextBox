package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookActivationScope

/** Reuse discovered host and plugin loaders when their draw hooks are enabled again. */
internal class GlassDrawHookLoaders {
    private val known = linkedSetOf<ClassLoader>()
    private var active: ((ClassLoader) -> Unit)? = null

    @Synchronized
    fun observe(loader: ClassLoader, register: () -> Unit) {
        if (!known.add(loader)) return
        if (known.size == 1) register() else active?.invoke(loader)
    }

    @Synchronized
    fun install(late: Boolean, install: (ClassLoader, Boolean) -> Unit) {
        val owner = checkNotNull(HookActivationScope.current)
        val additional: (ClassLoader) -> Unit = { loader -> owner.run { install(loader, true) } }
        active = additional
        owner.own { synchronized(this) { if (active === additional) active = null } }
        known.toList().forEach { install(it, late) }
    }
}
