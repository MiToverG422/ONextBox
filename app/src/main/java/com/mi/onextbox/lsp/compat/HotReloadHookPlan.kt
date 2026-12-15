package com.mi.onextbox.lsp.compat

internal data class HotReloadHookKey<T>(val target: T, val id: String)

/**
 * IDs are scoped to an executable by API 102; repeated hooks retain separate ordered slots.
 * Changing the meaning/order of slots requires a reload protocol bump in OosLspModuleEntry.
 */
internal class HotReloadHookIds<T> {
    private val counts = HashMap<T, Int>()

    fun next(target: T): String = idForSlot(nextSlot(target))

    @Synchronized
    fun nextSlot(target: T): Int {
        val slot = counts[target] ?: 0
        counts[target] = slot + 1
        return slot
    }

    companion object {
        private const val PREFIX = "onextbox.reload.v1:"
        fun idForSlot(slot: Int): String = "$PREFIX$slot"
        fun isSlot(id: String): Boolean {
            val index = id.removePrefix(PREFIX).toIntOrNull() ?: return false
            return index >= 0 && id == idForSlot(index)
        }
    }
}

/** Missing hooks (including silently skipped OEM signatures) must not replace a working generation. */
internal fun <T> preservesHookCoverage(
    oldTargets: List<HotReloadHookKey<T>>,
    newTargets: List<HotReloadHookKey<T>>,
): Boolean = oldTargets.distinct().size == oldTargets.size &&
    newTargets.distinct().size == newTargets.size && newTargets.containsAll(oldTargets)
