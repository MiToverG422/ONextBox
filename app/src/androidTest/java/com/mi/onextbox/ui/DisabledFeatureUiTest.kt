package com.mi.onextbox.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mi.onextbox.ui.settings.SettingsToggleRow
import com.mi.onextbox.ui.settings.SettingsCardRow
import com.mi.onextbox.ui.settings.SettingsGroup
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisabledFeatureUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun disabledEntryIgnoresTouches() {
        var opens = 0
        compose.setContent {
            COUITheme {
                SettingsGroup {
                    SettingsCardRow(title = "Unavailable entry", summary = "", showArrow = true,
                        enabled = false, onClick = { opens++ })
                }
            }
        }
        compose.onNodeWithText("Unavailable entry").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, opens) }
    }

    @Test fun disabledControlsAreOffAndIgnoreTouches() {
        var changes = 0
        compose.setContent {
            COUITheme {
                SettingsGroup {
                    SettingsToggleRow(title = "Unavailable switch", summary = "", enabled = false,
                        checked = false, onCheckedChange = { changes++ })
                }
            }
        }
        val switches = compose.onAllNodes(isToggleable())
        val nodes = switches.fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach {
            assertTrue(SemanticsProperties.Disabled in it.config)
            assertEquals(ToggleableState.Off, it.config[SemanticsProperties.ToggleableState])
        }
        switches.onFirst().assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, changes) }
    }
}
