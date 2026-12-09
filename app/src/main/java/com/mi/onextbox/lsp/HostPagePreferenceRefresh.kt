package com.mi.onextbox.lsp

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHookRuntime

/** Rebinds existing host-owned views when their settings change, including after a rejected reload. */
internal class HostPagePreferenceRefresh(
    private val owner: String,
    keys: Set<String>,
    private val afterHookChangesOnly: Boolean,
    private val refresh: () -> Unit,
) {
    constructor(owner: String, keys: Set<String>, refresh: () -> Unit) : this(owner, keys, false, refresh)

    private val main = Handler(Looper.getMainLooper())
    private var preferences: SharedPreferences? = null
    private var hasBaseline = false
    private val applyAfterHooks = Runnable {
        HotReloadLifecycle.withHook({}) {
            if (preferences != null) runCatching(refresh)
                .onFailure { HookLog.w("HostPageRefresh", "Could not refresh $owner", it) }
        }
    }
    private val changes = SystemUiActivationChanges<Unit>(
        setOf(MODERN_PREFERENCES_READY_KEY), MODERN_PREFERENCES_REVISION_KEY
    ).apply { add(Unit, keys, refresh = !afterHookChangesOnly) }
    private val task = Runnable {
        HotReloadLifecycle.withHook({}) {
            val source = preferences ?: return@withHook
            runCatching {
                val pending = synchronized(changes) { changes.drain(source.all).isNotEmpty() }
                if (pending && afterHookChangesOnly) {
                    if (!main.hasCallbacks(applyAfterHooks)) main.post(applyAfterHooks)
                } else if (pending) refresh()
            }.onFailure { HookLog.w("HostPageRefresh", "Could not refresh $owner", it) }
        }
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (synchronized(changes) { changes.changed(key) }) schedule()
    }

    fun install() {
        HotReloadLifecycle.register("$owner:preferences", detach = ::detach,
            restore = { attach() }, resumeAfterRejection = { if (afterHookChangesOnly) compare() else force() })
        HotReloadLifecycle.afterCommit(::attach)
    }

    fun attach() {
        if (preferences != null) return
        val source = ModernHookRuntime.remotePreferences("lsp_features") ?: return
        if (afterHookChangesOnly && !hasBaseline) {
            synchronized(changes) { changes.drain(source.all) }
            hasBaseline = true
        }
        source.registerOnSharedPreferenceChangeListener(listener)
        preferences = source
        if (afterHookChangesOnly) compare() else force()
    }

    private fun compare() {
        synchronized(changes) { changes.changed(MODERN_PREFERENCES_REVISION_KEY) }
        schedule()
    }

    private fun force() {
        synchronized(changes) { changes.force { true } }
        schedule()
    }

    private fun schedule() {
        main.removeCallbacks(task)
        main.post(task)
    }

    fun detach() {
        preferences?.unregisterOnSharedPreferenceChangeListener(listener)
        preferences = null
        main.removeCallbacks(task)
        main.removeCallbacks(applyAfterHooks)
    }
}
