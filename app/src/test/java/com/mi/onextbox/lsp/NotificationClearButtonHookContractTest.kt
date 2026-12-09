package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationClearButtonHookContractTest {
    @Test fun liveSizingRefreshesWhenTheShadeIsOpenedAgain() {
        val text = source("lsp/NotificationClearButtonHooker.kt")
        assertTrue(text.contains("SystemCustomizationSettings.Feature.NotificationClearSize"))
        assertTrue(text.contains("\"onHeightUpdated\""))
        assertTrue(text.contains("\"updateVisibility\""))
    }

    @Test fun onlyClearButtonDimensionsChangeAndAllNativeBehaviorIsPreserved() {
        val text = source("lsp/NotificationClearButtonHooker.kt")
        assertTrue(text.contains("com.oplus.systemui.notification.clearall.ClearAllController"))
        assertTrue(text.contains("com.oplus.systemui.notification.clearall.OplusClearAllButton"))
        assertTrue(text.contains("params.width = desired"))
        assertTrue(text.contains("params.height = desiredHeight"))
        for (mutation in listOf("bottomMargin =", "setBackground",
            "setOnClickListener", "setOnTouchListener", "setOutlineProvider", "setVisibility", "putInt(", "setInt(")) {
            assertTrue("Unexpected mutation: $mutation", !text.contains(mutation))
        }
    }

    @Test fun nativeLayoutUpdatesCoverConfigurationAndMarginChanges() {
        val text = source("lsp/NotificationClearButtonHooker.kt")
        assertTrue(text.contains("getDeclaredMethod(\"updateLayoutParams\", String::class.java)"))
        assertTrue(text.contains("getDeclaredMethod(\"updateLayoutParams\", Int::class.javaPrimitiveType)"))
        assertTrue(text.contains("ModernHookRuntime.requireModule().deoptimize(it)"))
        assertTrue(text.contains("\"updateResource\", \"onConfigChanged\", \"bindViews\""))
        assertTrue(text.contains("\"updateClearAllButtonLayoutParams\""))
    }

    @Test fun hotReloadRestoresStockBeforePassingViewsToTheNextGeneration() {
        val text = source("lsp/NotificationClearButtonHooker.kt")
        assertTrue(text.contains("WeakHashMap<View, IntArray>()"))
        assertTrue(text.contains("capture = { arrayOf(targets, native.snapshot()) }"))
        assertTrue(text.contains("boundController(loader, button.declaringClass, button.type)?.let(::refresh)"))
        assertTrue(text.contains("late || HotReloadLifecycle.isStaging"))
        assertTrue(text.contains("detach = { native.stop() }"))
        assertTrue(text.contains("native.publications.install()"))
        assertTrue(text.contains("SystemCustomizationSettings.clearPercent.key"))
        assertTrue(text.contains("native.restoreSnapshot((state as? Array<*>)?.get(1))"))
        assertTrue(text.contains("HotReloadLifecycle.afterCommit(native::start)"))
        assertTrue(text.contains("resumeAfterRejection = native::start"))
        assertTrue(text.contains("NotificationClearButtonRules.restoreWidth"))
    }

    @Test fun preferenceIsDefaultOffResetSyncedAndOnlyInSystemUi() {
        val config = source("lsp/LspConfig.kt")
        assertTrue(config.contains("LspPreferenceStore.readBoolean(context, KEY_ROUND_NOTIFICATION_CLEAR_BUTTON, false)"))
        assertTrue(config.contains("setRoundNotificationClearButtonEnabled(context, false)"))
        assertTrue(config.contains("value = if (isRoundNotificationClearButtonEnabled(context)) \"1\" else \"0\""))
        assertSystemUiColorOs17Registration("NotificationClearButtonHooker")
        assertTrue(source("ui/screens/SystemUiFeaturesPage.kt").contains("NotificationClearButtonSettingsRow()"))
    }

    private fun source(path: String): String = listOf(File("src/main/java/com/mi/onextbox/$path"),
        File("app/src/main/java/com/mi/onextbox/$path")).first { it.isFile }.readText()
}
