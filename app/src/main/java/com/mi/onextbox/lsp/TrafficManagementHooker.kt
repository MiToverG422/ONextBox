package com.mi.onextbox.lsp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import com.mi.onextbox.lsp.LspConfig.TrafficFeature
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernReflect
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Native TrafficMonitor controls; each feature has an independent rollback boundary. */
internal object TrafficManagementHooker {
    private const val TAG = "ONextBox-Traffic"
    private const val SCHEMA = "traffic-v3-inline"

    fun hook(loader: ClassLoader, apkPath: String) {
        val stateKey = "$TAG:targets@${System.identityHashCode(loader)}"
        SystemUiHookActivation.installReversible(
            stateKey, TrafficFeature.entries.mapTo(HashSet()) { it.key },
            enabled = { TrafficFeature.entries.any(::enabled) },
        ) {
            @Suppress("UNCHECKED_CAST")
            val saved = DexTargetCache.restoredState(stateKey) as? Map<String, Array<Method>>
            val targets = saved?.takeIf { it.containsKey(SCHEMA) } ?: run {
                HostDexMetadata.methods(loader, apkPath, "traffic-management", SCHEMA) {
                    TrafficManagementTargets(it).resolve(loader)
                } + (SCHEMA to emptyArray<Method>())
            }
            HotReloadLifecycle.register(stateKey, capture = { targets })
            Installer(loader, targets).install()
        }
    }

    private fun enabled(feature: TrafficFeature) = LspConfig.isTrafficFeatureEnabledXposed(feature)

    private class Installer(val loader: ClassLoader, val targets: Map<String, Array<Method>>) {
        private val prefix = "$TAG@${System.identityHashCode(loader)}:"

        private fun targets(key: String): List<Method> = requireNotNull(targets[key]) { "Missing target: $key" }.toList()

        private fun receiver(method: Method): Any? = if (Modifier.isStatic(method.modifiers)) null else {
            method.declaringClass.declaredFields.single {
                Modifier.isStatic(it.modifiers) && it.type == method.declaringClass
            }.apply { isAccessible = true }.get(null)
        }

        private fun feature(feature: TrafficFeature, group: String, block: () -> Unit) {
            // The previous installer attached all available groups. Match only a group's own
            // primary host method, never shared framework hooks or secondary caller metadata.
            val primary = targets[group]?.firstOrNull() ?: return
            SystemUiHookActivation.installReversible(
                "$prefix${feature.name}", setOf(feature.key),
                enabled = { enabled(feature) },
                legacyTarget = { it == primary },
            ) {
                block()
                HookLog.i(TAG, "Installed ${feature.name}")
            }
        }

        private fun hook(feature: TrafficFeature, target: Method, body: (XposedInterface.Chain) -> Any?) {
            ModernHookRegistry.installFast("$prefix${feature.name}:${target.toGenericString()}", target,
                XposedInterface.Hooker { chain -> if (enabled(feature)) body(chain) else chain.proceed() })
            // Recompile callers that may already contain an inlined stock check.
            targets["callers:${target.toGenericString()}"].orEmpty().forEach {
                runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
            }
        }

