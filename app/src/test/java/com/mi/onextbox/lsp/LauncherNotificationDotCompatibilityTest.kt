package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LauncherNotificationDotCompatibilityTest {
    @Test fun hiddenAndInvalidAnimationFramesDoNotDrawShadows() {
        for (scale in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFalse(LauncherDotShadowRules.shouldDraw(10, scale))
        }
        assertFalse(LauncherDotShadowRules.shouldDraw(0, 1f))
        assertTrue(LauncherDotShadowRules.shouldDraw(10, 0.5f))
        assertTrue(LauncherDotShadowRules.shouldDraw(10, 1f))
    }

    @Test fun tintAndShadowHaveSeparateOwnersAndRetainTheirSharedV5DrawSlots() {
        for ((suffix, key, slot) in listOf(Triple("Color", "ColorfulNotificationDot", 0),
            Triple("Shadow", "NotificationDotShadow", 1))) {
            val source = File("src/main/java/com/mi/onextbox/lsp/LauncherNotificationDot${suffix}Hooker.kt").readText()
            val gate = source.substringAfter("SystemUiHookActivation.installReversible(").substringBefore("private fun install(")
            assertTrue(gate.contains("setOf(LauncherFeature.$key.key), ::enabled"))
            assertTrue(gate.contains("legacyTarget"))
            assertEquals(2, source.lineSequence().count { "installFastMigrating(" in it && ", draw, $slot," in it })
        }
    }

    @Test fun tintRestoresOriginalStateInsteadOfClearingOtherFilters() {
        val source = File("src/main/java/com/mi/onextbox/lsp/LauncherNotificationDotColorHooker.kt").readText()
        assertFalse(source.contains("clearColorFilter()"))
        assertTrue(source.contains("val original = drawable.colorFilter"))
        assertTrue(source.contains("drawable.colorFilter = original"))
        assertEquals(2, Regex("param\\.onExit").findAll(source).count())
        assertTrue(source.contains("param.onExit { drawable.colorFilter = original }"))
        assertTrue(source.contains("\"mBadgeNumTextColor\", original"))
        assertTrue(source.contains("if (software !== bitmap) software.recycle()"))
    }
}
