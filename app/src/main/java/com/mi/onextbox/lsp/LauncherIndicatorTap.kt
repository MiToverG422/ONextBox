package com.mi.onextbox.lsp

import android.content.Context
import android.content.Intent
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry

/**
 * Page-indicator tap target. The native setting only offers Breeno: a tap on the home page
 * indicator calls IndicatorEntry.startIndicatorApp(null), which builds the Breeno intent.
 * Verified against launcher 17.5.5 (IndicatorEntry keeps its names in that build).
 */
internal object LauncherIndicatorTap {
    const val KEY = "launcher_page_indicator_tap_target"
    const val BREENO = 0
    const val GOOGLE_SEARCH = 1
    const val GOOGLE_ASSISTANT = 2
    val values = listOf(BREENO, GOOGLE_SEARCH, GOOGLE_ASSISTANT)

    private const val TAG = "ONextBox-Launcher"
    private const val ENTRY = "com.android.launcher3.search.IndicatorEntry"
    private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
    private const val GOOGLE_ASSISTANT_APP = "com.google.android.apps.googleassistant"
    private const val GOOGLE_GEMINI_APP = "com.google.android.apps.bard"

    fun read(context: Context): Int =
        LspPreferenceStore.prefs(context).getInt(KEY, BREENO).takeIf { it in values } ?: BREENO

    fun save(context: Context, target: Int) =
        ModernXposedPreferenceSync.setIntAndSync(context, KEY, target.takeIf { it in values } ?: BREENO)

    /** Installed unconditionally; the target is read per tap so switching needs no restart. */
    fun install(loader: ClassLoader) {
        val entry = loader.loadClass(ENTRY)
        val start = entry.getDeclaredMethod("startIndicatorApp", Intent::class.java)
        val launcherField = entry.getDeclaredField("mLauncher").apply { isAccessible = true }
        ModernHookRegistry.installFast("indicatorTap:start", start) { chain ->
            val target = HookConfigSnapshot.int(KEY, BREENO) ?: BREENO
            // A non-null intent comes from widgets or cards; only the bare tap is redirected.
            if (target == BREENO || chain.args[0] != null) return@installFast chain.proceed()
            val context = launcherField.get(chain.thisObject) as? Context
                ?: return@installFast chain.proceed()
            if (launch(context, target)) null else chain.proceed()
        }
        HookLog.i(TAG, "Page indicator tap target hook installed")
    }

    private fun launch(context: Context, target: Int): Boolean {
        val pm = context.packageManager
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        val candidates = when (target) {
            GOOGLE_SEARCH -> listOf(
                Intent("android.search.action.GLOBAL_SEARCH").setPackage(GOOGLE_APP),
                Intent(Intent.ACTION_WEB_SEARCH).setPackage(GOOGLE_APP),
                pm.getLaunchIntentForPackage(GOOGLE_APP),
            )
            GOOGLE_ASSISTANT -> listOf(
                // Standalone Google Assistant app (works without system default assistant role).
                pm.getLaunchIntentForPackage(GOOGLE_ASSISTANT_APP),
                // Direct voice command entry in Google app (bypasses ColorOS Breeno interception).
                Intent(Intent.ACTION_VOICE_COMMAND).setPackage(GOOGLE_APP),
                // Standalone Gemini app if installed.
                pm.getLaunchIntentForPackage(GOOGLE_GEMINI_APP),
                // Fallback when Google is registered as the default VoiceInteractionService.
                Intent(Intent.ACTION_ASSIST).setPackage(GOOGLE_APP),
            )
            else -> emptyList()
        }
        for (intent in candidates.filterNotNull()) {
            if (intent.resolveActivity(pm) == null) continue
            val started = runCatching {
                context.startActivity(intent.addFlags(flags))
            }.onFailure { HookLog.w(TAG, "Indicator target unavailable: ${intent.action}", it) }
            if (started.isSuccess) return true
        }
        return false
    }
}