        fun install() {
            feature(TrafficFeature.GoogleNetworkControl, "google") {
                // This is evaluated lazily before the Google list and detail controls are filtered.
                hook(TrafficFeature.GoogleNetworkControl, targets("google").single()) { false }
            }
            feature(TrafficFeature.OtaNetworkControl, "ota") {
                // The same check also guards policy repair, not just the visible Wi-Fi switch.
                targets("ota").forEach { hook(TrafficFeature.OtaNetworkControl, it) { false } }
            }
            feature(TrafficFeature.ShowPreinstalledApps, "preinstalled") {
                val classifier = ModernReflect.findClass("com.android.settings.datausage.DataUsageUtils", loader)
                    .getDeclaredMethod("isDataApp", Context::class.java, Int::class.javaPrimitiveType)
                hook(TrafficFeature.ShowPreinstalledApps, classifier) { chain ->
                    val context = chain.getArg(0) as? Context
                    val uid = chain.getArg(1) as Int
                    if (context != null && isManageable(context, uid)) true else chain.proceed()
                }
                val model = targets("preinstalled")
                val filter = model.first()
                hook(TrafficFeature.ShowPreinstalledApps, filter) { chain ->
                    val context = chain.getArg(0) as? Context
                    val packageName = chain.getArg(1) as? String
                    if (context != null && packageName in TrafficManagementRules.hiddenPackages) {
                        runCatching {
                            val uid = context.packageManager.getApplicationInfo(packageName!!, 0).uid
                            isManageable(context, uid)
                        }.getOrElse { chain.proceed() }
                    } else chain.proceed()
                }
                model.getOrNull(1)?.let { excludedUid -> hook(TrafficFeature.ShowPreinstalledApps, excludedUid) { -1 } }
                filter.declaringClass.declaredMethods.forEach {
                    runCatching { ModernHookRuntime.requireModule().deoptimize(it) }
                }
                ModernReflect.findClass("com.oplus.trafficmonitor.view.datausagelist.appdatausage.OplusAppDataUsage", loader)
                    .declaredMethods.filter { it.name == "onCreate" }.forEach {
                        ModernHookRuntime.requireModule().deoptimize(it)
                    }
            }
            feature(TrafficFeature.BlockCloudNetworkRules, "cloud") {
                // Stop both active downloads and the shared sink used by downloaded/pushed lists.
                targets("cloud").forEach { hook(TrafficFeature.BlockCloudNetworkRules, it) { null } }
            }
            feature(TrafficFeature.ShowHiddenControls, "hidden") {
                targets("hidden").forEach { target ->
                    hook(TrafficFeature.ShowHiddenControls, target) { chain ->
                        when {
                            target.parameterCount == 0 -> emptyList<String>()
                            TrafficManagementRules.overrideList(chain.getArg(0)) -> arrayListOf<String>()
                            else -> chain.proceed()
                        }
                    }
                }
            }
            feature(TrafficFeature.RoamingBackgroundMode, "roaming") { installRoaming() }
            feature(TrafficFeature.RemoveDefaultLimit, "limit") {
                // Only suppress the implicit 100 GiB fallback; never overwrite saved user limits.
                val limit = targets("limit").single()
                hook(TrafficFeature.RemoveDefaultLimit, limit) { chain ->
                    if (limit.parameterCount == 0 || TrafficManagementRules.overrideLimit(chain.getArg(2))) false
                    else chain.proceed()
                }
            }
        }

        private fun installRoaming() {
            val feature = TrafficFeature.RoamingBackgroundMode
            // The native receiver and native policy writer require this OEM telephony API.
            val telephony = ModernReflect.findClass("android.telephony.OplusTelephonyManager", loader)
            require(telephony.getMethod("getRoamingReduction").returnType == Boolean::class.javaPrimitiveType)
            val roaming = targets("roaming")
            val bindRow = ArrayAdapter::class.java.getDeclaredMethod(
                "getView", Int::class.javaPrimitiveType, View::class.java, ViewGroup::class.java,
            )
            hook(feature, bindRow) { chain ->
                val row = chain.proceed()
                runCatching {
                    TrafficRoamingDialogTheme.applyToRow(
                        chain.thisObject as ArrayAdapter<*>, chain.getArg(2) as? ViewGroup, row as? View,
                    )
                }.onFailure { HookLog.w(TAG, "Could not apply native roaming chooser colors", it) }
                row
            }
            if (roaming.size == 7) {
                installInlineRoaming(roaming)
                return
            }
            val (regionGate, uiGate, writeTarget, nativeRead, readWrapper) = roaming
            val writeWrapper = roaming[5]
            val nativeWrite = writeTarget.apply { isAccessible = true }
            hook(feature, nativeRead) { chain ->
                currentMode(chain.getArg(0) as Context, chain.getArg(1) as Int)
            }
            val nativeReadMethod = nativeRead.apply { isAccessible = true }
            hook(feature, readWrapper) { chain ->
                nativeReadMethod.invoke(receiver(nativeReadMethod), chain.getArg(0), chain.getArg(1))
            }
            hook(feature, writeWrapper) { chain ->
                nativeWrite.invoke(receiver(nativeWrite), chain.getArg(0), chain.getArg(1), chain.getArg(2))
                null
            }
            hook(feature, regionGate) { true }
            hook(feature, uiGate) { true }
        }

