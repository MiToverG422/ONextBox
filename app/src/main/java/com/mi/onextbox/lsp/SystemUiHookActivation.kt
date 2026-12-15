package com.mi.onextbox.lsp

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.mi.onextbox.diagnostics.SafeModePolicy
import com.mi.onextbox.lsp.compat.AdaptationHookGate
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import java.lang.reflect.Executable

/** Reconcile feature hooks outside draws and keep their owners consistent across hot reload. */
internal object SystemUiHookActivation {
    const val OWNERSHIP_STATE = "systemui:activation:stable-hook-ids"
    private const val DEACTIVATION_RETRY_MS = 96L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val waiting = SystemUiActivationChanges<Activation>(
        setOf(MODERN_PREFERENCES_READY_KEY, SafeModePolicy.MANUAL, SafeModePolicy.AUTOMATIC),
        MODERN_PREFERENCES_REVISION_KEY,
    )
    private var preferences: SharedPreferences? = null
    private var refreshPosted = false
    private val refresh = Runnable {
        synchronized(waiting) { refreshPosted = false }
        HotReloadLifecycle.withInfrastructureHook(fallback = {}) {
            // A revision is a publication boundary. Compare actual watched values once,
            // so unrelated settings and per-key callbacks do not rerun every installer.
            val store = synchronized(waiting) { preferences } ?: return@withInfrastructureHook
            val values = HookConfigSnapshot.activationValues(store)
            val ready = values != null && AdaptationHookGate.isBoundProfileActive()
            val pending = synchronized(waiting) {
                // A newer publication queued while the store was read owns this drain.
                // Do not clear its changed keys using an older baseline.
                if (store !== preferences || refreshPosted) emptyList() else waiting.drain(values.orEmpty(), ready)
            }
            pending.forEach { it.reconcile(ready) }
        }
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
        synchronized(waiting) {
            if (store === preferences && waiting.changed(key)) scheduleRefresh()
        }
    }

    fun install(
        stateKey: String,
        keys: Set<String>,
        enabled: () -> Boolean,
        legacyTarget: ((Executable) -> Boolean)? = null,
        installHooks: (late: Boolean) -> Unit,
    ) = register(stateKey, keys, enabled, legacyTarget, reversible = false, canDeactivate = { true }, installHooks)

    fun installReversible(
        stateKey: String,
        keys: Set<String>,
        enabled: () -> Boolean,
        legacyTarget: ((Executable) -> Boolean)? = null,
        canDeactivate: () -> Boolean = { true },
        installHooks: (late: Boolean) -> Unit,
    ) = register(stateKey, keys, enabled, legacyTarget, reversible = true, canDeactivate, installHooks)

    private fun register(
        stateKey: String,
        keys: Set<String>,
        enabled: () -> Boolean,
        legacyTarget: ((Executable) -> Boolean)?,
        reversible: Boolean,
        canDeactivate: () -> Boolean,
        installHooks: (Boolean) -> Unit,
    ) {
        val parent = HookActivationScope.current
        val observer = Activation(stateKey, keys, enabled, reversible, canDeactivate, installHooks)
        val activationKey = "systemui:activation:$stateKey"
        HotReloadLifecycle.register(activationKey, capture = { observer.installed },
            detach = observer::detach, resumeAfterRejection = observer::observe,
            canReload = { observer.canReload })
        // A live parent can stop without retiring the APK. Dispose nested
        // activations then, keeping their handles during a generation handoff.
        parent?.own(observer::dispose)
        // A replacement generation must still own the previous generation's
        // callbacks and captured views, even if the user has since turned it off.
        val previous = HotReloadLifecycle.restoredState(activationKey) as? Boolean
        val session = ModernHotReloadSession.current
        val inherited = previous ?: HotReloadLifecycle.hasRestoredState(stateKey)
        val legacy = if (previous == null && !inherited && legacyTarget != null)
            session?.matchingPreviousTargets(legacyTarget).orEmpty() else emptyList()
        // Only retire positively identified, unshared positional slots. A feature that
        // also owns captured state must replay it before its first live deactivation.
        val retiringLegacy = reversible && legacy.isNotEmpty() && session != null &&
            legacy.all(session::ownsSingleLegacySlot) && !enabled() &&
            !HotReloadLifecycle.hasRestoredState(stateKey)
        if (retiringLegacy) legacy.forEach(session::retireLegacyFirstSlot)
        val hadHooks = inherited || (legacy.isNotEmpty() && !retiringLegacy)
        // With no previous handles, use the live-enable path after replacement.
        // It can attach to existing views once the callback gate is open.
        if (hadHooks || (!HotReloadLifecycle.isStaging && enabled())) {
            observer.install(late = false)
        }
        if (reversible || !observer.installed) {
            // A dormant feature still owns a preference subscription and can be replayed.
            // Staged late activation starts after the handoff, even if a preference changed
            // while the old process was being quiesced. Coverage is still checked at commit.
            if (!observer.installed && observer.canReload) ModernHotReloadSession.current?.acceptEmptyHookSet()
            HotReloadLifecycle.afterCommit(observer::observe)
        }
    }

