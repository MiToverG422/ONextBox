package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.mi.onextbox.R
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import io.github.libxposed.api.XposedInterface
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal object AospChargingHooker {
    private const val RIPPLE_STATE = "aosp-charging-ripple"

    private const val SOUND = "com.oplus.systemui.statusbar.notification.power.OplusPowerUISoundUtil"

    fun hook(loader: ClassLoader) {
        // registerCallbacks installs host listeners without a matching unregister
        // method. Keep this low-frequency gate while they exist to suppress our
        // added ripple when the switch is off, including on the next handoff.
        SystemUiHookActivation.install(
            RIPPLE_STATE, setOf(AospUiSettings.CHARGING_EFFECT),
            { AospUiSettings.enabledXposed(AospUiSettings.CHARGING_EFFECT) },
        ) { ripple(loader) }
        SystemUiHookActivation.installReversible(
            "aosp-charging-sound", setOf(AospUiSettings.CHARGING_SOUND),
            { AospUiSettings.enabledXposed(AospUiSettings.CHARGING_SOUND) },
            legacyTarget = { it.declaringClass.name == SOUND && it.name == "playPowerUISound" },
        ) { sound(loader) }
    }

    private fun ripple(loader: ClassLoader) {
        val type = HostClassLookup.load("com.android.systemui.charging.WiredChargingRippleController", false, loader)
        val callbacks = type.getMethod("registerCallbacks")
        val originals = Collections.synchronizedMap(IdentityHashMap<Any, Boolean>())
        val registered = Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()))
        val ready = AtomicBoolean(false)
        val pending = AtomicInteger()
        ModernHookBridge.hookAllMethods(type, "registerCallbacks", HookInterceptor(
            before = fun(param: HookCall) {
                val owner = param.thisObject ?: return
                if (!registered.add(owner)) param.result = null
            },
            after = fun(param: HookCall) {
                if (param.throwable != null) param.thisObject?.let { registered.remove(it) }
            },
        ))
        ModernHookBridge.hookAllMethods(type, "startRipple", HookInterceptor(
            before = fun(param: HookCall) {
                val owner = param.thisObject ?: return
                if (!AospUiSettings.enabledXposed(AospUiSettings.CHARGING_EFFECT) && originals[owner] != true) param.result = null
                else HookLog.i("ONextBox-AospCharging", "Native charging ripple requested")
            },
            after = fun(param: HookCall) {
                val failure = param.throwable ?: return
                if (param.thisObject !in originals) return
                ready.set(false)
                HookLog.w("ONextBox-AospCharging", "Ripple failed; retaining OEM animation", failure)
                param.result = null
            },
        ))
        ModernHookBridge.hookAllConstructors(type, HookInterceptor(
            after = fun(param: HookCall) {
                if (param.throwable != null) return
                val owner = param.thisObject ?: return
                if (!AospUiSettings.enabledXposed(AospUiSettings.CHARGING_EFFECT) || originals.containsKey(owner)) return
                originals[owner] = ModernReflect.getObjectField(owner, "rippleEnabled") == true
                ModernReflect.setObjectField(owner, "rippleEnabled", true)
                pending.incrementAndGet()
                val posted = runCatching { Handler(Looper.getMainLooper()).post {
                    try {
                        callbacks.invoke(owner)
                        ready.set(true)
                        HookLog.i("ONextBox-AospCharging", "Native charging ripple callbacks ready")
                    } catch (error: Exception) {
                        registered.remove(owner)
                        runCatching { ModernReflect.setObjectField(owner, "rippleEnabled", originals.remove(owner) == true) }
                        HookLog.w("ONextBox-AospCharging", "Ripple callback registration failed", error)
                    } finally {
                        pending.decrementAndGet()
                    }
                } }.getOrDefault(false)
                if (!posted) {
                    pending.decrementAndGet()
                    ModernReflect.setObjectField(owner, "rippleEnabled", originals.remove(owner) == true)
                }
            },
        ))
        runCatching {
            val stock = HostClassLookup.load("com.oplus.systemui.keyguard.charginganim.ChargingAnimationImpl", false, loader)
            stock.declaredMethods.filter { it.name.contains("createChargeAnim") }.forEach { method ->
                ModernHookBridge.hookMethodFast(method, HookInterceptor(
                    before = fun(param: HookCall) {
                        if (ready.get() && AospUiSettings.enabledXposed(AospUiSettings.CHARGING_EFFECT)) param.result = null
                    },
                ))
            }
        }.onFailure { HookLog.w("ONextBox-AospCharging", "OEM animation adapter unavailable", it) }
        // registerCallbacks installs two SystemUI-owned listeners. Keep them attached across generations.
        HotReloadLifecycle.register(RIPPLE_STATE,
            canPrepare = { pending.get() == 0 }, canReload = { pending.get() == 0 },
            capture = { arrayOf(synchronized(registered) { registered.toTypedArray() },
                synchronized(originals) { IdentityHashMap(originals) }, ready.get()) },
            detach = { registered.clear(); originals.clear(); ready.set(false) },
            restore = { saved ->
                if (saved is Array<*>) {
                    (saved[0] as Array<*>).filterNotNullTo(registered)
                    (saved[1] as Map<*, *>).forEach { (owner, original) ->
                        if (owner != null && original is Boolean) originals[owner] = original
                    }
                    ready.set(saved[2] == true)
                }
            })
    }

    private fun sound(loader: ClassLoader) {
        val type = HostClassLookup.load(SOUND, false, loader)
        type.declaredMethods.filter { it.name == "playPowerUISound" }.forEach { method ->
            ModernHookRegistry.installFastMigrating("aosp-charging-sound:$method", method, 0,
                XposedInterface.Hooker { chain ->
                    val owner = chain.thisObject ?: return@Hooker chain.proceed()
                    if (!AospChargingRules.replaceSound(AospUiSettings.enabledXposed(AospUiSettings.CHARGING_SOUND),
                            chain.args.firstOrNull() as? Int)) return@Hooker chain.proceed()
                    val played = runCatching {
                        val context = ModernReflect.getObjectField(owner, "context") as Context
                        val module = context.createPackageContext("com.mi.onextbox", 0)
                        module.resources.openRawResourceFd(R.raw.aosp_charging_started).use { check(it.length > 0) }
                        val player = ModernReflect.getObjectField(owner, "notificationPlayer") ?: return@runCatching false
                        val uri = Uri.parse("android.resource://com.mi.onextbox/${R.raw.aosp_charging_started}")
                        val attributes = AudioAttributes.Builder()
                            .setLegacyStreamType(android.media.AudioManager.STREAM_SYSTEM).build()
                        ModernReflect.callMethod(player, "play", context, uri, false, attributes, 1f)
                        true
                    }.onFailure { HookLog.w("ONextBox-AospCharging", "Stock charging sound retained", it) }
                        .getOrDefault(false)
                    if (played) null else chain.proceed()
                })
        }
    }
}

internal object AospChargingRules {
    fun replaceSound(enabled: Boolean, flag: Int?) = enabled && flag == 3
}
