package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import android.graphics.RuntimeShader
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Modifier

/** The native cache shares the compiled program. Every constructor still gets its own builder. */
internal class QsGlassBuilderCache {
    private val requested = ThreadLocal<String>()
    @Volatile private var installed = false

    inline fun <T> forSource(source: String, construct: () -> T): T {
        if (!installed) return construct()
        return requested.withGlassBuilderSource(source, construct)
    }

    @SuppressLint("BlockedPrivateApi")
    fun watch(materialType: Class<*>, report: (String, Throwable?) -> Unit) {
        val native = RuntimeShader::class.java
        val direct = runCatching { native.getDeclaredMethod("nativeCreateBuilder", String::class.java) }.getOrNull() ?: return
        val cached = runCatching { native.getDeclaredMethod("nativeCreateBuilderUseCached", String::class.java, Boolean::class.javaPrimitiveType) }
            .getOrNull() ?: return
        if (!listOf(direct, cached).all { Modifier.isStatic(it.modifiers) && Modifier.isNative(it.modifiers) &&
                    it.returnType == Long::class.javaPrimitiveType }) return
        val supported = runCatching { materialType.getDeclaredField("supportsCachedRuntimeShader") }.getOrNull() ?: return
        val enabled = runCatching { materialType.getDeclaredField("USE_RUNTIME_SHADER_CACHED") }.getOrNull() ?: return
        if (!listOf(supported, enabled).all { Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType }) return
        if (runCatching {
                cached.isAccessible = true
                supported.isAccessible = true
                enabled.isAccessible = true
            }.isFailure) return
        val state = "systemui:qs-glass-compiled-program"
        SystemUiHookActivation.installReversible(state,
            setOf(SoftLightGlassSettings.ENABLED, SoftLightGlassSettings.CUSTOM, SoftLightGlassSettings.SELECTION),
            SoftLightGlassSettings::controlGlassEnabledXposed, legacyTarget = { it == direct }) {
            var reportedSuccess = false
            val hook = XposedInterface.Hooker { chain ->
                val source = requested.get() ?: return@Hooker chain.proceed()
                if (chain.getArg(0) !== source) return@Hooker chain.proceed()
                val builder = runCatching {
                    if (supported.getBoolean(null) && enabled.getBoolean(null)) cached.invoke(null, source, true) as Long else 0L
                }.onFailure { report("native cached builder unavailable", it) }.getOrDefault(0L)
                if (builder == 0L) return@Hooker chain.proceed()
                if (!reportedSuccess) {
                    reportedSuccess = true
                    report("using native compiled cache for control center glass", null)
                }
                builder
            }
            ModernHookRegistry.installFastMigrating(state, direct, 0, hook)
            installed = true
            checkNotNull(HookActivationScope.current).own { installed = false }
        }
    }
}

internal inline fun <T> ThreadLocal<String>.withGlassBuilderSource(source: String, construct: () -> T): T {
    val previous = get()
    set(source)
    return try { construct() } finally {
        if (previous == null) remove() else set(previous)
    }
}