    private fun scheduleRefresh() {
        if (!refreshPosted) refreshPosted = main.post(refresh)
    }

    /** A host policy change can change eligibility without publishing new module preferences. */
    fun recheck(stateKey: String) {
        synchronized(waiting) {
            if (waiting.force { it.stateKey == stateKey }) scheduleRefresh()
        }
    }

    private class Activation(
        val stateKey: String,
        val keys: Set<String>,
        private val enabled: () -> Boolean,
        private val reversible: Boolean,
        private val canDeactivate: () -> Boolean,
        private val installHooks: (Boolean) -> Unit,
    ) {
        private var scope: HookActivationScope? = null
        private val state = SystemUiActivationState(reversible)
        val installed: Boolean get() = state.installed
        val canReload: Boolean get() = state.canReload
        private val recheckDeactivation = Runnable {
            HotReloadLifecycle.withInfrastructureHook(fallback = {}) {
                reconcile(HookConfigSnapshot.isAvailable && AdaptationHookGate.isBoundProfileActive())
            }
        }

        private var disposed = false

        fun dispose() {
            disposed = true
            detach()
            scope?.close()
            scope = null
        }

        fun observe() {
            if (disposed) return
            if (installed && !reversible) return
            synchronized(waiting) {
                // A clean failed attempt waits for another relevant publication. Merely
                // registering this observer must not immediately repeat the failed install.
                waiting.add(this, keys, refresh = !state.failed)
                if (preferences == null) {
                    preferences = ModernHookRuntime.remotePreferences("lsp_features")?.also {
                        it.registerOnSharedPreferenceChangeListener(listener)
                    }
                }
                scheduleRefresh()
            }
        }

        fun reconcile(ready: Boolean) {
            if (disposed) return
            val desired = ready && enabled()
            if (desired && !installed) install(late = true)
            if (!desired && reversible && installed) {
                // Keep an in-flight gesture paired with its original callbacks until it ends.
                // New gestures are admitted only by the feature's current preference state.
                if (!canDeactivate()) {
                    if (!main.hasCallbacks(recheckDeactivation)) {
                        main.postDelayed(recheckDeactivation, DEACTIVATION_RETRY_MS)
                    }
                    return
                }
                val failure = state.disable {
                    scope?.close()
                    scope = null
                    HookLog.i("ONextBox-SystemUI", "Detached feature hooks for $stateKey")
                }
                if (failure != null) reportFailure("Hook cleanup failed", failure)
            }
            main.removeCallbacks(recheckDeactivation)
        }

        fun install(late: Boolean) {
            if (disposed || installed) return
            val activation = if (reversible) HookActivationScope(stateKey) else null
            scope = activation
            val failure = state.install(action = {
                if (activation == null) {
                    installHooks(late)
                } else {
                    activation.run { installHooks(late) }
                }
            }, rollback = {
                activation?.close()
                scope = null
            })
            if (failure != null) {
                reportFailure("Hook installation unavailable", failure)
                return
            }
            if (!reversible) detach()
            if (reversible && !HotReloadLifecycle.isStaging)
                HookLog.i("ONextBox-SystemUI", "Attached feature hooks for $stateKey")
        }

        private fun reportFailure(message: String, failure: Throwable) {
            // A staged failed installer must never commit a partial replacement, even
            // when a feature-level caller catches this failure.
            if (HotReloadLifecycle.isStaging || !state.canReload) ModernHotReloadSession.current?.markFailed()
            HookLog.w("ONextBox-SystemUI", "$message for $stateKey", failure)
        }

        fun detach() {
            if (reversible) main.removeCallbacks(recheckDeactivation)
            synchronized(waiting) {
                waiting.remove(this)
                if (waiting.isEmpty) {
                    preferences?.unregisterOnSharedPreferenceChangeListener(listener)
                    preferences = null
                    main.removeCallbacks(refresh)
                    refreshPosted = false
                }
            }
        }
    }
}
