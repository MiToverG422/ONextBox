package com.mi.onextbox.lsp

import android.content.Context
import android.content.Intent
import android.app.Activity
import android.provider.Settings
import android.view.View
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.io.FileDescriptor

internal object InstallerCleanupHooker {
    private const val TAG = "ONextBox-InstallerCleanup"
    private val application by lazy { HostClassLookup.load("android.app.ActivityThread").getDeclaredMethod("currentApplication") }
    private fun context() = runCatching { application.invoke(null) as? Context }.getOrNull()
    private fun maySkip(context: Context? = context()): Boolean = context != null && runCatching {
        InstallerCleanupRules.maySkip(
            Settings.Global.getInt(context.contentResolver, "children_mode_on", 0) == 1,
            Settings.Secure.getInt(context.contentResolver, "minors_mode", 0) == 1 &&
                Settings.Secure.getInt(context.contentResolver, "minors_mode_enabled", 0) == 1)
    }.getOrDefault(false)
    private fun scan(context: Context? = context()) = InstallerCleanupSettings.active(InstallerCleanupSettings.APP_SKIP_SCAN) && maySkip(context)

    fun hook(loader: ClassLoader, apkPath: String, packageName: String) {
        val key = "$TAG@${System.identityHashCode(loader)}:$packageName"
        val stateKey = "$key:targets-v1"
        val saved = HotReloadLifecycle.restoredState(stateKey) as? Map<*, *>
        val cache = mutableMapOf<String, Array<Method>>()
        val loaded = mutableSetOf<String>()
        if (saved != null && InstallerCleanupTargets.SCHEMA in saved && DexTargetCache.restoredState(stateKey) != null) {
            saved.forEach { (name, methods) ->
                if (name is String && methods is Array<*> && methods.all { it is Method }) {
                    cache[name] = methods.filterIsInstance<Method>().toTypedArray()
                }
            }
        }
        // toMap() on an empty cache returns a Kotlin singleton owned by this APK.
        // The API 102 handoff only accepts framework-owned containers.
        HotReloadLifecycle.register(stateKey, capture = { LinkedHashMap(cache) })
        InstallerHookPlan.forPackage(packageName).forEach { (option, names) ->
            val enabled = { InstallerCleanupSettings.active(option) }
            val session = ModernHotReloadSession.current
            val legacy = if (session == null || session.previousTargets.isEmpty()) emptySet() else buildSet {
                for (name in names) {
                    val methods = (saved?.get(name) as? Array<*>)?.filterIsInstance<Method>().orEmpty()
                    addAll(InstallerHookPlan.previousBindings(name, methods))
                }
                if (option == InstallerCleanupSettings.NATIVE_UI) {
                    session.previousTargets.filterTo(this, InstallerHookPlan::legacyNativeTarget)
                }
            }
            // Old unconditional installs have no activation record. Match only this
            // option's own slots, never deoptimization callers or another feature.
            if (session != null && !enabled()) legacy.forEach(session::retireLegacyFirstSlot)
            SystemUiHookActivation.installReversible("$key:$option", setOf(option) + InstallerCleanupSettings.legacyKeys,
                enabled, legacyTarget = { it in legacy && enabled() }) {
                if (option !in loaded && names.any { it !in cache }) {
                    val resolved = ApkDexSession.withSession(apkPath) { open ->
                        InstallerCleanupTargets.resolve(open(), loader, packageName, names)
                    }
                    cache.putAll(resolved)
                    loaded += option
                }
                if (option == InstallerCleanupSettings.NATIVE_UI && cache["native"] != null) NativeInstallerThemeHooker.hook()
                installGroups(loader, key, cache.filterKeys { it in names })
            }
        }
    }

