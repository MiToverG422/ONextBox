package com.mi.onextbox.lsp

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshRateDefaultRulesTest {
    @Test fun rateIdsMatchTheOemTable() {
        assertEquals(3, RefreshRateDefaultRules.rateId(120))
        assertEquals(4, RefreshRateDefaultRules.rateId(144))
        assertEquals(7, RefreshRateDefaultRules.rateId(165))
        assertEquals(0, RefreshRateDefaultRules.rateId(90))
        RefreshRateDefaultRules.CHOICES_HZ.forEach {
            assertEquals(it, RefreshRateDefaultRules.hzOf(RefreshRateDefaultRules.rateId(it)))
        }
    }

    @Test fun replacesOnlyWhenNothingMoreSpecificApplies() {
        fun r(hz: Int = 144, user: Int = 0, original: Int = 0, low: Boolean = false, appLow: Int = 0) =
            RefreshRateDefaultRules.replacement(hz, user, original, low, appLow)
        assertEquals(4, r())                          // no OEM data
        assertEquals(4, r(original = 3))              // OEM default 120 Hz
        assertEquals(7, r(hz = 165, original = 7))
        assertNull(r(hz = 0))                         // feature off
        assertNull(r(user = 3))                       // user's per-app choice wins
        assertNull(r(original = 2))                   // OEM 60 Hz app stays
        assertNull(r(original = 1))                   // OEM 90 Hz app stays
        assertNull(r(low = true))
        assertNull(r(appLow = 2))
    }

    @Suppress("DEPRECATION")
    @Test fun gamesVideosAndSystemSurfacesKeepTheOemPolicy() {
        assertTrue(RefreshRateDefaultRules.excludedApp(ApplicationInfo.CATEGORY_GAME, 0))
        assertTrue(RefreshRateDefaultRules.excludedApp(ApplicationInfo.CATEGORY_VIDEO, 0))
        assertTrue(RefreshRateDefaultRules.excludedApp(ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_IS_GAME))
        assertFalse(RefreshRateDefaultRules.excludedApp(ApplicationInfo.CATEGORY_SOCIAL, 0))
        assertTrue(RefreshRateDefaultRules.excludedPackage("com.google.android.youtube"))
        assertTrue(RefreshRateDefaultRules.excludedPackage("com.android.systemui"))
        assertFalse(RefreshRateDefaultRules.excludedPackage("com.android.chrome"))
    }

    @Test fun settingsAcceptOnlyOfferedRates() {
        assertEquals(144, RefreshRateDefaultSettings.normalize(144))
        assertEquals(0, RefreshRateDefaultSettings.normalize(90))
    }
}
