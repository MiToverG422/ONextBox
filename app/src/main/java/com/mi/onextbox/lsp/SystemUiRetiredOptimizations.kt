package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import java.lang.reflect.Constructor
import java.lang.reflect.Executable

/** Removes the previous startup optimizations without claiming unrelated callbacks. */
internal object SystemUiRetiredOptimizations {
    private const val SHADER_WARMUP = "systemui:qs-runtime-shader-warmup"
    private const val DEVICE_SPACE = "systemui:device-space-warmup"
    private const val DEVICE_ID = "onextbox.systemui.v1:$DEVICE_SPACE"
    private const val DEVICE_PACKAGE = "com.oplus.deviceplugin.sdk"

    fun retirePreviousHooks() {
        if (!HotReloadLifecycle.isStaging) return
        val session = ModernHotReloadSession.current ?: return
        val targets = session.previousTargets
        val shaderConstructor = targets.firstOrNull {
            it is Constructor<*> && it.declaringClass.name == "com.oplus.posteffect.agsl.DrawableShader" &&
                it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        val shaderBuilder = targets.firstOrNull {
            it.matches("android.graphics.RuntimeShader", "nativeCreateBuilder", "java.lang.String")
        }
        if (shaderConstructor != null && shaderBuilder != null) {
            session.retireLegacyFirstSlot(shaderConstructor)
            session.retireLegacyFirstSlot(shaderBuilder)
        }
        HotReloadLifecycle.discardRestoredState(SHADER_WARMUP)
        if (!HotReloadLifecycle.hasRestoredState(DEVICE_SPACE)) return
        for (target in targets) {
            when {
                target.matches("com.oplus.systemui.plugins.qs.customize.view.viewholder.EditablePluginViewHolder",
                    "bindData", "com.oplusos.systemui.common.viewholder.GridData") ||
                target.matches("$DEVICE_PACKAGE.SysUiPluginService", "onCreateView", "android.view.ViewGroup",
                    "com.android.systemui.plugins.qs.SpanSizeInPlugin", "android.os.Bundle") ->
                    session.retireLegacyFirstSlot(target)
                target.matches("$DEVICE_PACKAGE.utils.ThemeUtils", "applyThemeOverlays", "android.content.Context") ->
                    retireDeviceBridge(session, target, "theme")
                target.matches("android.view.LayoutInflater", "inflate", "int", "android.view.ViewGroup") ->
                    retireDeviceBridge(session, target, "inflate")
                target.matches("$DEVICE_PACKAGE.presenter.l", "b") ->
                    session.retireStableHook(target, "$DEVICE_ID:panel-info")
                target.matches("com.google.gson.GsonBuilder", "create") ->
                    session.retireStableHook(target, "$DEVICE_ID:panel-info-builder")
            }
        }
        HotReloadLifecycle.discardRestoredState(DEVICE_SPACE)
    }

    private fun retireDeviceBridge(session: ModernHotReloadSession.Session, target: Executable, name: String) {
        // The original release installed a positional slot. Newer builds gave the bridge a scoped ID.
        session.retireLegacyFirstSlot(target)
        session.retireStableHook(target, "$DEVICE_ID:$name")
    }

    private fun Executable.matches(owner: String, method: String, vararg parameters: String): Boolean =
        declaringClass.name == owner && name == method &&
            parameterCount == parameters.size && parameterTypes.map { it.name } == parameters.asList()
}
