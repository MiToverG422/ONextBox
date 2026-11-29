package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.Collections
import java.util.WeakHashMap

/**
 * Keeps the selected bottom-search entry in the launcher settings usable.
 *
 * The launcher disables (greys out) the entry when the firmware region, the product
 * allowlist or a provider probe says the edition is unsupported. Those checks run again
 * after our onResume hooks on some builds, so enabling the entry once is not enough.
 */
internal object LauncherSearchEntryGuard {
    private const val TAG = "ONextBox-Launcher"
    private const val PREFERENCE = "androidx.preference.Preference"
    private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

    private val retained = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
    @Volatile private var hooked = false

    fun keepEnabled(entry: Any?, loader: ClassLoader?) {
        if (entry == null) return
        retained[entry] = true
        install(loader ?: entry.javaClass.classLoader)
        runCatching { ModernReflect.callMethod(entry, "setEnabled", true) }
        runCatching { ModernReflect.callMethod(entry, "setSelectable", true) }
    }

    @Synchronized
    private fun install(loader: ClassLoader?) {
        if (hooked) return
        val preference = ModernReflect.findClassIfExists(PREFERENCE, loader) ?: run {
            HookLog.w(TAG, "Preference class unavailable; search entry may be re-locked")
            return
        }
        runCatching {
            val handles = ModernHookBridge.hookAllMethods(preference, "setEnabled", object : ModernMethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject ?: return
                    if (retained[owner] == true && param.args.firstOrNull() == false) param.args[0] = true
                }
            })
            hooked = handles.isNotEmpty()
        }.onFailure { HookLog.w(TAG, "Failed to guard the search entry state", it) }
    }

    /** The Google bottom bar is a Google-app widget; its presence is the real requirement. */
    fun hasGoogleApp(context: Context?): Boolean = context != null && runCatching {
        context.packageManager.getApplicationInfo(GOOGLE_APP, 0).enabled
    }.getOrDefault(false)
}
