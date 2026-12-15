package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.HotReloadLifecycle

internal object DexTargetCache {
    private const val STATE = "developer:dex-cache-generation"
    private const val KEY = "developer_dex_cache_generation"
    private var generation: Int? = null

    // This participant belongs to the process. Register it before the first
    // reversible feature can claim it and remove it when the feature is disabled.
    fun beginGeneration() {
        currentGeneration()
    }

    @Synchronized private fun currentGeneration(): Int =
        generation ?: (HookConfigSnapshot.int(KEY, 0) ?: 0).also { value ->
            generation = value
            HotReloadLifecycle.register(STATE, capture = { value })
        }

    fun restoredState(key: String): Any? {
        val current = currentGeneration()
        val previous = HotReloadLifecycle.restoredState(STATE) as? Int ?: 0
        return if (previous == current) HotReloadLifecycle.restoredState(key) else null
    }
}
