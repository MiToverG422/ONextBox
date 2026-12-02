package com.mi.onextbox.notipanel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PanelNotificationBindingTest {
    private val unbound = mutableListOf<Any>()
    private val cleared = mutableListOf<Any>()
    private var reads = 0
    private val binding = PanelNotificationBinding<Any>(
        refresh = { reads++ }, clear = { cleared += it }, unbind = { unbound += it },
    )

    @Test fun stoppingAnInFlightBindWaitsForTheActualConnectionBeforeUnbinding() {
        val late = Any()
        binding.stop()
        assertEquals(emptyList<Any>(), unbound)
        binding.connected(late, panelActive = false)
        binding.disconnected(late)
        assertEquals(listOf(late), unbound)
        assertEquals(0, reads)
        assertNull(binding.current)
    }

    @Test fun reopeningBeforeAPendingConnectionArrivesUsesItOnce() {
        val inFlight = Any()
        binding.stop()
        binding.connected(inFlight, panelActive = true)
        assertSame(inFlight, binding.current)
        assertEquals(1, reads)
        assertEquals(emptyList<Any>(), unbound)
    }

    @Test fun delayedDisconnectCannotClearAReplacementAfterQuickReopen() {
        val first = Any()
        val next = Any()
        binding.connected(first, panelActive = true)
        binding.stop()
        binding.stop()
        assertEquals(listOf(first), unbound)
        binding.connected(next, panelActive = true)
        binding.disconnected(first)
        assertSame(next, binding.current)
        assertEquals(listOf(first), cleared)
        assertEquals(2, reads)
    }
}
