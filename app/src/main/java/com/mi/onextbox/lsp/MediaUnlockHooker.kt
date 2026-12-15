package com.mi.onextbox.lsp

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

internal object MediaUnlockHooker {
    fun camera(loader: ClassLoader, path: String) = hook(MediaUnlockCatalog.App.Camera, loader, path)
    fun gallery(loader: ClassLoader, path: String) = hook(MediaUnlockCatalog.App.Gallery, loader, path)

    private fun hook(app: MediaUnlockCatalog.App, loader: ClassLoader, path: String) {
        val tag = "ONextBox-${app.name}Unlock"
        val prefix = "$tag@${System.identityHashCode(loader)}:"
        val stateKey = "${prefix}targets"
        val keys = MediaUnlockSettings.watchedKeys(app)
        SystemUiHookActivation.installReversible(
            stateKey, keys, enabled = { MediaUnlockSettings.active(app) },
        ) {
            // Store only framework/host objects across module generations.
            val saved = DexTargetCache.restoredState(stateKey) as? Map<*, *>
            val targets = saved?.takeIf { it.containsKey(MediaUnlockTargets.SCHEMA) }?.mapNotNull { (key, value) ->
                (key as? String)?.let { it to (value as? Array<*>)?.filterIsInstance<Method>().orEmpty().toTypedArray() }
            }?.toMap() ?: HostDexMetadata.methods(loader, path, "media-unlock-${app.name.lowercase()}", MediaUnlockTargets.SCHEMA) {
                if (app == MediaUnlockCatalog.App.Camera) MediaUnlockTargets.camera(it, loader)
                else MediaUnlockTargets.gallery(it, loader)
            }
            val reached = ConcurrentHashMap.newKeySet<String>()
            val modes = if (app == MediaUnlockCatalog.App.Camera) CameraModeSupport(loader) else null
            val unavailable = ConcurrentHashMap.newKeySet<String>()
            fun result(key: String?): Boolean? {
                val desired = MediaUnlockSettings.overrideValue(app, key) ?: return null
                if (desired && key != null && modes?.allowOverride(key) == false) {
                    if (unavailable.add(key)) HookLog.i(tag, "Retained factory setting for $key; native capture stream not reported")
                    return null
                }
                if (key != null && reached.add(key)) HookLog.i(tag, "Native eligibility reached: $key=$desired")
                return desired
            }
            if (app == MediaUnlockCatalog.App.Camera) {
                targets.getValue("readers").forEachIndexed { index, method ->
                    ModernHookRegistry.installFast("${prefix}reader:$index", method, XposedInterface.Hooker { chain ->
                        result(chain.getArg(0) as? String) ?: chain.proceed()
                    })
                }
            } else {
                val dispatcher = targets.getValue("dispatcher").single()
                val getter = targets.getValue("key").single().apply { isAccessible = true }
                check(GalleryAiRetouchRules.configMethod(dispatcher))
                ModernHookRegistry.installFast("${prefix}dispatcher", dispatcher, XposedInterface.Hooker { chain ->
                    val key = runCatching { getter.invoke(chain.getArg(0)) as? String }.getOrNull()
                    result(key) ?: chain.proceed()
                })
                targets.getValue("stringReaders").forEachIndexed { index, method ->
                    check(MediaUnlockTargets.galleryKeyReader(method))
                    val keyIndex = method.parameterTypes.indexOf(String::class.java)
                    ModernHookRegistry.installFast("${prefix}string:$index", method, XposedInterface.Hooker { chain ->
                        result(chain.getArg(keyIndex) as? String) ?: chain.proceed()
                    })
                }
                val functions = targets["functionReaders"].orEmpty()
                if (functions.isNotEmpty()) SystemUiHookActivation.installReversible(
                    "${prefix}ai-filter", setOf("gallery_unlock_filter_ai"),
                    enabled = { MediaUnlockSettings.enabledXposed("gallery_unlock_filter_ai") },
                    legacyTarget = { it == functions.first() },
                ) {
                    functions.forEachIndexed { index, method ->
                        ModernHookRegistry.installFast("${prefix}function:$index", method, XposedInterface.Hooker { chain ->
                            val key = chain.getArg(0) as? String
                            if (key == "pref_ai_filter_enable") result(key) ?: chain.proceed() else chain.proceed()
                        })
                    }
                }
            }
            // Changes between packs do not deactivate the shared reader. Revisit only the
            // affected callers when another pack turns on, without scanning the APK again.
            val processed = HashSet<Method>()
            var selected: Set<String>? = null
            fun refreshCallers() {
                val current = keys.filterTo(HashSet(), MediaUnlockSettings::enabledXposed)
                if (current == selected) return
                selected = current
                MediaUnlockTargets.callersFor(targets, app, current::contains).forEach { method ->
                    if (processed.add(method)) runCatching { ModernHookRuntime.requireModule().deoptimize(method) }
                        .onFailure { HookLog.w(tag, "Eligibility caller deoptimization unavailable: ${method.name}", it) }
                }
            }
            refreshCallers()
            val main = Handler(Looper.getMainLooper())
            var prefs: SharedPreferences? = null
            val update = Runnable {
                HotReloadLifecycle.withHook<Unit>({}) {
                    if (prefs != null) runCatching { refreshCallers() }
                        .onFailure { HookLog.w(tag, "Unable to refresh native media callers", it) }
                }
            }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key in keys || key == MODERN_PREFERENCES_READY_KEY ||
                    key == MODERN_PREFERENCES_REVISION_KEY) {
                    main.removeCallbacks(update)
                    main.post(update)
                }
            }
            fun attach() {
                if (prefs != null) return
                prefs = ModernHookRuntime.remotePreferences("lsp_features")?.also {
                    it.registerOnSharedPreferenceChangeListener(listener)
                }
                main.post(update)
            }
            HotReloadLifecycle.register(stateKey, capture = { targets },
                detach = {
                    prefs?.unregisterOnSharedPreferenceChangeListener(listener)
                    prefs = null
                    main.removeCallbacks(update)
                },
                restore = { attach() },
                resumeAfterRejection = ::attach,
            )
            HotReloadLifecycle.afterCommit(::attach)
            HookLog.i(tag, "Independent media gates installed; active callers=${processed.size}")
        }
    }
}
