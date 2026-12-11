package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/** Builds a complete replacement plan before touching the previous generation's method hooks. */
internal object ModernHotReloadSession {
    class Session(
        private var staging: Boolean,
        private val installer: (Executable, String, XposedInterface.Hooker, Int) -> XposedInterface.HookHandle =
            ::installDirect,
        previousTargets: Collection<Executable> = emptyList(),
        migratePositionalIds: Boolean = false,
        previousKeys: Collection<HotReloadHookKey<Executable>> = emptyList(),
    ) {
        private val handles = ConcurrentLinkedQueue<ManagedHandle>()
        private val ids = HotReloadHookIds<Executable>()
        private var previousIds = if (staging && migratePositionalIds) HotReloadHookIds<Executable>() else null
        private val failed = AtomicBoolean(false)
        private var precedingTargets = if (staging) previousTargets.toList() else emptyList()
        private var precedingKeys = if (staging) previousKeys.toSet() else emptySet()
        private val retiredSlots = mutableSetOf<HotReloadHookKey<Executable>>()
        private val retiredStableKeys = mutableSetOf<HotReloadHookKey<Executable>>()
        @Volatile private var acceptsEmptyHookSet = false

        fun acceptEmptyHookSet() {
            acceptsEmptyHookSet = true
        }

        fun retireStableHooks(ids: Set<String>) {
            precedingKeys.filterTo(retiredStableKeys) { it.id in ids }
        }

        fun retireStableHook(target: Executable, id: String) {
            if (staging && target in precedingTargets) {
                retiredStableKeys += HotReloadHookKey(target, id)
            }
        }

        fun retireLegacyFirstSlot(target: Executable) = retireLegacySlots(target, 1)

        fun retireLegacySlots(target: Executable, maximum: Int) {
            if (!staging) return
            val count = precedingTargets.count { it == target }
            if (count in 1..maximum) repeat(count) { index ->
                retiredSlots += HotReloadHookKey(target, HotReloadHookIds.idForSlot(index))
            }
        }

        /** Host methods only: bootstrap dynamic hooks without retaining old callbacks or handles. */
        val previousTargets: List<Executable> get() = precedingTargets.toList()

        fun hasPreviousPositionalSlot(target: Executable, slot: Int): Boolean =
            HotReloadHookKey(target, HotReloadHookIds.idForSlot(slot)) in precedingKeys

        var hasCommittedHooks: Boolean = false
            private set
        val healthy: Boolean get() = !failed.get() && (acceptsEmptyHookSet || handles.any { it.active })

        fun install(
            executable: Executable,
            hooker: XposedInterface.Hooker,
            stableId: String? = null,
            legacySlot: Int? = null,
            priority: Int = XposedInterface.PRIORITY_DEFAULT,
        ): XposedInterface.HookHandle =
            try {
                val id = stableId ?: ids.next(executable)
                val inferredId = previousIds?.next(executable)
                val previousId = when {
                    !staging || HotReloadHookKey(executable, id) in precedingKeys -> id
                    legacySlot != null -> {
                        val positionalId = HotReloadHookIds.idForSlot(legacySlot)
                        if (HotReloadHookKey(executable, positionalId) in precedingKeys) positionalId else id
                    }
                    else -> inferredId ?: id
                }
                val delegate = if (staging) null else installer(executable, id, hooker, priority)
                if (delegate != null) hasCommittedHooks = true
                com.mi.onextbox.diagnostics.RuntimeDiagnostics.target(executable.toString(), staging)
                ManagedHandle(executable, id, previousId, hooker, priority, delegate).also(handles::add)
            } catch (error: Throwable) {
                com.mi.onextbox.diagnostics.RuntimeDiagnostics.event("failure", executable.toString(), error.toString())
                failed.set(true)
                throw error
            }

        fun commit(oldHandles: List<XposedInterface.HookHandle>) {
            check(staging) { "Replacement hooks have already been committed" }
            try {
                check(healthy) { "No complete replacement hook set; restart the scope" }
                val live = handles.filter { it.active }
                val oldKeys = oldHandles.map {
                    HotReloadHookKey(it.executable, checkNotNull(it.id) { "Unmanaged old hook" })
                }
                val liveKeys = live.map { it.key }
                val predecessorKeys = live.map { it.previousKey }
                val retired = retiredSlots.filterTo(mutableSetOf()) { key ->
                    key in oldKeys && live.none { it.executable == key.target }
                }
                retiredStableKeys.filterTo(retired) { it in oldKeys && it !in liveKeys }
                check(liveKeys.distinct().size == liveKeys.size && preservesHookCoverage(oldKeys - retired, predecessorKeys)) {
                    val missing = oldKeys.toSet() - predecessorKeys.toSet() - retired
                    "Replacement hooks do not cover the previous generation; restart the scope. " +
                        "Missing ${missing.size}: ${missing.take(5)}"
                }
                val previous = oldKeys.zip(oldHandles).toMap()
                live.forEach { pending ->
                    // API 102 atomically replaces each hook and keeps in-flight chain snapshots.
                    // No temporarily duplicated interceptors or cross-generation callback objects.
                    pending.delegate = previous[pending.key]?.replaceHook(pending.hooker)
                        ?: installer(pending.executable, pending.id, pending.hooker, pending.priority)
                    hasCommittedHooks = true
                }
                // A previous positional slot may now be owned by a stable feature id. Keep
                // old callbacks until the complete plan installs, then remove obsolete slots.
                oldKeys.filterNot { it in liveKeys }.forEach {
                    hasCommittedHooks = true
                    previous.getValue(it).unhook()
                }
                retiredSlots.clear()
                retiredStableKeys.clear()
                staging = false
                previousIds = null
                com.mi.onextbox.diagnostics.RuntimeDiagnostics.event("committed", "Hot reload", "targets=${live.size}")
                precedingTargets = emptyList()
                precedingKeys = emptySet()
            } catch (error: Throwable) {
                markFailed()
                // Replacement is atomic per hook, not per module. Keep successful replacements and
                // untouched old hooks on failure; removing them would leave the target unhooked.
                throw error
            }
        }

        fun markFailed() {
            failed.set(true)
            precedingTargets = emptyList()
            precedingKeys = emptySet()
        }

        private inner class ManagedHandle(
            private val target: Executable,
            private val hookId: String,
            private val previousId: String,
            val hooker: XposedInterface.Hooker,
            val priority: Int,
            var delegate: XposedInterface.HookHandle?,
        ) : XposedInterface.HookHandle {
            var active = true
                private set
            val key get() = HotReloadHookKey(target, hookId)
            val previousKey get() = HotReloadHookKey(target, previousId)

            override fun getExecutable(): Executable = target
            override fun getId(): String = hookId
            override fun unhook() {
                if (!active) return
                delegate?.unhook()
                active = false
                handles.remove(this)
            }
            override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
                check(active) { "Hook handle is no longer valid" }
                val replacement = ManagedHandle(target, hookId, previousId, hooker, priority, delegate?.replaceHook(hooker))
                active = false
                handles.remove(this)
                handles.add(replacement)
                return replacement
            }
        }
    }

    @Volatile
    var current: Session? = null
        private set

    fun begin(
        staging: Boolean,
        previousTargets: Collection<Executable> = emptyList(),
        migratePositionalIds: Boolean = false,
        previousKeys: Collection<HotReloadHookKey<Executable>> = emptyList(),
    ): Session = Session(
        staging, previousTargets = previousTargets, migratePositionalIds = migratePositionalIds,
        previousKeys = previousKeys,
    ).also { current = it }

    fun install(
        executable: Executable,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle = install(executable, null, hooker)

    fun install(
        executable: Executable,
        stableId: String?,
        hooker: XposedInterface.Hooker,
        legacySlot: Int? = null,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
    ): XposedInterface.HookHandle =
        current?.install(executable, hooker, stableId, legacySlot, priority) ?: installDirect(executable, stableId, hooker, priority)

    private fun installDirect(
        executable: Executable,
        id: String?,
        hooker: XposedInterface.Hooker,
        priority: Int,
    ): XposedInterface.HookHandle = ModernHookRuntime.requireModule().hook(executable)
        .setId(id)
        .setPriority(priority)
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(hooker)
}
