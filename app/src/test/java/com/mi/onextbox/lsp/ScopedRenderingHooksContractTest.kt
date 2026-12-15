package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Cross-process contracts for OEM classes unavailable on the JVM. */
class ScopedRenderingHooksContractTest {
    private fun source(name: String) = File("src/main/java/com/mi/onextbox/lsp/$name.kt").readText()

    @Test fun folderBackgroundIndicatorAndTouchHaveSeparateOwners() {
        val code = source("LauncherFolderOptions")
        assertFalse(code.contains("enabledOnly"))
        assertTrue(code.contains("setOf(LauncherFeature.HideFolderBackground.key)"))
        assertTrue(code.contains("setOf(LauncherFeature.HideFolderIndicator.key)"))
        assertTrue(code.contains("enabled(LauncherFeature.HideFolderIndicator) && enabled(LauncherFeature.BlockFolderIndicatorTouch)"))
        assertTrue(code.contains("HookActivationScope.current?.own"))
        assertTrue(code.contains("HotReloadLifecycle.afterCommit"))
    }

    @Test fun keyboardCanvasAndTextHooksAreScopedToTheirControls() {
        val code = source("KeyboardAppearanceHooker")
        assertTrue(code.contains("enabled = { controls.any(::enabled) }"))
        assertTrue(code.contains("install(\"key-text\", textControls)"))
        assertTrue(code.contains("install(\"key-background\", keyControls)"))
        assertTrue(code.contains("install(\"material-key-geometry\", edgeControls)"))
    }

    @Test fun launcherExtrasAndDynamicDividersRespectTheirActivationLifetime() {
        val search = source("LauncherSearchBar")
        assertTrue(search.contains("LspConfig.getLauncherSearchBarModeXposed() != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF"))
        assertFalse(search.contains("Thread("))
        assertFalse(search.contains("DexFile("))
        assertTrue(search.contains("setter.invoke(view, scale[0], scale[1])"))
        val divider = source("CouiDividerHooker")
        assertTrue(divider.contains("activation.run { resolved.forEach(::install) }"))
        assertTrue(divider.contains("HotReloadLifecycle.registerReplay(decorationKey"))
        assertTrue(divider.contains("ModernHotReloadSession.current?.previousTargets"))
    }
}
