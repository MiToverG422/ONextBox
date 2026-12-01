package com.mi.onextbox.lsp

/**
 * 165 Hz idle downshift. On this panel the 165 Hz mode's LTPO floor is 33 Hz, while the 120 Hz mode can
 * reach 1 Hz. So after the screen has not been touched for a while, the 165 Hz pick is swapped for the
 * 120 Hz one and LTPO can go down to 1 Hz; touching the screen restores 165 Hz.
 *
 * OEM rate ids (OplusRefreshRateUtils.getRefreshRateIdByRate): 3 = 120 Hz, 7 = 165 Hz.
 */
internal object RefreshRateIdleRules {
    const val RATE_165_ID = 7
    const val RATE_120_ID = 3
    const val IDLE_DELAY_MS = 2_000L

    /** Only the 165 Hz pick is lowered; every other OEM decision (60 Hz video, thermal, etc.) passes through. */
    fun pick(original: Int, idle: Boolean): Int = if (idle && original == RATE_165_ID) RATE_120_ID else original

    /** Touch state; each method returns true when the idle state changed and the policy must re-pick. */
    class State {
        @Volatile var idle = false
            private set
        @Volatile var touching = false
            private set

        fun touch(): Boolean {
            touching = true
            if (!idle) return false
            idle = false
            return true
        }

        fun release() {
            touching = false
        }

        fun expire(): Boolean {
            if (touching || idle) return false
            idle = true
            return true
        }

        fun reset(): Boolean {
            touching = false
            if (!idle) return false
            idle = false
            return true
        }
    }
}
