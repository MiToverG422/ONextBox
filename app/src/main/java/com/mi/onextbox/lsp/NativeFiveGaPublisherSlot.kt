package com.mi.onextbox.lsp

/** The phone session owns its endpoint. Later callbacks can release only the endpoint they used. */
internal class NativeFiveGaPublisherSlot<T : Any>(private val invalidate: (T) -> Unit) {
    private var source: String? = null
    private var endpoint: T? = null

    @Synchronized
    fun acquire(owner: String, enabled: () -> Boolean, create: () -> T): T? {
        if (!enabled()) return null
        // A present source with no endpoint means this session failed. Its next activation can retry.
        if (source != null) return endpoint.takeIf { source == owner }
        return create().also {
            source = owner
            endpoint = it
        }
    }

    @Synchronized
    fun pause(owner: String): T? {
        if (source != owner) return null
        source = null
        return detach()
    }

    @Synchronized
    fun failed(owner: String, expected: T): T? =
        if (source == owner && endpoint === expected) detach() else null

    private fun detach(): T? = endpoint?.also {
        invalidate(it)
        endpoint = null
    }
}
