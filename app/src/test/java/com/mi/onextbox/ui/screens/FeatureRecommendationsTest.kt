package com.mi.onextbox.ui.screens

import com.mi.onextbox.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureRecommendationsTest {
    @Test fun lockScreenHandleOpensTheLockScreenRowFromRelatedPages() {
        val sources = listOf(FeaturePageMode.SystemUiNavigationBar, FeaturePageMode.SystemUiBackGesture, FeaturePageMode.Aod)
        for (source in sources) {
            val entry = FeatureRecommendations.destinations(source).single { it.title == R.string.keyguard_gesture_handle_title }
            assertEquals(FeaturePageMode.SystemUiLockScreen, entry.page)
        }
    }

    @Test fun mobileNetworkRecommendsNativeFiveGa() {
        assertTrue(FeatureRecommendations.destinations(FeaturePageMode.MobileNetwork).any {
            it.title == R.string.native_5ga_title && it.page == FeaturePageMode.GlobalNetwork
        })
    }

    @Test fun glassAndVolumeLinksOpenTheirMatchingControls() {
        val links = listOf(
            Triple(FeaturePageMode.DesktopLayout, R.string.soft_light_glass_title, FeaturePageMode.SoftLightGlass),
            Triple(FeaturePageMode.SoftLightGlass, R.string.launcher_dock, FeaturePageMode.DesktopLayout),
            Triple(FeaturePageMode.SoftLightGlass, R.string.qs_tile_corner_title, FeaturePageMode.SystemUiControlCenter),
            Triple(FeaturePageMode.SystemUiControlCenter, R.string.side_volume_percentage_title, FeaturePageMode.SystemUiVolume),
            Triple(FeaturePageMode.SystemUiVolume, R.string.qs_slider_percentage_title, FeaturePageMode.SystemUiControlCenter),
        )
        for ((source, title, target) in links) {
            val recommendations = FeatureRecommendations.destinations(source)
            assertEquals(target, recommendations.single { it.title == title }.page)
        }
    }
}
