package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.util.concurrent.ConcurrentHashMap

/** Owns modern hook handles so one-shot and feature-scoped hooks can be removed explicitly. */
internal object ModernHookRegistry {
    const val FEATURE_ID_PREFIX = "onextbox.systemui.v1:"
    private val handles = ConcurrentHashMap<String, XposedInterface.HookHandle>()

    fun installFast(
        key: String,
        executable: Executable,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle = installFast(key, executable, hooker, legacySlot = null)

    /** Process-lifetime renderer sharing a method with a feature that can be toggled at runtime. */
    @Synchronized
    fun installOrderedFast(
        key: String, executable: Executable, legacySlot: Int, priority: Int, hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle {
        handles[key]?.let { return it }
        val installed = ModernHookBridge.hookMethodFast(executable, FEATURE_ID_PREFIX + key, hooker, legacySlot, priority)
        return record(key, installed, HookActivationScope.current)
    }

    /** The feature adapter must establish the exact previous positional slot for this executable. */
    fun installFastMigrating(
        key: String,
        executable: Executable,
        legacySlot: Int,
        hooker: XposedInterface.Hooker,
    ): XposedInterface.HookHandle = installFast(key, executable, hooker, legacySlot)

    @Synchronized
    private fun installFast(
        key: String, executable: Executable, hooker: XposedInterface.Hooker, legacySlot: Int?,
    ): XposedInterface.HookHandle {
        handles[key]?.let { return it }
        val owner = ownerFor(legacySlot)
        val installed = ModernHookBridge.hookMethodFast(
            executable, owner?.let { FEATURE_ID_PREFIX + key }, hooker, legacySlot,
        )
        return record(key, installed, owner)
    }

    fun installCompat(
        key: String,
        executable: Executable,
        callback: ModernMethodHook,
    ): XposedInterface.HookHandle = installCompat(key, executable, callback, legacySlot = null)

    fun installCompatMigrating(
        key: String,
        executable: Executable,
        legacySlot: Int,
        callback: ModernMethodHook,
    ): XposedInterface.HookHandle = installCompat(key, executable, callback, legacySlot)

    private fun installCompat(
        key: String, executable: Executable, callback: ModernMethodHook, legacySlot: Int?,
    ): XposedInterface.HookHandle {
        handles[key]?.let { return it }
        val owner = ownerFor(legacySlot)
        val installed = ModernHookBridge.hookMethod(executable, callback, owner?.let { FEATURE_ID_PREFIX + key }, legacySlot)
        return record(key, installed, owner)
    }

    private fun ownerFor(legacySlot: Int?): HookActivationScope? =
        HookActivationScope.current.also { owner ->
            check(legacySlot == null || (legacySlot >= 0 && owner != null)) {
                "A positional migration requires an active feature owner and a valid slot"
            }
        }

    private fun record(
        key: String,
        installed: XposedInterface.HookHandle,
        owner: HookActivationScope?,
    ): XposedInterface.HookHandle {
        // Nested registrations can re-enter a synchronized installer on the same thread.
        handles.putIfAbsent(key, installed)?.let { existing ->
            installed.unhook()
            return existing
        }
        // The session owns the native handle, including direct bridge registrations.
        // Only release this key if it still refers to this activation's handle.
        owner?.own { handles.remove(key, installed) }
        return installed
    }

    @Synchronized
    fun unhook(key: String): Boolean {
        val handle = handles[key] ?: return false
        handle.unhook()
        handles.remove(key, handle)
        return true
    }

    @Synchronized
    fun unhookPrefix(prefix: String): Int {
        val keys = handles.keys.filter { it.startsWith(prefix) }
        keys.forEach(::unhook)
        return keys.size
    }
}
