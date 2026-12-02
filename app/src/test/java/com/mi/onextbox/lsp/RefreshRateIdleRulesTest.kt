package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshRateIdleRulesTest {
    @Test fun onlyThe165PickIsLoweredWhileIdle() {
        assertEquals(RefreshRateIdleRules.RATE_120_ID, RefreshRateIdleRules.pick(RefreshRateIdleRules.RATE_165_ID, idle = true))
        assertEquals(RefreshRateIdleRules.RATE_165_ID, RefreshRateIdleRules.pick(RefreshRateIdleRules.RATE_165_ID, idle = false))
        assertEquals(2, RefreshRateIdleRules.pick(2, idle = true))   // 60 Hz video stays
        assertEquals(4, RefreshRateIdleRules.pick(4, idle = true))   // 144 Hz stays
        assertEquals(0, RefreshRateIdleRules.pick(0, idle = true))
    }

    @Test fun touchCancelsIdleAndOnlyChangesAreReported() {
        val state = RefreshRateIdleRules.State()
        assertFalse(state.touch())            // already active
        assertFalse(state.expire())           // finger still down
        state.release()
        assertTrue(state.expire())            // countdown finished
        assertTrue(state.idle)
        assertFalse(state.expire())           // no repeated update
        assertTrue(state.touch())             // back to 165 Hz
        assertFalse(state.idle)
        state.release()
        assertTrue(state.expire())
        assertTrue(state.reset())             // feature turned off while idle
        assertFalse(state.idle)
        assertFalse(state.reset())
    }
}