    private fun installGroups(loader: ClassLoader, key: String, targets: Map<String, Array<Method>>) {
        fun install(group: String, count: Int, action: (Array<Method>) -> Unit) {
            val methods = targets[group] ?: return
            runCatching {
                require(methods.size >= count)
                action(methods)
                methods.drop(count).forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
                HookLog.i(TAG, "$key $group hook installed")
            }.onFailure {
                ModernHookRegistry.unhookPrefix("$key:$group:")
                HookLog.w(TAG, "$group unavailable; native behavior retained", it)
            }
        }
        fun method(group: String, index: Int, target: Method, action: XposedInterface.Hooker) {
            ModernHookRegistry.installFastMigrating("$key:$group:$index", target, 0, action)
        }
        install("market-card", 2) { methods ->
            method("market-card", 0, methods[0], XposedInterface.Hooker { chain ->
                val view = chain.thisObject as? View
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS) && view != null && InstallerPromotionCards.matches(view)) {
                    val args = chain.args.toTypedArray(); args[0] = View.GONE
                    chain.proceed(args)
                } else chain.proceed()
            })
            method("market-card", 1, methods[1], XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) {
                    val activity = chain.thisObject as? Activity
                    if (activity?.packageName == InstallerCleanupSettings.APP_DETAIL) {
                        activity.window?.decorView?.let(InstallerPromotionCards::hide)
                    }
                }
                result
            })
            HotReloadLifecycle.afterCommit {
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) {
                    runCatching { InstallerPromotionCards.refreshOwnedActivities() }
                        .onSuccess { HookLog.i(TAG, "Existing market promotion cards hidden: $it") }
                        .onFailure { HookLog.w(TAG, "Existing promotion refresh unavailable", it) }
                }
            }
        }
        install("network", 1) { methods ->
            methods.forEachIndexed { index, target ->
                method("network", index, target, XposedInterface.Hooker { chain ->
                    InstallerNetworkAccess.check(target.name, chain.args.firstOrNull() as? FileDescriptor,
                        InstallerCleanupSettings.active(InstallerCleanupSettings.APP_BLOCK_NETWORK))
                    chain.proceed()
                })
            }
        }
        install("fast-prepare", 2) { methods ->
            val fallback = methods[1].declaringClass.declaredConstructors.single { it.parameterCount == 3 &&
                it.parameterTypes[1].name == "com.heytap.cdo.security.domain.expgray.ConfigResult" &&
                it.parameterTypes[2] == String::class.java }
            method("fast-prepare", 0, methods[0], XposedInterface.Hooker { chain ->
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_BLOCK_NETWORK) && maySkip()) {
                    runCatching { fallback.newInstance(null, null, "") }.getOrNull() ?: chain.proceed()
                } else chain.proceed()
            })
        }
        install("scan-card", 1) { methods ->
            method("scan-card", 0, methods[0], XposedInterface.Hooker { chain ->
                val view = chain.thisObject as? View ?: return@Hooker chain.proceed()
                if (scan(view.context)) {
                    view.visibility = View.GONE
                    null
                } else {
                    chain.proceed()
                }
            })
        }
        install("collection-notice", 2) { methods ->
            if (methods[0].returnType == Boolean::class.javaPrimitiveType) {
                val factory = methods[1].let { it.declaringClass.name to it.name }
                method("collection-notice", 0, methods[0], XposedInterface.Hooker { chain ->
                    if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_HIDE_COLLECTION_NOTICE) && maySkip() &&
                        InstallerCleanupRules.noticeCaller(Thread.currentThread().stackTrace.toList(), factory)) true
                    else chain.proceed()
                })
                ModernHookRuntime.requireModule().deoptimize(methods[1])
            } else {
                // realme UI 17: skip the two parsing dialog.g show methods instead of widening the whitelist helper.
                methods.take(2).forEachIndexed { index, target ->
                    method("collection-notice", index, target, XposedInterface.Hooker { chain ->
                        if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_HIDE_COLLECTION_NOTICE) && maySkip()) null
                        else chain.proceed()
                    })
                }
            }
        }
        install("route", 2) { methods ->
            val factory = methods[1].let { it.declaringClass.name to it.name }
            method("route", 0, methods[0], XposedInterface.Hooker { chain ->
                if (scan(chain.getArg(0) as? Context) && InstallerCleanupRules.routeCaller(Thread.currentThread().stackTrace.toList(), factory)) false
                else chain.proceed()
            })
            ModernHookRuntime.requireModule().deoptimize(methods[1])
        }
        install("plain", 2) { methods ->
            methods.take(2).forEachIndexed { index, target ->
                method("plain", index, target, XposedInterface.Hooker { chain ->
                    if (scan()) { if (index == 0) 0 else "0" } else chain.proceed()
                })
            }
        }
        val recommendTargets = targets["recommend"]
        // The realme UI 17 fallback resolves two targets (coroutine request + cache helper).
        val recommendCount = if (recommendTargets != null && recommendTargets.size >= 3 &&
            recommendTargets[2].parameterTypes.firstOrNull()?.name == "com.heytap.cdo.card.domain.dto.ViewLayerWrapDto") 3
        else minOf(2, recommendTargets?.size ?: 0)
        install("recommend", recommendCount) { methods ->
            methods.take(2).forEachIndexed { index, target ->
                method("recommend", index, target, XposedInterface.Hooker { chain ->
                    if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) null else chain.proceed()
                })
            }
            if (recommendCount >= 3) {
                method("recommend", 2, methods[2], XposedInterface.Hooker { chain ->
                    if (!InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) chain.proceed() else {
                        val args = chain.args.toTypedArray(); args[0] = null
                        chain.proceed(args)
                    }
                })
            }
        }
        install("cancel", 2) { methods ->
            if (methods[0].parameterCount == 3) {
                // realme UI 17 reads both switches through shared preference helpers; only flip the cancel-recommend keys.
                method("cancel", 0, methods[0], XposedInterface.Hooker { chain ->
                    if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS) &&
                        chain.getArg(1) == "cancel_recommend_switch") false else chain.proceed()
                })
                method("cancel", 1, methods[1], XposedInterface.Hooker { chain ->
                    if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS) &&
                        chain.getArg(1) == "show_cancel_recommend_switch") "0" else chain.proceed()
                })
            } else {
                methods.take(2).forEachIndexed { index, target ->
                    method("cancel", index, target, XposedInterface.Hooker { chain ->
                        if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) false else chain.proceed()
                    })
                }
            }
        }
        install("risk-ad", 1) { methods ->
            method("risk-ad", 0, methods[0], XposedInterface.Hooker { chain ->
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.APP_REMOVE_ADS)) null else chain.proceed()
            })
        }
        install("native", 4) { methods ->
            method("native", 0, methods[0], XposedInterface.Hooker { chain ->
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.NATIVE_UI) && maySkip()) true else chain.proceed()
            })
            method("native", 1, methods[3], XposedInterface.Hooker { chain ->
                if (InstallerCleanupRules.legacyFile((chain.getArg(0) as? Activity)?.intent?.data?.scheme,
                        InstallerCleanupSettings.active(InstallerCleanupSettings.NATIVE_UI)) && maySkip()) false else chain.proceed()
            })
            val legacy = loader.loadClass("com.android.packageinstaller.PackageInstallerActivity")
            val setClass = Intent::class.java.getDeclaredMethod("setClass", Context::class.java, Class::class.java)
            method("native", 2, setClass, XposedInterface.Hooker { chain ->
                if (InstallerCleanupSettings.active(InstallerCleanupSettings.NATIVE_UI) && maySkip() &&
                    (chain.getArg(1) as? Class<*>)?.name == "com.android.packageinstaller.oplus.OPlusPackageInstallerActivity") {
                    val args = chain.args.toTypedArray(); args[1] = legacy
                    chain.proceed(args)
                } else chain.proceed()
            })
            methods.take(3).drop(1).forEach { ModernHookRuntime.requireModule().deoptimize(it) }
        }
    }
}
