package com.mi.onextbox.lsp

import com.mi.onextbox.ui.common.ConfigBackup
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SettingsRefreshRateSelectionContractTest {
    @Test fun initializesOnlyOnEnableAndSynchronizesTheToggleBeforeChangingNativeMode() {
        val setter = source("LspConfig").substringAfter("fun setSettingsRefreshRateUnlocked(")
            .substringBefore("private fun syncRefreshRateUnlockMirrors(")
        assertTrue(setter.contains("if (enabled && !wasEnabled)"))
        assertTrue(setter.contains("initialization != null && isSettingsRefreshRateUnlocked(context)"))
        assertTrue(setter.indexOf("syncRefreshRateUnlockMirrors(enabled)") in 0 until setter.indexOf("executeSyncCommands("))
        assertTrue(setter.indexOf("CHOICE_KEY} \${initialization.choiceHertz}") < setter.indexOf("MODE_KEY} \$mode"))
        assertFalse(setter.contains("getGameExceedRefreshRate"))
    }

    @Test fun importingOldRefreshRateSwitchesKeepsOnlyTheVisibleSelection() {
        val visible = LspConfig.KEY_SETTINGS_UNLOCK_REFRESH_RATE
        val old = LspConfig.RETIRED_GLOBAL_EXTREME_REFRESH_KEY
        for (selection in listOf(false, true)) {
            val restored = mapOf(visible to selection, old to !selection).filterKeys(ConfigBackup::includePreference)
            assertEquals(mapOf(visible to selection), restored)
        }
        assertTrue(mapOf(old to true).filterKeys(ConfigBackup::includePreference).isEmpty())
    }

    @Test fun bootAndHotReloadUseTheMenuSwitchWithoutChangingTheNativeSelection() {
        val config = source("LspConfig")
        val boot = config.substringAfter("fun syncTogglesForBoot(").substringBefore("fun syncReadableState(")
        assertTrue(boot.contains("val settingsUnlockRefreshRate = isSettingsRefreshRateUnlocked(context)"))
        assertTrue(boot.contains("syncRefreshRateUnlockMirrors(settingsUnlockRefreshRate)"))
        assertFalse(boot.contains("SettingsRefreshRateSelectionRules.initializeOnEnable"))
        val hook = source("SettingsGlobalExtremeRefreshRateHooker")
        assertTrue(hook.contains("TOGGLE_KEY = LspConfig.SETTINGS_KEY_SETTINGS_UNLOCK_REFRESH_RATE"))
        assertTrue(hook.contains("Settings.Global.getUriFor(TOGGLE_KEY)"))
        assertTrue(hook.contains("Settings.Global.getInt(resolver, TOGGLE_KEY, 0)"))
    }

    @Test fun legacyReadingIsBlockedBeforeOemCanWrite144AndOtherModesUseOriginalLogic() {
        val hook = source("SettingsRefreshRateSelectionHooker")
            .substringAfter("prefix + \"default-high\"").substringBefore("prefix + \"persisted-choice\"")
        assertTrue(hook.contains("override fun beforeHookedMethod"))
        assertTrue(hook.contains("LspConfig.isSettingsRefreshRateUnlockedXposed(), requestedMode"))
        assertTrue(hook.contains("param.result = SettingsRefreshRateSelectionRules.DEFAULT_HIGH_MODE"))
    }

    @Test fun readsPersistedChoiceWithoutWritingOverManualSelections() {
        val hook = source("SettingsRefreshRateSelectionHooker")
        assertTrue(hook.contains("if (!LspConfig.isSettingsRefreshRateUnlockedXposed()) return"))
        assertTrue(hook.contains("Settings.Secure.getInt("))
        assertTrue(hook.contains("if (stored > 0) param.result = stored"))
        assertFalse(hook.contains("Settings.Secure.put"))
        assertFalse(hook.contains("setChoiceModeRate"))
        assertTrue(hook.contains("ModernHookRegistry.unhookPrefix(prefix)"))
    }

    private fun source(name: String): String = listOf(
        File("src/main/java/com/mi/onextbox/lsp/$name.kt"),
        File("app/src/main/java/com/mi/onextbox/lsp/$name.kt"),
    ).first { it.isFile }.readText().replace("\r\n", "\n")
}
