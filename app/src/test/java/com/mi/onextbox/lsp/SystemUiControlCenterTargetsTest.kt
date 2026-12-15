package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiControlCenterTargetsTest {
    private val menu = SystemUiControlCenterHooks.Group.Menu
    private val entrance = SystemUiControlCenterHooks.Group.Entrance
    private val carrier = SystemUiControlCenterHooks.Group.Carrier

    @Test fun legacyPopupAndControllerHandlesBelongOnlyToTheMenuGroup() {
        SystemUiControlCenterHooks.popups.forEach { owner ->
            listOf("<init>", "initList", "initList\$1", "show", "showAtLocation").forEach { method ->
                assertTrue(menu.owns(owner, method, method == "<init>"))
                assertFalse(entrance.owns(owner, method, method == "<init>"))
                assertFalse(carrier.owns(owner, method, method == "<init>"))
            }
            assertFalse(menu.owns(owner, "dismiss"))
        }
        assertTrue(menu.owns(SystemUiControlCenterHooks.CONTROLLER, "showEdit"))
        assertTrue(menu.owns(SystemUiControlCenterHooks.CONTROLLER, "showPopupWindow"))
        assertFalse(menu.owns(SystemUiControlCenterHooks.CONTROLLER, "<init>", true))
        assertFalse(menu.owns(SystemUiControlCenterHooks.CONTROLLER, "showOther"))
    }

    private class SplitPanel {
        val settingsButton = Any()
        val settingsButtonIcon = Any()
        val settingsButtonRemote = Any()
        val editBtn = Any()
        val multiUserBtn = Any()
    }

    private class CombinedPanel {
        val mMore = Any()
        val mSettingsButton = Any()
        val mMultiUserSwitch = Any()
    }

    @Test fun splitPanelUsesTheSeparateSettingsTargetAndSuffixedEditAction() {
        val controller = SystemUiControlCenterHooks.CONTROLLER
        assertTrue(menu.owns(controller, "showEdit\$1"))
        assertTrue(SystemUiControlCenterHooks.editAction("showEdit\$1"))
        assertFalse(menu.owns(controller, "showEdit\$default"))
        assertTrue(entrance.owns(SystemUiControlCenterHooks.ENTRANCE, "refreshItemViewBackground\$1"))
        val buttons = entrance.bindings(SplitPanel::class.java).mapKeys { it.key.name }
        assertEquals(setOf("settingsButton", "settingsButtonIcon", "settingsButtonRemote"),
            buttons.filterValues { it == SystemUiControlCenterHooks.Button.Settings }.keys)
        assertEquals(SystemUiControlCenterHooks.Button.Edit, buttons["editBtn"])
        assertFalse("multiUserBtn" in buttons)
    }

    @Test fun combinedFooterUsesItsOwnButtonsAndSkipsPerFrameExpansion() {
        val footer = SystemUiControlCenterHooks.Group.Footer
        val owner = SystemUiControlCenterHooks.FOOTER
        listOf("onFinishInflate", "updateUi", "updateResources\$11").forEach { method ->
            assertTrue(footer.owns(owner, method))
            assertFalse(entrance.owns(owner, method))
        }
        assertFalse(footer.owns(owner, "setExpansion"))
        assertFalse(footer.owns(owner, "updateExpand"))
        assertFalse(footer.owns("android.view.View", "onFinishInflate"))
        assertEquals(setOf("systemui_hide_qs_more", "systemui_hide_qs_settings"), footer.keys)
        assertEquals(
            mapOf("mSettingsButton" to SystemUiControlCenterHooks.Button.Settings,
                "mMore" to SystemUiControlCenterHooks.Button.More),
            footer.bindings(CombinedPanel::class.java).mapKeys { it.key.name },
        )
    }

    @Test fun similarlyNamedMethodsOutsideTheNativeOwnersAreNotAdopted() {
        listOf(menu, entrance, carrier).forEach {
            assertFalse(it.owns("android.view.View", "onAttachedToWindow"))
            assertFalse(it.owns("other.MoreButtonPopupWindow", "show"))
        }
        assertTrue(entrance.owns(SystemUiControlCenterHooks.ENTRANCE, "updateItems"))
        assertTrue(entrance.owns(SystemUiControlCenterHooks.ENTRANCE, "onViewAttached"))
        assertFalse(entrance.owns(SystemUiControlCenterHooks.ENTRANCE, "onViewDetached"))
        assertTrue(carrier.owns(SystemUiControlCenterHooks.CARRIER_VIEW, "updateTextSize\$1"))
        assertFalse(carrier.owns(SystemUiControlCenterHooks.CARRIER_VIEW, "setText"))
    }

    private class Target(var value: ControlCenterVisibility.Value)
    private fun state() = ControlCenterVisibility<Target>({ it.value }, { target, value -> target.value = value })

    @Test fun disablingRestoresEachControlsNativeVisibilityAndAlpha() {
        val state = state()
        val shown = Target(ControlCenterVisibility.Value(0, .6f))
        val alreadyGone = Target(ControlCenterVisibility.Value(8, 1f))
        state.update(shown, true)
        state.update(alreadyGone, true)
        assertEquals(ControlCenterVisibility.Value(8, 0f), shown.value)
        state.restoreAll()
        assertEquals(ControlCenterVisibility.Value(0, .6f), shown.value)
        assertEquals(ControlCenterVisibility.Value(8, 1f), alreadyGone.value)
    }

    @Test fun repeatedNativeCallbacksDoNotReplaceTheOriginalWithOurHiddenValues() {
        val state = state()
        val target = Target(ControlCenterVisibility.Value(4, .4f))
        repeat(4) { state.update(target, true) }
        state.update(target, false)
        assertEquals(ControlCenterVisibility.Value(4, .4f), target.value)
    }

    @Test fun nativeUpdatesWhileHiddenBecomeTheRestorationValues() {
        val state = state()
        val target = Target(ControlCenterVisibility.Value(0, 1f))
        state.update(target, true)
        target.value = ControlCenterVisibility.Value(4, .5f)
        state.update(target, true)
        state.update(target, false)
        assertEquals(ControlCenterVisibility.Value(4, .5f), target.value)
    }

    @Test fun disablingOneOptionDoesNotRestoreAnotherStillHiddenOption() {
        val state = state()
        val edit = Target(ControlCenterVisibility.Value(0, 1f))
        val settings = Target(ControlCenterVisibility.Value(0, 1f))
        state.update(edit, true)
        state.update(settings, true)
        state.update(edit, false)
        assertEquals(ControlCenterVisibility.Value(0, 1f), edit.value)
        assertEquals(ControlCenterVisibility.Value(8, 0f), settings.value)
        state.restoreAll()
        assertEquals(ControlCenterVisibility.Value(0, 1f), settings.value)
    }

    @Test fun restorationDoesNotOverwriteANewerHostWriteAndCanBeEnabledAgain() {
        val state = state()
        val target = Target(ControlCenterVisibility.Value(0, 1f))
        state.update(target, true)
        target.value = ControlCenterVisibility.Value(4, .3f)
        state.restoreAll()
        assertEquals(ControlCenterVisibility.Value(4, .3f), target.value)
        state.update(target, true)
        state.restoreAll()
        assertEquals(ControlCenterVisibility.Value(4, .3f), target.value)
    }
}
