package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Installation guards for hooks whose OEM targets cannot be loaded on the JVM. */
class LauncherRecentInteractionHookContractTest {
    @Test fun disabledFeaturesReturnBeforeResolvingLauncherOrRegisteringHooks() {
        val entry = source().substringAfter("fun hook(loader: ClassLoader)")
            .substringBefore("fun hookAutoFocus")
        val guard = entry.indexOf("enabled = { enabled(focus) || enabled(details) }")
        assertTrue("Both disabled features must skip the bootstrap", guard >= 0)
        assertTrue(guard < entry.indexOf("val application ="))
        assertTrue(guard < entry.indexOf("ModernReflect.findClass("))
        assertTrue(guard < entry.indexOf("HotReloadLifecycle.registerReplay("))
    }

    @Test fun enablingAppDetailsAloneDoesNotInstallOrDeoptimizeAutoFocus() {
        val focus = source().substringAfter("\"launcher:recent-focus\"").substringBefore("hookAutoFocus(loader)")
        assertTrue(focus.contains("setOf(focus.key)"))
        assertTrue(focus.contains("enabled = { enabled(focus) }"))
        val bootstrap = source().substringBefore("fun hookAutoFocus")
        assertTrue("Deoptimization must remain inside the guarded auto-focus installer",
            !bootstrap.contains("deoptimize("))
    }

    @Test fun enablingAutoFocusAloneDoesNotInstallTouchHooksAndReloadRetainsTheSameGuards() {
        val details = source().substringAfter("\"launcher:recent-long-press\"").substringBefore("hookAppDetails(loader)")
        assertTrue(details.contains("setOf(details.key)"))
        assertTrue(details.contains("enabled = { enabled(details) }"))
        assertTrue(details.contains("canDeactivate = { pressIdle() }"))
        assertTrue(source().contains("scope.run { installReadyHooks() }"))
        assertTrue(source().contains("if (saved == true) installReadyHooks()"))
        assertTrue(source().contains("if (installed || HotReloadLifecycle.isRetiring) return"))
    }

    private fun source(): String = listOf(
        File("src/main/java/com/mi/onextbox/lsp/LauncherRecentInteractionHooker.kt"),
        File("app/src/main/java/com/mi/onextbox/lsp/LauncherRecentInteractionHooker.kt"),
    ).first { it.isFile }.readText().replace("\r\n", "\n")
}
