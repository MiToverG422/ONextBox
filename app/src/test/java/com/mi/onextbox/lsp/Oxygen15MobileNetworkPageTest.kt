package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Oxygen15MobileNetworkPageTest {
    private class Page(val controller: Oxygen15MobileNetworkPage) {
        var attached = true
        val decisions = mutableListOf<Pair<Boolean, Boolean>>()
        fun getPreferenceScreen(): Any? = if (attached) this else null

        @Suppress("UNUSED_PARAMETER")
        fun update(type: Int, visible: Boolean, uninstalled: Boolean) {
            // A reflective OEM call runs through the same hook again.
            decisions += controller.trackRoaming(this, visible, uninstalled, hide = false) to uninstalled
        }
    }

    @Test fun togglesReplayTheLatestOemDecisionEvenAfterRepeatedHiding() {
        val controller = Oxygen15MobileNetworkPage()
        controller.setRoamingUpdate(Page::class.java.getDeclaredMethod("update",
            Integer.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE))
        val host = Page(controller)
        assertFalse(controller.trackRoaming(host, visible = true, uninstalled = false, hide = true))
        controller.refreshRoaming(true)
        controller.refreshRoaming(true)
        controller.refreshRoaming(false)
        assertEquals(listOf(false to false, false to false, true to false), host.decisions)

        // The SIM configuration changed while the module was hiding the entry.
        assertFalse(controller.trackRoaming(host, visible = false, uninstalled = true, hide = true))
        controller.refreshRoaming(false)
        assertEquals(false to true, host.decisions.last())
        host.attached = false
        assertTrue(controller.trackRoaming(host, visible = true, uninstalled = false, hide = false))
        controller.refreshRoaming(false)
        assertEquals(4, host.decisions.size)
    }
}
