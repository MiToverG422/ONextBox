package com.mi.onextbox.lsp

import android.app.Service
import android.content.Context
import android.view.Display
import com.mi.onextbox.lsp.LspConfig.KeyguardFeature
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** AOD hardware-key screenshot gate. */
internal object AodScreenshotHooker {
    private const val TAG = "ONextBox-Capture"

    private fun enabled() = LspConfig.isKeyguardFeatureEnabledXposed(KeyguardFeature.AodScreenshot)

    fun hook(loader: ClassLoader) {
        SystemUiHookActivation.installReversible(
            "capture:aod-service", setOf(KeyguardFeature.AodScreenshot.key), ::enabled,
            legacyTarget = {
                (it.declaringClass.name == "com.oplus.screenshot.screenshot.task.TaskCapture" && it.name == "e") ||
                    (it.declaringClass.name == "com.oplus.screenshot.common.utils.l" && it.name == "a")
            },
        ) {
            runCatching { install(resolve(loader)) }
                .onSuccess { HookLog.i(TAG, "Installed screenshot-service AOD capture gate") }
                .onFailure { HookLog.w(TAG, "Unavailable screenshot-service AOD gate, stock handling retained", it) }
        }
    }

    private class Targets(
        val execute: Method,
        val screenOn: Method,
        val read: (Any) -> AodRequest?,
    ) {
        init {
            require(!Modifier.isStatic(execute.modifiers) && execute.returnType == Void.TYPE)
            require(Modifier.isStatic(screenOn.modifiers) && screenOn.returnType == Boolean::class.javaPrimitiveType)
        }
    }

    private fun resolve(loader: ClassLoader): Targets {
        val request = Reflect.findClassIfExists("com.oplus.screenshot.common.core.ScreenshotRequest", loader)
            ?: return resolveInline(loader)
        val capture = Reflect.findClass("com.oplus.screenshot.screenshot.task.TaskCapture", loader)
        val screen = Reflect.findClass("com.oplus.screenshot.common.utils.l", loader)
        fun getter(name: String, result: Class<*>) = request.getDeclaredMethod(name).apply {
            require(!Modifier.isStatic(modifiers) && returnType == result)
            isAccessible = true
        }
        val source = getter("V", String::class.java)
        val service = getter("o", Service::class.java)
        val display = getter("t", Display::class.java)
        return Targets(capture.getDeclaredMethod("e", request), screen.getDeclaredMethod("a", Context::class.java)) {
            val context = service.invoke(it) as? Service ?: return@Targets null
            val target = display.invoke(it) as? Display ?: return@Targets null
            AodRequest(context, target, source.invoke(it) as? String)
        }
    }

    // Screenshot 17.11.10 inlines all three getters. Read the request's actual
    // service and display so an unrelated screen-state check cannot inherit it.
    private fun resolveInline(loader: ClassLoader): Targets {
        val request = Reflect.findClass("sm2", loader)
        val capture = Reflect.findClass("com.oplus.screenshot.screenshot.task.b", loader)
        val screen = Reflect.findClass("xl3", loader)
        val host = Reflect.findClass("er2", loader)
        fun field(owner: Class<*>, name: String, expected: Class<*>) = owner.getDeclaredField(name).apply {
            require(!Modifier.isStatic(modifiers) && type == expected)
            isAccessible = true
        }
        val session = field(request, "a", host)
        val service = field(host, "a", Service::class.java)
        val display = field(request, "T", Display::class.java)
        val source = field(request, "n", String::class.java)
        return Targets(capture.getDeclaredMethod("d", request), screen.getDeclaredMethod("K", Context::class.java)) {
            val context = service.get(session.get(it) ?: return@Targets null) as? Service ?: return@Targets null
            val target = display.get(it) as? Display ?: return@Targets null
            AodRequest(context, target, source.get(it) as? String)
        }
    }

    private fun install(targets: Targets) {
        val execute = targets.execute
        val screenOn = targets.screenOn
        val scope = CaptureRequestScope<AodRequest>()
        val logged = AtomicBoolean()
        // ScreenUtil is small enough to be AOT-inlined, deoptimize only its verified caller.
        if (!ModernHookRuntime.requireModule().deoptimize(execute)) {
            HookLog.w(TAG, "AOD capture caller deoptimization unavailable")
        }
        ModernHookRegistry.installFast(
            "capture:aod-service:" + screenOn.toGenericString(), screenOn, XposedInterface.Hooker { chain ->
                val stock = chain.proceed()
                val active = scope.get()
                // Never change PowerManager globally, nor the later preview's screen-off handling.
                if (stock == false && active != null && chain.getArg(0) === active.context && active.allowed()) {
                    if (logged.compareAndSet(false, true)) {
                        HookLog.i(TAG, "Allowed hardware-key AOD capture, stock security and save pipeline retained")
                    }
                    true
                } else stock
            },
        )
        ModernHookRegistry.installFast(
            "capture:aod-service:" + execute.toGenericString(), execute, XposedInterface.Hooker { chain ->
                val active = runCatching {
                    val request = chain.getArg(0) ?: return@runCatching null
                    targets.read(request)?.takeIf { it.allowed() }
                }.getOrNull()
                scope.withValue(active) { chain.proceed() }
            },
        )
        // TaskCapture still runs its original window/user/enterprise checks and native capture.
        // Its normal path schedules saving before the main-thread preview callback, whose stock
        // screen-off cleanup waits for saving/storage to finish, no fake ON state is needed there.
    }

    private data class AodRequest(val context: Context, val display: Display, val source: String?) {
        fun allowed(): Boolean = runCatching {
            KeyguardCaptureRules.allowAodScreenshot(
                enabled(), context.packageName, source, display.displayId, display.state,
            )
        }.getOrDefault(false)
    }
}
