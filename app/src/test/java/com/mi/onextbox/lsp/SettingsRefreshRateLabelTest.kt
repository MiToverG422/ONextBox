package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRefreshRateLabelTest {
    @Test fun onlyTheOemExtremePrefixIsRenamed() {
        assertEquals("Max 165Hz", SettingsRefreshRateLabel.relabel("OP FPS Max 165Hz").toString())
        assertEquals("Max 165 Hz", SettingsRefreshRateLabel.relabel("OP FPS Max 165 Hz").toString())
        assertEquals("120Hz", SettingsRefreshRateLabel.relabel("120Hz").toString())
        assertEquals("90 Hz", SettingsRefreshRateLabel.relabel("90 Hz").toString())
        assertEquals(null, SettingsRefreshRateLabel.relabel(null))
    }
}
