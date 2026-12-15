package com.mi.onextbox.lsp

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method

/** Strict, independently verifiable lookups for obfuscated OEM methods. */
internal class TrafficManagementTargets(private val dex: DexKitBridge) {
    /** Only host reflection objects survive a module reload; no DexKit/JNI object is exported. */
    fun resolve(loader: ClassLoader): Map<String, Array<Method>> {
        val resolved = linkedMapOf<String, Array<Method>>()
        val lookups: Map<String, () -> List<MethodData>> = linkedMapOf(
            "google" to { listOf(google()) }, "ota" to ::ota, "preinstalled" to ::preinstalled,
            "cloud" to ::cloud, "hidden" to ::hidden, "limit" to { listOf(limit()) }, "roaming" to ::roaming,
        )
        lookups.forEach { (key, lookup) ->
            runCatching {
                val data = lookup()
                val methods = data.map { it.getMethodInstance(loader) }
                data.zip(methods).forEach { (target, method) ->
                    resolved["callers:${method.toGenericString()}"] = runCatching {
                        (target.callers + target.callers.flatMap { it.callers }).distinctBy { it.descriptor }
                            .map { it.getMethodInstance(loader) }.toTypedArray()
                    }.getOrDefault(emptyArray())
                }
                resolved[key] = methods.toTypedArray()
            }.onFailure { HookLog.w("ONextBox-Traffic", "Target lookup unavailable: $key", it) }
        }
        return resolved
    }
    private fun anchored(text: String, result: String, vararg parameters: String): MethodData =
        dex.findMethod {
            matcher { usingStrings(text); returnType = result; paramTypes(parameters.toList()) }
        }.single()

    fun google(): MethodData = dex.findMethod {
        matcher { usingStrings("IgnoreGmsUserSet"); returnType = "boolean" }
    }.single { it.paramTypeNames.isEmpty() || it.paramTypeNames == listOf(CONTEXT, "java.lang.String") }

    fun ota(): List<MethodData> {
        val packageCheck = anchored("isKeepWifiAppByPackageInfo: context or packageInfo is null",
            "boolean", CONTEXT, "android.content.pm.PackageInfo")
        val nameCheck = dex.findMethod {
            matcher {
                declaredClass = packageCheck.className; returnType = "boolean"; paramTypes("java.lang.String")
                addInvoke { declaredClass = "java.util.List"; name = "contains" }
            }
        }.single()
        val uidCheck = anchored("isKeepWifiAppByUid: context is null or invalid uid=", "boolean", CONTEXT, "int")
        return listOf(nameCheck, packageCheck, uidCheck)
    }

    fun preinstalled(): List<MethodData> {
        val filter = dex.findMethod {
            matcher {
                returnType = "boolean"; paramTypes(CONTEXT, "java.lang.String")
                usingStrings("android.permission.INTERNET")
            }
        }.single { target ->
            target.className == MODEL || target.className.startsWith("com.oplus.trafficmonitor.model.") &&
                target.usingStrings.any { it == "NetworkControlLoader" }
        }
        // 17.7.1 removed the separate games UID method from this model.
        val gamesUid = dex.findMethod {
            matcher { declaredClass = filter.className; returnType = "int"; paramTypes(); usingStrings("com.oplus.games") }
        }.singleOrNull()
        return listOfNotNull(filter, gamesUid)
    }

    fun cloud(): List<MethodData> = listOf(
        anchored("/api/client/app-disabled/v1/query-all", "void", CONTEXT),
        anchored("setAppNetworkStateList", "void", CONTEXT, "java.lang.String"),
    )

    fun hidden(): List<MethodData> {
        val named = TrafficManagementRules.hiddenFeatures.mapNotNull { key ->
            dex.findMethod { matcher { usingStrings(key); returnType = "java.util.List"; paramCount = 0 } }
                .singleOrNull()
        }
        if (named.size == TrafficManagementRules.hiddenFeatures.size) return named
        val lists = anchored("getStringListForFeature error:", "java.util.ArrayList", "java.lang.String")
        return named + lists
    }

