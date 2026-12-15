package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object BatteryAiAssistantHooker {
    private const val TAG = "BatteryAiAssistant"
    fun hook(loader: ClassLoader, apkPath: String) {
        SystemUiHookActivation.installReversible("$TAG:eligibility-v1", setOf(SystemExtrasSettings.AI_BATTERY),
            enabled = { SystemExtrasSettings.active(SystemExtrasSettings.AI_BATTERY) },
        ) { install(loader, apkPath) }
    }

    private fun install(loader: ClassLoader, apkPath: String) {
        runCatching {
            val stateKey = "$TAG:eligibility-v1"
            val saved = DexTargetCache.restoredState(stateKey) as? Method
            val method = saved ?: ApkDexSession.withSession(apkPath) { open ->
                val dex = open()
                val debugOverride = dex.findMethod { matcher {
                    usingStrings("oplus_battery_agent_debug_force_entry")
                    returnType = "boolean"; paramTypes(Context::class.java)
                } }.singleOrNull()
                val eligibility = if (debugOverride != null) {
                    debugOverride.callers.single { data ->
                        data.className == debugOverride.className && data.returnTypeName == "boolean" &&
                            data.paramTypeNames == listOf("android.content.Context")
                    }
                } else {
                    // Battery 1.3.7 removed the debug preference. Follow the shared
                    // eligibility call in the search index and battery home page.
                    val search = dex.findMethod { matcher {
                        declaredClass = "com.oplus.powermanager.fuelgaue.PowerSearchIndexablesProvider"
                        name = "agentAvailable"
                        returnType = "boolean"; paramTypes(Context::class.java)
                    } }.single()
                    search.invokes.distinctBy { it.descriptor }.single { data ->
                        data.className.startsWith("com.oplus.agent.") && data.returnTypeName == "boolean" &&
                            data.paramTypeNames == listOf("android.content.Context")
                    }.also { data ->
                        check(Modifier.isStatic(data.getMethodInstance(loader).modifiers))
                        check(data.callers.any { caller ->
                            caller.className == "com.oplus.powermanager.fuelgaue.PowerConsumptionActivity" &&
                                caller.methodName == "onCreate"
                        })
                    }
                }
                eligibility.callers.filter { it.isMethod }.forEach { caller ->
                    runCatching { ModernHookRuntime.requireModule().deoptimize(caller.getMethodInstance(loader)) }
                }
                eligibility.getMethodInstance(loader)
            }
            HotReloadLifecycle.register(stateKey, capture = { method })
            ModernHookRegistry.installFast("$TAG:$method", method) { chain ->
                if (SystemExtrasSettings.active(SystemExtrasSettings.AI_BATTERY) &&
                    chain.args.firstOrNull() != null && android.os.Process.myUid() / 100000 == 0) true
                else chain.proceed()
            }
            HookLog.i(TAG, "Native AI battery assistant eligibility hooked")
        }.onFailure { HookLog.w(TAG, "AI battery assistant interface unavailable", it) }
    }
}
