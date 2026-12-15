package com.mi.onextbox.lsp

import android.os.Handler
import android.os.Looper
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy

internal object AospVolumeHooker {
    private const val TAG = "ONextBox-AospVolume"
    private const val FACTORY = "com.oplus.systemui.dagger.DaggerOplusReferenceGlobalRootComponent\$OplusReferenceSysUIComponentImpl"

    fun hook(loader: ClassLoader) {
        AospVolumeOptionsHooker.hook(loader)
        // A live dialog can outlast either its factory activation or the APK generation.
        // Replay its callback bridge independently without creating a second dialog.
        AospVolumeCallbackBridge.registerHotReload(loader)
        SystemUiHookActivation.installReversible(
            "aosp-volume:factory", setOf(AospVolumeSettings.KEY), AospVolumeSettings::enabledXposed,
            legacyTarget = { (it.declaringClass.name == FACTORY && it.name == "volumeDialog") ||
                (it.declaringClass.name == AospVolumePanelHooker.MODEL && it.name == "onButtonClicked") },
        ) {
            AospVolumePanelHooker.hook(loader)
            val type = HostClassLookup.load(FACTORY, false, loader)
            val method = type.getDeclaredMethod("volumeDialog")
            // An old proxy may request stock after hot replacement. A ThreadLocal
            // bypass from the old loader cannot guard the new loader's factory.
            val stock = ModernHookRuntime.requireModule().getInvoker(method)
                .setType(XposedInterface.Invoker.Type.ORIGIN)
            ModernHookRegistry.installFastMigrating("aosp-volume:factory", method, 0, XposedInterface.Hooker { chain ->
                val host = chain.thisObject ?: return@Hooker chain.proceed()
                if (!AospVolumeSettings.enabledXposed()) return@Hooker chain.proceed()
                try {
                    val native = AospVolumeGraph.create(host)
                    val replacement = Session(native) { requireNotNull(stock.invokeSpecial(host)) }
                    try {
                        val proxy = replacement.proxy()
                        AospVolumeCallbackBridge.install(loader)
                        proxy
                    } catch (error: Throwable) {
                        replacement.cancelScope()
                        throw error
                    }
                } catch (error: Throwable) {
                    if (error is VirtualMachineError || error is ThreadDeath) throw error
                    HookLog.i(TAG, "Native volume unavailable; retaining stock: $error")
                    chain.proceed()
                }
            })
        }
    }

    private class Session(private val native: Any, private val isolateScope: Boolean = true, private val stockFactory: () -> Any) {
        private val loader = native.javaClass.classLoader!!
        private val dialogType = HostClassLookup.load("com.android.systemui.plugins.VolumeDialog", false, loader)
        private val main = Handler(Looper.getMainLooper())
        private var stock: Any? = null
        private var failed = false
        private var destroyed = false
        private var initialized = false
        private var initArgs: Array<out Any?>? = null
        private var ownedScope: Any? = null

        fun proxy(): Any {
            if (isolateScope) installIsolatedScope()
            return Proxy.newProxyInstance(loader, arrayOf(dialogType)) { proxy, method, args ->
                when (method.name) {
                    "toString" -> "ONextBox Native Volume"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "init" -> {
                        if (!destroyed && !initialized) {
                            initialized = true
                            initArgs = args ?: emptyArray()
                            try {
                                method.invoke(stock ?: native, *initArgs!!)
                                HookLog.i(TAG, "Native volume initialization dispatched")
                            }
                            catch (error: Exception) { fallback(error) }
                        }
                        null
                    }
                    "destroy" -> {
                        if (!destroyed) {
                            destroyed = true
                            if (!failed || stock != null) runCatching {
                                dialogType.getMethod("destroy").invoke(stock ?: native)
                            }
                            initArgs = null
                            cancelScope()
                        }
                        null
                    }
                    else -> method.invoke(stock ?: native, *(args ?: emptyArray()))
                }
            }
        }

        private fun fallback(error: Throwable) {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                main.post { fallback(error) }
                return
            }
            if (failed || destroyed) return
            failed = true
            HookLog.i(TAG, "Native volume failed; restoring stock: $error")
            runCatching { dialogType.getMethod("destroy").invoke(native) }
            cancelScope()
            runCatching {
                stock = stockFactory()
                initArgs?.let { args -> dialogType.methods.single { it.name == "init" }.invoke(stock, *args) }
            }.onFailure { HookLog.i(TAG, "Stock volume restoration failed: $it") }
        }

        private fun installIsolatedScope() {
            fun type(name: String) = HostClassLookup.load(name, false, loader)
            val scopeType = type("kotlinx.coroutines.CoroutineScope")
            val contextType = type("kotlin.coroutines.CoroutineContext")
            val functionType = type("kotlin.jvm.functions.Function2")
            val original = AospVolumeGraph.field(native, "applicationCoroutineScope")
            val originalContext = scopeType.getMethod("getCoroutineContext").invoke(original)
            val callback = Proxy.newProxyInstance(loader, arrayOf(functionType)) { proxy, method, args ->
                when (method.name) {
                    "invoke" -> {
                        (args?.getOrNull(1) as? Throwable)?.let { error -> main.post { fallback(error) } }
                        type("kotlin.Unit").getField("INSTANCE").get(null)
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    else -> "ONextBox Volume Exception Handler"
                }
            }
            val handler = type("kotlinx.coroutines.CoroutineExceptionHandlerKt")
                .getMethod("CoroutineExceptionHandler", functionType).invoke(null, callback)
            val job = type("kotlinx.coroutines.SupervisorKt")
                .getMethod("SupervisorJob", type("kotlinx.coroutines.Job")).invoke(null, null)
            val plus = contextType.getMethod("plus", contextType)
            val context = plus.invoke(plus.invoke(originalContext, job), handler)
            ownedScope = type("kotlinx.coroutines.CoroutineScopeKt").getMethod("CoroutineScope", contextType)
                .invoke(null, context)
            native.javaClass.getDeclaredField("applicationCoroutineScope").apply { isAccessible = true }
                .set(native, ownedScope)
        }

        fun cancelScope() {
            ownedScope?.let { scope ->
                runCatching {
                    HostClassLookup.load("kotlinx.coroutines.CoroutineScopeKt", false, loader)
                        .getMethod("cancel", HostClassLookup.load("kotlinx.coroutines.CoroutineScope", false, loader),
                            java.util.concurrent.CancellationException::class.java)
                        .invoke(null, scope, null)
                }
            }
            ownedScope = null
        }
    }
}
