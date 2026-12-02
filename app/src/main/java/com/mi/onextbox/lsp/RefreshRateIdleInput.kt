package com.mi.onextbox.lsp

/** One registration's state. A dispatcher can still deliver a snapshot after it is unregistered. */
internal class RefreshRateIdleInput(
    private val arm: (Runnable) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val update: () -> Unit,
) {
    private val state = RefreshRateIdleRules.State()
    @Volatile private var active = false
    private var expiry: Runnable? = null

    private fun schedule() {
        val task = object : Runnable {
            override fun run() {
                synchronized(this@RefreshRateIdleInput) {
                    if (expiry !== this) return
                    expiry = null
                    if (state.expire()) update()
                }
            }
        }
        expiry?.let(cancel)
        expiry = task
        arm(task)
    }

    private fun cancelExpiry() {
        expiry?.let(cancel)
        expiry = null
    }

    @Synchronized fun start() {
        if (active) return
        active = true
        schedule()
    }

    @Synchronized fun stop() {
        active = false
        cancelExpiry()
        state.reset()
    }

    fun pick(original: Int): Int = RefreshRateIdleRules.pick(original, active && state.idle)

    @Synchronized fun touch() {
        // A stream of MOVE events from the same touch does not need to scan the handler queue.
        if (!active || state.touching) return
        cancelExpiry()
        if (state.touch()) update()
    }

    @Synchronized fun release() {
        if (!active) return
        state.release()
        schedule()
    }
}
