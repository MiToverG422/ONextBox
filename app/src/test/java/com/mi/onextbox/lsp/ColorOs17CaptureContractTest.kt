package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ColorOs17CaptureContractTest {
    @Test fun screenshotKeepsAuditedTargetsAndScopedCapturePolicy() {
        val capture = source("AodScreenshotHooker.kt")
        assertTrue(capture.contains("com.oplus.screenshot.screenshot.task.TaskCapture"))
        assertTrue(capture.contains("scope.withValue(active) { chain.proceed() }"))
        assertTrue(capture.contains("KeyguardCaptureRules.allowAodScreenshot("))
        val floating = source("HideScreenshotFloatingHooker.kt")
        assertTrue(floating.contains("\"com.oplus.screenshot.common.util.WindowExcludeUtils\", \"f\", \"k6.e\", \"n\""))
        assertTrue(floating.contains("merged.none { it === layer }"))
    }

    private fun source(name: String): String = listOf(File("src/main/java/com/mi/onextbox/lsp/$name"),
        File("app/src/main/java/com/mi/onextbox/lsp/$name")).first { it.isFile }.readText()
}
