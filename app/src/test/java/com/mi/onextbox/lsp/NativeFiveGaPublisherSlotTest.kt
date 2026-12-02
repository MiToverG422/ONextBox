package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class NativeFiveGaPublisherSlotTest {
    private class Endpoint { var invalid = false }
    private val slot = NativeFiveGaPublisherSlot<Endpoint> { it.invalid = true }

    @Test fun coldDisabledDoesNotAllocateAnEndpoint() {
        assertNull(slot.acquire("off", { false }) { error("unexpected endpoint allocation") })
        assertNull(slot.pause("off"))
    }

    @Test fun rapidOffOnInvalidatesQueuedUpdatesAndStaleCleanupCannotCloseTheNewSession() {
        val old = slot.acquire("old", { true }, ::Endpoint)!!
        assertSame(old, slot.acquire("old", { true }, ::Endpoint))
        assertNull(slot.acquire("other", { true }, ::Endpoint))
        assertSame(old, slot.pause("old"))
        assertTrue(old.invalid)
        val next = slot.acquire("other", { true }, ::Endpoint)!!
        assertNull(slot.failed("old", old))
        assertNull(slot.pause("old"))
        assertFalse(next.invalid)
    }

    @Test fun failedPublicationCanResumeAfterPauseEvenWithTheSameSource() {
        val old = slot.acquire("phone", { true }, ::Endpoint)!!
        assertSame(old, slot.failed("phone", old))
        assertTrue(old.invalid)
        assertNull(slot.acquire("phone", { true }, ::Endpoint))
        slot.pause("phone")
        val next = slot.acquire("phone", { true }, ::Endpoint)!!
        assertNull(slot.failed("phone", old))
        assertFalse(next.invalid)
        assertSame(next, slot.pause("phone"))
    }
}
