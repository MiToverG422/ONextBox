package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class DeviceSpaceInflationColorsTest {
    private val name = "status_qs_device_charging_image_color"

    @Test fun onlyUsesTheNativeColorOncePerCreation() {
        val first = DeviceSpaceInflationColors()
        assertEquals(0xff8a2bdau.toInt(), first.resolve(name, 1f) { 0xff8a2bdau.toInt() })
        assertEquals(0xff8a2bdau.toInt(), first.resolve(name, 1f) { error("color was requested twice") })
        assertEquals(1, first.reuses)
        val afterThemeChange = DeviceSpaceInflationColors()
        assertEquals(0xffddbb44u.toInt(), afterThemeChange.resolve(name, 1f) { 0xffddbb44u.toInt() })
    }

    @Test fun passesThroughDifferentNamesAlphaFailuresAndUnrecognizedValues() {
        val colors = DeviceSpaceInflationColors()
        val otherName = "status_qs_device_charging_image_color_under"
        assertNull(colors.resolve(name, 1f) { null })
        assertThrows(IllegalStateException::class.java) { colors.resolve(name, 1f) { error("missing resource") } }
        assertEquals(1, colors.resolve(name, 1f) { 1 })
        assertEquals(2, colors.resolve(otherName, 1f) { 2 })
        assertEquals(3, colors.resolve(name, .5f) { 3 })
        assertEquals(4, colors.resolve(name, .5f) { 4 })
        assertEquals("native", colors.resolve("vendor_private_color", 1f) { "native" })
        assertEquals(5, colors.resolve("vendor_private_color", 1f) { 5 })
        assertEquals(0, colors.reuses)
    }

    @Test fun consecutiveRowsAndNestedCreationHaveSeparatePalettesEvenAfterFailure() {
        val local = ThreadLocal<DeviceSpaceInflationColors>()
        local.withDeviceSpaceColors { first ->
            assertSame(first, local.get())
            first.resolve(name, 1f) { 1 }
            assertThrows(IllegalStateException::class.java) {
                local.withDeviceSpaceColors { nested ->
                    assertSame(nested, local.get())
                    assertEquals(2, nested.resolve(name, 1f) { 2 })
                    error("row creation failed")
                }
            }
            assertSame(first, local.get())
            assertEquals(1, first.resolve(name, 1f) { error("discarded outer palette") })
        }
        assertNull(local.get())
        local.withDeviceSpaceColors { assertEquals(3, it.resolve(name, 1f) { 3 }) }
        assertNull(local.get())
    }
}
