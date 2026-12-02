package com.mi.onextbox.notipanel

/** Called on the main thread by the panel and the framework listener callbacks. */
internal class PanelNotificationBinding<T : Any>(
    private val refresh: () -> Unit,
    private val clear: (T) -> Unit,
    private val unbind: (T) -> Unit,
) {
    var current: T? = null
        private set

    fun connected(listener: T, panelActive: Boolean) {
        if (!panelActive) {
            unbind(listener)
            return
        }
        current = listener
        refresh()
    }

    fun disconnected(listener: T) {
        if (current !== listener) return
        current = null
        clear(listener)
    }

    fun stop() {
        // Snoozing a pending component can leave its late connection registered on ColorOS.
        // If no listener has connected, connected() will unbind it once it has a token.
        val listener = current ?: return
        disconnected(listener)
        unbind(listener)
    }
}