        private fun installInlineRoaming(methods: List<Method>) {
            val feature = TrafficFeature.RoamingBackgroundMode
            val (gate, create, choose, brand, receive) = methods
            val region = methods[5]
            val query = methods[6]
            require(Modifier.isStatic(brand.modifiers) && brand.parameterCount == 0)
            brand.isAccessible = true
            val usage = create.declaringClass
            require(usage.name == TrafficManagementTargets.USAGE && choose.declaringClass == usage)
            val index = usage.getDeclaredField("u").apply { isAccessible = true }
            val labels = usage.getDeclaredField("t").apply { isAccessible = true }
            val preference = usage.getDeclaredField("s").apply { isAccessible = true }
            require(index.type == Int::class.javaPrimitiveType && labels.type == Array<String>::class.java)
            val setSummary = preference.type.getMethod("setSummary", CharSequence::class.java)
            val update = usage.getDeclaredMethod("z").apply { isAccessible = true }
            require(update.returnType == Void.TYPE)
            val calls = CaptureRequestScope<Method>()
            // The native UI indexes the labels with -1 if the brand check fails.
            // Keep these checks local to the verified read, selection and receiver.
            hook(feature, brand) { chain ->
                if (calls.get() === create || calls.get() === choose) true else chain.proceed()
            }
            hook(feature, region) { chain ->
                if (calls.get() === receive) true else chain.proceed()
            }
            hook(feature, query) { chain ->
                if (calls.get() === receive && chain.getArg(2) == TrafficManagementRules.ROAMING_FEATURE) true
                else chain.proceed()
            }
            hook(feature, receive) { chain ->
                val action = (chain.getArg(1) as? Intent)?.action
                if (action == TrafficManagementRules.ROAMING_ACTION) calls.withValue(receive) { chain.proceed() }
                else chain.proceed()
            }
            hook(feature, choose) { chain -> calls.withValue(choose) { chain.proceed() } }
            hook(feature, create) { chain ->
                val result = calls.withValue(create) { chain.proceed() }
                // Stock defaults to index 2 even for a UID with an existing policy.
                // Reconcile only the displayed value. No write until a user selection.
                runCatching {
                    val page = chain.thisObject ?: return@runCatching
                    val row = preference.get(page) ?: return@runCatching
                    val options = labels.get(page) as? Array<*> ?: return@runCatching
                    val item = ModernReflect.getObjectField(page, "mAppItem") ?: return@runCatching
                    val uid = ModernReflect.getIntField(item, "a")
                    val context = ModernReflect.callMethod(page, "getMContext") as Context
                    val mode = currentMode(context, uid)
                    val label = options.getOrNull(mode) as? String ?: return@runCatching
                    if (index.getInt(page) != mode) {
                        index.setInt(page, mode)
                        setSummary.invoke(row, label)
                        update.invoke(page)
                    }
                }.onFailure { HookLog.w(TAG, "Cannot reconcile background mode", it) }
                result
            }
            // Enable the row last so a partial installation never exposes it.
            hook(feature, gate) { chain ->
                // The brand test must already be effective before stock indexes its choices.
                if (calls.get() === create && runCatching { brand.invoke(null) }.getOrNull() != true) {
                    chain.proceed()
                } else true
            }
        }

        private fun currentMode(context: Context, uid: Int): Int {
            val prefs = context.getSharedPreferences("background_data", Context.MODE_PRIVATE)
            val saved = runCatching { prefs.getInt(uid.toString(), -1) }.getOrNull()
            if (saved != null && saved in 0..2) return saved
            val policy = runCatching {
                val service = requireNotNull(context.getSystemService("netpolicy"))
                ModernReflect.callMethod(service, "getUidPolicy", uid) as Int
            }.getOrDefault(0)
            return TrafficManagementRules.roamingMode(null, policy and 1 != 0)
        }

        private fun isManageable(context: Context, uid: Int): Boolean = runCatching {
            TrafficManagementRules.isApplicationUid(uid) &&
                context.packageManager.getPackagesForUid(uid)?.any { packageName ->
                    context.packageManager.checkPermission("android.permission.INTERNET", packageName) ==
                        PackageManager.PERMISSION_GRANTED
                } == true
        }.getOrDefault(false)
    }
}
