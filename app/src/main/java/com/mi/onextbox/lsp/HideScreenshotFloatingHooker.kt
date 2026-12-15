package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.SurfaceControl
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Modifier

internal object HideScreenshotFloatingHooker {
    fun hook(loader: ClassLoader) {
        SystemUiHookActivation.installReversible(
            "capture:exclude-floating", setOf(HideScreenshotFloatingSettings.KEY),
            HideScreenshotFloatingSettings::enabledXposed,
            legacyTarget = { it.declaringClass.name == "com.oplus.screenshot.common.util.WindowExcludeUtils" && it.name == "f" },
        ) {
            if (ModernReflect.findClassIfExists("com.oplus.screenshot.common.util.WindowExcludeUtils", loader) != null) {
                hook(loader, "com.oplus.screenshot.common.util.WindowExcludeUtils", "f", "k6.e", "n")
            } else {
                runCatching { hookInlineFilter(loader) }
                    .onFailure { HookLog.w("ONextBox-Capture", "Inline window filter unavailable", it) }
            }
        }
    }

    // 17.11.10 builds the exclusion array in the capture caller. Extend its
    // predicate so the host still assembles and owns the layers.
    private fun hookInlineFilter(loader: ClassLoader) {
        val filter = ModernReflect.findClass("qk3", loader)
        val caller = ModernReflect.findClass("fl2", loader).getDeclaredMethod(
            "o", ModernReflect.findClass("sm2", loader), Int::class.javaPrimitiveType,
            List::class.java, Rect::class.java,
        )
        val invoke = filter.getDeclaredMethod("invoke", Any::class.java)
        require(caller.returnType == Bitmap::class.java && !Modifier.isStatic(caller.modifiers))
        require(invoke.returnType == Any::class.java && !Modifier.isStatic(invoke.modifiers))
        require(filter.declaredConstructors.any { it.parameterCount == 4 &&
            it.parameterTypes.all { type -> type == Boolean::class.javaPrimitiveType } })
        val info = ModernReflect.findClass("com.oplus.app.OplusWindowInfo", loader)
        val surface = info.getField("mSurfaceControl")
        val mode = info.getField("windowingMode")
        val windowType = info.getField("type")
        val pkg = info.getField("packageName")
        ModernHookRegistry.installFast("ONextBox-Capture:inline-exclude", invoke, HookInterceptor(
            after = fun(param: HookCall) {
                if (param.throwable != null || param.result != false || !HideScreenshotFloatingSettings.enabledXposed()) return
                val window = param[0] ?: return
                if (!info.isInstance(window)) return
                val layer = surface.get(window) as? SurfaceControl ?: return
                if (layer.isValid && ScreenshotFloatingRules.exclude(
                        mode.getInt(window), windowType.getInt(window), pkg.get(window) as? String,
                    )) param.result = true
            },
        ))
        runCatching { ModernHookRuntime.requireModule().deoptimize(caller) }
    }

    private fun hook(loader: ClassLoader, utilsName: String, methodName: String, callerName: String, callerMethod: String) {
        runCatching {
            val utils = ModernReflect.findClass(utilsName, loader)
            val info = ModernReflect.findClass("com.oplus.app.OplusWindowInfo", loader)
            val surface = info.getField("mSurfaceControl")
            val mode = info.getField("windowingMode")
            val windowType = info.getField("type")
            val pkg = info.getField("packageName")
            val method = utils.getDeclaredMethod(methodName, String::class.java, List::class.java)
            require(Modifier.isStatic(method.modifiers) && method.returnType == Array<SurfaceControl>::class.java)
            ModernHookRegistry.installFast("ONextBox-Capture:exclude-floating", method, HookInterceptor(
                after = fun(param: HookCall) {
                    if (!HideScreenshotFloatingSettings.enabledXposed() || param.throwable != null) return
                    val original = param.result as? Array<*> ?: return
                    val windows = param[1] as? List<*> ?: return
                    val merged = original.filterIsInstance<SurfaceControl>().toMutableList()
                    for (window in windows) {
                        if (!info.isInstance(window)) continue
                        if (!ScreenshotFloatingRules.exclude(mode.getInt(window), windowType.getInt(window), pkg.get(window) as? String)) continue
                        val layer = surface.get(window) as? SurfaceControl ?: continue
                        if (layer.isValid && merged.none { it === layer }) merged.add(layer)
                    }
                    // Preserve native exclusions and ownership; never release borrowed surfaces,
                    // set FLAG_SECURE, hide real windows, or bypass capture security checks.
                    if (merged.size != original.size) param.result = merged.toTypedArray()
                },
            ))
            // Only the audited display-capture caller is deoptimized for vendor inlining.
            ModernReflect.findClassIfExists(callerName, loader)?.declaredMethods?.filter { it.name == callerMethod }?.forEach {
                runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
            }
            HookLog.i("ONextBox-Capture", "Floating-window layer exclusion installed")
        }.onFailure { HookLog.w("ONextBox-Capture", "Floating-window exclusion unavailable; native screenshot retained", it) }
    }
}
