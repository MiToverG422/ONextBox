package com.mi.onextbox.lsp

/** Selects observers once per preference publication, including revision-only notifications. */
internal class SystemUiActivationChanges<T>(private val globalKeys: Set<String>, private val revisionKey: String) {
    private val observers = linkedMapOf<T, Set<String>>()
    private val forced = linkedSetOf<T>()
    private var baseline: Map<String, Any?> = emptyMap()
    private var previousReady: Boolean? = null
    private var published = false
    private var invalidateAll = false
    val isEmpty: Boolean get() = observers.isEmpty()

    fun add(observer: T, keys: Set<String>, refresh: Boolean) {
        observers[observer] = keys.toSet()
        if (refresh) forced.add(observer)
    }

    fun remove(observer: T) {
        observers.remove(observer)
        forced.remove(observer)
        if (observers.isEmpty()) {
            baseline = emptyMap()
            previousReady = null
            published = false
            invalidateAll = false
        }
    }

    fun changed(key: String?): Boolean {
        if (key != null && key != revisionKey && key !in globalKeys && observers.values.none { key in it }) return false
        published = true
        if (key == null) invalidateAll = true
        return true
    }

    fun force(matches: (T) -> Boolean): Boolean = forced.addAll(observers.keys.filter(matches))

    fun drain(values: Map<String, Any?>, ready: Boolean = true): List<T> {
        val readyChanged = previousReady != null && previousReady != ready
        previousReady = ready
        val global = invalidateAll || readyChanged || published && globalKeys.any { baseline[it] != values[it] }
        val result = observers.filter { (observer, keys) ->
            observer in forced || global || published && keys.any { baseline[it] != values[it] }
        }.keys.toList()
        val watched = globalKeys + observers.values.flatten()
        baseline = watched.associateWith { key ->
            val value = values[key]
            if (value is Set<*>) value.toSet() else value
        }
        forced.clear()
        published = false
        invalidateAll = false
        return result
    }
}

/** Retains ownership when an irreversible partial installation or failed cleanup may leave hooks. */
internal class SystemUiActivationState(private val reversible: Boolean) {
    private enum class Phase { Idle, Installed, FailedClean, FailedOwned }
    private var phase = Phase.Idle
    val installed: Boolean get() = phase == Phase.Installed || phase == Phase.FailedOwned
    val failed: Boolean get() = phase == Phase.FailedClean || phase == Phase.FailedOwned
    val canReload: Boolean get() = phase != Phase.FailedOwned

    fun install(action: () -> Unit, rollback: () -> Unit): Throwable? {
        if (installed) return null
        phase = Phase.FailedOwned
        return try {
            action()
            phase = Phase.Installed
            null
        } catch (error: Throwable) {
            if (reversible) {
                try {
                    rollback()
                    phase = Phase.FailedClean
                } catch (cleanup: Throwable) {
                    if (cleanup !== error) error.addSuppressed(cleanup)
                }
            }
            error
        }
    }

    fun disable(cleanup: () -> Unit): Throwable? {
        if (!reversible || phase != Phase.Installed) return null
        return try {
            cleanup()
            phase = Phase.Idle
            null
        } catch (error: Throwable) {
            phase = Phase.FailedOwned
            error
        }
    }
}
