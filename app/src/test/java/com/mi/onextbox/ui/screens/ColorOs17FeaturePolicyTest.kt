package com.mi.onextbox.ui.screens

import com.mi.onextbox.R
import org.junit.Assert.*
import org.junit.Test

class ColorOs17FeaturePolicyTest {
    @Test fun retainedFeaturesCanBeFoundAndManagedEvenIfTheirStyleCameFromAnOlderSystem() {
        val actions = EnabledFeatureActions()
        val retained = listOf(
            R.string.feature_aod_all_day_unlock_title,
            R.string.feature_assistant_gesture_c17_title,
            R.string.feature_c16_stacked_signal_title,
            R.string.feature_settings_c15_about_layout_title,
        )
        for (title in retained) {
            val entry = FeatureSearchIndex.entries.single { it.title == title }
            assertEquals(entry.page, EnabledFeatureCatalog.entries.single { it.title == title }.page)
            assertTrue(actions.supports(title))
        }
    }

    @Test fun parentsAndExclusionsRemainTheCatalogRules() {
        val child = R.string.feature_settings_force_app_auto_start_title
        val parent = R.string.feature_settings_international_title
        assertFalse(EnabledFeatureCatalog.isActive(child, setOf(child)))
        assertTrue(EnabledFeatureCatalog.isActive(child, setOf(child, parent)))
        val artifact = R.string.feature_large_network_artwork_title
        val main = R.string.feature_large_network_type_title
        assertFalse(EnabledFeatureCatalog.dependenciesActive(artifact, emptySet()))
        assertTrue(EnabledFeatureCatalog.dependenciesActive(artifact, setOf(main)))
    }

    @Test fun restartTargetsUseAllRegisteredScopesAndDoNotRestartCorePatchOrInventory() {
        assertTrue(featureRestartPackages(FeaturePageMode.ScreenRecording).containsAll(
            listOf("system", "com.android.systemui", "com.oplus.screenrecorder")))
        assertTrue(featureRestartPackages(FeaturePageMode.CorePatch).isEmpty())
        assertTrue(featureRestartPackages(FeaturePageMode.EnabledFeatures).isEmpty())
        assertEquals(listOf("com.oplus.ota", "com.oplus.sau"), featureRestartPackages(FeaturePageMode.SoftwareUpdate))
    }
}
