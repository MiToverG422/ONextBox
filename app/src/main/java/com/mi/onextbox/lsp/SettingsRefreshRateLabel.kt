package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import com.mi.onextbox.lsp.compat.ModernHookRegistry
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
        ModernHookRegistry.installFast(prefix + "entries", setEntries, HookInterceptor(
            before = fun(param: HookCall) {
                if (!LspConfig.isSettingsRefreshRateUnlockedXposed()) return
                safely {
                    val labels = param.argOrNull(0) as? Array<*> ?: return@safely
                    if (labels.none { it is CharSequence && OEM_PREFIX.containsMatchIn(it) }) return@safely
                    param[0] = Array<CharSequence?>(labels.size) { relabel(labels[it] as? CharSequence) }
                }
            },
        ))
        ModernHookRegistry.installFast(prefix + "assignment", setAssignment, HookInterceptor(
            before = fun(param: HookCall) {
                if (!LspConfig.isSettingsRefreshRateUnlockedXposed()) return
                safely { param[0] = relabel(param.argOrNull(0) as? CharSequence) }
            },
        ))
        HookLog.i(TAG, "extreme-rate label hooks installed")
    }

    private fun safely(block: () -> Unit) {
        runCatching(block).onFailure {
            if (reportedFailure.compareAndSet(false, true)) HookLog.w(TAG, "extreme-rate label update failed", it)
        }
    }
}
