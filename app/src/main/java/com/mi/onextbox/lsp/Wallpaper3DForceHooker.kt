package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.lang.reflect.Modifier
import com.mi.onextbox.lsp.compat.ModernReflect

internal object Wallpaper3DForceHooker {
    private const val TAG = "ONextBox-3D"
    private const val FEATURE_UTIL = "com.oplus.wallpapers.rely.utils.AppFeatureUtil"

    fun hook(classLoader: ClassLoader?) {
        SystemUiHookActivation.installReversible(
            "wallpapers:3d-feature", setOf(Wallpaper3DForceSettings.ENABLED),
            enabled = Wallpaper3DForceSettings::enabledXposed,
            legacyTarget = { it.declaringClass.name == FEATURE_UTIL && it.name == "q0" },
        ) { install(classLoader) }
    }

    private fun install(classLoader: ClassLoader?) {
        runCatching {
            val named = ModernReflect.findClassIfExists(FEATURE_UTIL, classLoader)
            val target = if (named != null) {
                named.getDeclaredMethod("q0")
            } else {
                // 17.05.0016: l$v0 reads com.oplus.wallpapers.3d_wallpaper into
                // lazy field C. q0() now reads an unrelated field on this class.
                val owner = ModernReflect.findClass("com.oplus.wallpapers.rely.utils.l", classLoader)
                val provider = ModernReflect.findClass("com.oplus.wallpapers.rely.utils.l\$v0", classLoader)
                require(provider.declaredMethods.any {
                    it.name == "invoke" && it.parameterCount == 0 && it.returnType == Boolean::class.javaObjectType
                })
                require(owner.getDeclaredField("C").type.name == "kotlin.Lazy")
                owner.getDeclaredMethod("A0")
            }
            require(target.returnType == Boolean::class.javaPrimitiveType && Modifier.isStatic(target.modifiers))
            ModernHookRegistry.installFast("$TAG:force-enable", target, HookInterceptor(
                before = fun(param: HookCall) {
                    if (Wallpaper3DForceSettings.enabledXposed()) param.result = true
                },
            ))
        }.onSuccess {
            HookLog.i(TAG, "3D wallpaper feature gate hooked")
        }.onFailure {
            HookLog.w(TAG, "3D wallpaper feature gate unavailable", it)
        }
    }
}