    fun limit(): MethodData {
        val flag = TrafficManagementRules.LIMIT_FEATURE
        val direct = dex.findMethod { matcher { usingStrings(flag); returnType = "boolean"; paramCount = 0 } }
        if (direct.isNotEmpty()) return direct.single()
        // The implicit 100 GiB default is now in the long-valued limit reader.
        // Only intercept its boolean feature query, never the saved limit itself.
        val reader = anchored(flag, "long", CONTEXT, "int")
        return reader.invokes.single { method ->
            method.returnTypeName == "boolean" && method.paramTypeNames == listOf(
                "android.content.ContentResolver", "com.oplus.coreapp.appfeature.AppFeatureProviderUtils\$FeatureID",
                "java.lang.String",
            )
        }
    }

    fun roaming(): List<MethodData> {
        val flag = anchored("com.oplus.trafficmonitor.customize_roaming_reduction", "boolean")
        if (flag.className == CUSTOM && flag.callers.any { it.className == USAGE && it.name == "onCreate" }) {
            return inlineRoaming(flag)
        }
        val region = flag.callers.single { it.returnTypeName == "boolean" && it.paramTypeNames.isEmpty() }
        val ui = region.callers.single { it.className == CUSTOM && it.paramTypeNames.isEmpty() }
        val write = anchored("setBackgroundDataType uid: ", "void", CONTEXT, "int", "int")
        val read = dex.findMethod {
            matcher {
                declaredClass = write.className; returnType = "int"
                paramTypes(CONTEXT, "int"); usingStrings("background_data")
            }
        }.single()
        val readWrapper = dex.findMethod {
            matcher { declaredClass = CUSTOM; returnType = "int"; paramTypes(CONTEXT, "int") }
        }.single()
        val writeWrapper = dex.findMethod {
            matcher { declaredClass = CUSTOM; returnType = "void"; paramTypes(CONTEXT, "int", "int") }
        }.single()
        return listOf(region, ui, write, read, readWrapper, writeWrapper)
    }

    // 17.7.1 keeps the gate but inlines both preference wrappers. Resolve the
    // brand and region checks from the actual call graph, never by name alone.
    private fun inlineRoaming(flag: MethodData): List<MethodData> {
        val create = flag.callers.single { it.className == USAGE && it.name == "onCreate" }
        val write = anchored("setBackgroundDataType uid: ", "void", CONTEXT, "int", "int")
        val choose = write.callers.single {
            it.className == USAGE && it.paramTypeNames == listOf(USAGE, "android.content.DialogInterface", "int")
        }
        val receive = dex.findMethod {
            matcher {
                declaredClass = "com.oplus.trafficmonitor.backgrounddata.RoamingStatusReceiver"
                name = "onReceive"
                usingStrings(TrafficManagementRules.ROAMING_FEATURE, TrafficManagementRules.ROAMING_ACTION)
            }
        }.single()
        val checks = flag.invokes.filter { it.paramTypeNames.isEmpty() && it.returnTypeName == "boolean" }
        val brand = checks.single { check ->
            create.invokes.any { it.descriptor == check.descriptor } &&
                choose.invokes.any { it.descriptor == check.descriptor }
        }
        val region = checks.single { check ->
            check.descriptor != brand.descriptor && receive.invokes.any { it.descriptor == check.descriptor }
        }
        val feature = flag.invokes.single { query ->
            query.paramTypeNames.size == 3 && query.paramTypeNames.last() == "java.lang.String" &&
                query.returnTypeName == "boolean" && receive.invokes.any { it.descriptor == query.descriptor }
        }
        return listOf(flag, create, choose, brand, receive, region, feature)
    }

    companion object {
        const val USAGE = "com.oplus.trafficmonitor.view.datausagelist.appdatausage.OplusAppDataUsage"
        const val CONTEXT = "android.content.Context"
        const val CUSTOM = "com.oplus.trafficmonitor.CustomTrafficSetting"
        const val MODEL = "com.oplus.trafficmonitor.model.NetworkControlDataModel"
    }
}
