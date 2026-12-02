package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The OEM labels the unlocked extreme rate "OP FPS Max 165Hz" in the refresh-rate menu. While the 165 Hz
 * switch is on, show it as "Max 165Hz" in both the popup entries and the value shown on the menu row.
 */
internal object SettingsRefreshRateLabel {
    private const val TAG = "SettingsRefreshRate"
    private const val MENU = "com.oplus.settings.feature.display.RefreshRateMenuPreference"
    private val OEM_PREFIX = Regex("""\bOP\s*FPS\s*Max\b""", RegexOption.IGNORE_CASE)
    private val reportedFailure = AtomicBoolean(false)

    /** Only the OEM prefix is replaced; every other label is returned unchanged. */
    fun relabel(text: CharSequence?): CharSequence? {
        if (text == null || !OEM_PREFIX.containsMatchIn(text)) return text
        return OEM_PREFIX.replace(text, "Max")
    }

    fun hook(loader: ClassLoader) {
        val menu = ModernReflect.findClass(MENU, loader)
        val chars = arrayOf<CharSequence>().javaClass
        val setEntries = ModernReflect.findMethodExact(menu, "setEntries", arrayOf(chars))
        val setAssignment = ModernReflect.findMethodExact(menu, "setAssignment", arrayOf(CharSequence::class.java))
        val prefix = "settings-refresh-label:${System.identityHashCode(loader)}:"
        ModernHookRegistry.installCompat(prefix + "entries", setEntries, object : ModernMethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!LspConfig.isSettingsRefreshRateUnlockedXposed()) return
                safely {
                    val labels = param.args.firstOrNull() as? Array<*> ?: return@safely
                    if (labels.none { it is CharSequence && OEM_PREFIX.containsMatchIn(it) }) return@safely
                    param.args[0] = Array<CharSequence?>(labels.size) { relabel(labels[it] as? CharSequence) }
                }
            }
        })
        ModernHookRegistry.installCompat(prefix + "assignment", setAssignment, object : ModernMethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!LspConfig.isSettingsRefreshRateUnlockedXposed()) return
                safely { param.args[0] = relabel(param.args.firstOrNull() as? CharSequence) }
            }
        })
        HookLog.i(TAG, "extreme-rate label hooks installed")
    }

    private fun safely(block: () -> Unit) {
        runCatching(block).onFailure {
            if (reportedFailure.compareAndSet(false, true)) HookLog.w(TAG, "extreme-rate label update failed", it)
        }
    }
}
