package com.mi.onextbox.lsp.compat

import java.lang.reflect.Executable

/** Owns only the hooks and resources installed by one reversible feature activation. */
internal class HookActivationScope(private val featureKey: String? = null) {
    private val cleanup = arrayListOf<() -> Unit>()
    private val slots = HotReloadHookIds<Executable>()
    @Volatile var active = true
        private set

    /** Restart numbering on reactivation. Other features on the same method keep their IDs. */
    fun nextHookId(target: Executable): String? = featureKey?.let {
        "$ID_PREFIX$it:${slots.nextSlot(target)}"
    }

    fun run(action: () -> Unit) {
        if (!active) return
        val previous = installedBy.get()
        installedBy.set(this)
        try {
            action()
        } finally {
            if (previous == null) installedBy.remove() else installedBy.set(previous)
        }
    }

    fun own(dispose: () -> Unit) {
        val cancel = synchronized(cleanup) {
            if (active) {
                cleanup += dispose
                false
            } else true
        }
        if (cancel) dispose()
    }

    fun close() {
        val actions = synchronized(cleanup) {
            active = false
            cleanup.asReversed().toList().also { cleanup.clear() }
        }
        var failure: Throwable? = null
        actions.forEach { dispose ->
            runCatching(dispose).onFailure {
                val first = failure
                if (first == null) failure = it else if (first !== it) first.addSuppressed(it)
            }
        }
        failure?.let { throw it }
    }

    companion object {
        internal const val ID_PREFIX = "onextbox.activation.v1:"
        private val installedBy = ThreadLocal<HookActivationScope>()
        val current: HookActivationScope? get() = installedBy.get()
    }
}
