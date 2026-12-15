package com.mi.onextbox.lsp.compat

import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.lsp.frameworkPreferenceValues
import org.junit.Assert.*
import org.junit.Test

class AdaptationRuntimePolicyTest {
    private val current = SystemAdaptationVersion.ColorOs17
    private val unsupported = SystemAdaptationVersion.Unsupported

    @Test fun onlyTargetSystemsMayInstallOrReactivateHooks() {
        assertTrue(AdaptationRuntimePolicy.allowsSystemServer(current))
        assertFalse(AdaptationRuntimePolicy.allowsSystemServer(unsupported))
        assertFalse(AdaptationRuntimePolicy.allowsHook(unsupported, unsupported))
        assertFalse(AdaptationRuntimePolicy.allowsPackage(unsupported, "com.android.systemui"))
        assertFalse(AdaptationRuntimePolicy.allowsFeatureValue(unsupported, "launcher_free_folder"))
        val gate = AdaptationProfileGate { unsupported }
        assertFalse(gate.isActive(gate.bind()))
        assertFalse(gate.isBoundProfileActive())
    }

    @Test fun oldBackupDoesNotReactivateRetiredFeatures() {
        val old = setOf("native_notification_bubbles", "extreme_refresh_165_enabled",
            "assistant_gesture_circle_enabled", "settings_oneplus_direct_account", "ota_vpn_system_files",
            "mobile_network_hide_smart_cloud_acceleration")
        val shared = setOf("assistant_gesture_circle_c17_enabled", "recent_task_radius_dp",
            "launcher_custom_folder_layout", "launcher_widgets_in_icon_menu", "systemui_network_speed_hide_low_speed",
            "statusbar_custom_margins_enabled", "statusbar_custom_vertical_margins_enabled")
        val result = frameworkPreferenceValues((old + shared).associateWith { true }, true)
        for (key in old) {
            assertFalse(key, AdaptationRuntimePolicy.allowsFeatureBoolean(current, key))
            assertFalse(key, result.containsKey(key))
        }
        for (key in shared) {
            assertTrue(key, AdaptationRuntimePolicy.allowsFeatureValue(current, key))
            assertEquals(true, result[key])
        }
    }

    @Test fun sharedC17RegionalTargetsSurviveScopePruning() {
        for (target in listOf("com.oplus.stdsp", "com.google.android.euicc", "com.oplus.themestore",
            "com.android.packageinstaller", "com.oplus.sau", "com.oplus.notificationmanager")) {
            assertTrue(target, AdaptationRuntimePolicy.allowsPackage(current, target))
        }
        for (target in AdaptationRuntimePolicy.retiredPackages) {
            assertFalse(target, AdaptationRuntimePolicy.allowsPackage(current, target))
        }
    }

    @Test fun safetyGatePausesAndResumesWithoutChangingBoundProfile() {
        var enabled = false
        val gate = AdaptationProfileGate({ enabled }, { SystemAdaptationVersion.ColorOs17 })
        assertFalse(gate.isBoundProfileActive())
        val profile = gate.bind()
        assertFalse(gate.isActive(profile))
        enabled = true
        assertTrue(gate.isActive(profile))
        enabled = false
        assertFalse(gate.isBoundProfileActive())
        assertEquals(profile, gate.bind())
    }
    @Test fun profileChangesSuspendTheExistingGenerationWithoutRebindingItsHooks() {
        var selected = SystemAdaptationVersion.ColorOs17
        val generation = AdaptationProfileGate { selected }
        assertTrue(generation.isBoundProfileActive())
        assertEquals(SystemAdaptationVersion.ColorOs17, generation.bind())
        selected = SystemAdaptationVersion.Unsupported
        assertFalse(generation.isBoundProfileActive())
        assertFalse(generation.isActive(SystemAdaptationVersion.ColorOs17))
        assertEquals(SystemAdaptationVersion.ColorOs17, generation.bind())

        val replacement = AdaptationProfileGate { selected }
        assertEquals(SystemAdaptationVersion.Unsupported, replacement.bind())
        assertFalse(replacement.isBoundProfileActive())
        selected = SystemAdaptationVersion.ColorOs17
        assertTrue(generation.isBoundProfileActive())
        assertFalse(replacement.isBoundProfileActive())
    }
}
