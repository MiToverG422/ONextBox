package com.mi.onextbox.lsp

import java.lang.reflect.Field

/**
 * The session list, controller, volume and audio gain share the same cached configuration.
 * Only music card readers on the current thread may see additional packages. Keep the
 * original set intact and release the temporary view when the final reader exits.
 */
internal class GameAssistantMusicSelection(private val packages: Field) {
    private val active = ThreadLocal<Boolean>()
    private var readers = 0
    private var owner: Any? = null
    private var original: Set<*>? = null
    private var view: Set<*>? = null

    init { packages.isAccessible = true }

    fun <T> duringCardRead(config: Any?, read: () -> T): T {
        if (config == null || !runCatching { enter(config) }.getOrDefault(false)) return read()
        val previous = active.get()
        active.set(true)
        return try {
            read()
        } finally {
            if (previous == null) active.remove() else active.set(previous)
            leave(config)
        }
    }

    @Synchronized private fun enter(config: Any): Boolean {
        val current = packages.get(config) as? Set<*> ?: return false
        if (readers == 0) {
            val selected = object : Set<Any?> by current {
                override fun contains(element: Any?): Boolean =
                    if (active.get() == true && element is String) element.isNotEmpty() else current.contains(element)
            }
            packages.set(config, selected)
            owner = config
            original = current
            view = selected
        } else if (owner !== config || view !== current) return false
        readers++
        return true
    }

    @Synchronized private fun leave(config: Any) {
        if (--readers != 0) return
        try {
            if (packages.get(config) === view) packages.set(config, original)
        } finally {
            owner = null
            original = null
            view = null
        }
    }
}
