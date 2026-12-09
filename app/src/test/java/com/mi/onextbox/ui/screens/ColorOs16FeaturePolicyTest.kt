package com.mi.onextbox.ui.screens

import com.mi.onextbox.R
import com.mi.onextbox.lsp.SystemAdaptationVersion
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ColorOs16FeaturePolicyTest {
    @Test fun oxygen15SystemUiExposesOnlySupportedControlsAndSizes() {
        val profile = SystemAdaptationVersion.OxygenOs15
        val cases = mapOf(
            FeaturePageMode.SystemUiControlCenter to R.string.qs_slider_percentage_title,
            FeaturePageMode.SystemUiCornerSettings to R.string.qs_tile_corner_title,
            FeaturePageMode.SystemUiNotificationCenter to R.string.shade_hide_notification_settings,
            FeaturePageMode.NotificationRemoval to R.string.notification_removal_flashlight,
            FeaturePageMode.SystemUiBackGesture to R.string.back_gesture_haptics,
            FeaturePageMode.SystemUiSmallWindow to R.string.small_window_unlimited_count,
            FeaturePageMode.SystemUiLockScreen to R.string.keyguard_face_tap_title,
        )
        for ((page, title) in cases) {
            assertTrue(page in oxygen15SystemUiPages)
            assertTrue(ColorOs16FeaturePolicy.isFeatureAvailable(profile, page, title))
        }
        assertFalse(oxygen15SystemUiEntries.any { R.string.feature_only_data_sim_independent_title in it.titles })
        assertFalse(oxygen15SystemUiEntries.any { R.string.back_gesture_style in it.titles })
    }

    @Test fun oxygen15SystemUiPagesHaveVisibleParentsAndRecommendationsResolveWithinProfile() {
        val profile = SystemAdaptationVersion.OxygenOs15
        assertTrue(FeaturePageMode.SystemUi in oxygen15AppPages)
        assertTrue(FeaturePageMode.SmartSidebar in oxygen15AppPages)
        assertTrue(FeaturePageMode.AndroidSystem in oxygen15AppPages)
        assertFalse(FeaturePageMode.SystemUiNative in oxygen15AppPages)
        for (entry in oxygen15SystemUiEntries) {
            for (page in entry.pages) for (title in entry.titles) {
                assertTrue(page in oxygen15AppPages)
                assertTrue(ColorOs16FeaturePolicy.isFeatureAvailable(profile, page, title))
            }
        }
        assertTrue(FeatureRecommendations.destinations(FeaturePageMode.Screenshot, profile)
            .any { it.page == FeaturePageMode.AndroidSystem && it.title == R.string.feature_screen_capture_title })
        assertFalse(ColorOs16FeaturePolicy.isFeatureAvailable(profile, FeaturePageMode.AndroidSystem,
            R.string.feature_settings_gms_region_bypass_title))
    }

    @Test fun oxygen15ExposesRecentTasksAndOnlyTheCommonMinusOneTool() {
        val profile = SystemAdaptationVersion.OxygenOs15
        for (entry in LauncherFeatureItems.recent) {
            assertTrue(ColorOs16FeaturePolicy.isFeatureAvailable(profile, FeaturePageMode.DesktopRecent, entry.title))
        }
        assertTrue(ColorOs16FeaturePolicy.isFeatureAvailable(profile, FeaturePageMode.DesktopPages, R.string.event_page_tool_title))
        for (entry in LauncherFeatureItems.pages) {
            assertFalse(ColorOs16FeaturePolicy.isFeatureAvailable(profile, FeaturePageMode.DesktopPages, entry.title))
        }
    }

    @Test fun unsupportedFeaturesAreAbsentFromEveryCatalog() {
        val c16 = SystemAdaptationVersion.ColorOs16
        val title = R.string.keyguard_swipe_pin_title
        assertFalse(featureSearchEntries(c16).any { it.title == title })
        assertFalse(enabledFeatureEntries(c16).any { it.title == title })
        assertFalse(FeaturePageMode.SystemUiBackGesture in ColorOs16FeaturePolicy.categories.getValue(FeaturePageMode.SystemUi))
        val c17 = featureSearchEntries(SystemAdaptationVersion.ColorOs17)
        assertTrue(c17.isNotEmpty())
        for (exclusive in listOf(R.string.feature_extreme_refresh_165_title, R.string.feature_native_notification_bubbles_title)) {
            assertTrue(featureSearchEntries(c16).any { it.title == exclusive })
            assertFalse(c17.any { it.title == exclusive })
            assertFalse(enabledFeatureEntries(SystemAdaptationVersion.ColorOs17).any { it.title == exclusive })
        }
    }

    @Test fun catalogSelectionOverridesDetectionAndOxygen15OffersOnlyBatteryInformation() {
        val versions = com.mi.onextbox.ui.common.FeatureCatalogVersion
        val oxygen = com.mi.onextbox.lsp.SystemAdaptationDetection.detectMajor(
            { if (it == "ro.build.version.oplusrom.display") "OxygenOS 15.0" else null }, null)
        assertEquals(15, oxygen)
        assertEquals("OxygenOS 15", versions.resolve(0, oxygen).label)
        assertEquals("OxygenOS 15", versions.resolve(15, 17).label)
        assertEquals(SystemAdaptationVersion.OxygenOs15, versions.resolve(15, 17).adaptation)
        val oos = SystemAdaptationVersion.OxygenOs15
        assertEquals(oos, versions.resolve(0, 15).adaptation)
        val search = featureSearchEntries(oos)
        assertFalse(search.any { it.title == R.string.settings_home_hide_guide_title })
        assertFalse(enabledFeatureEntries(oos).any { it.title == R.string.settings_home_hide_guide_title })
        assertEquals(8, search.count { it.page == FeaturePageMode.SoftwareUpdate })
        val battery = search.filter { it.page == FeaturePageMode.Battery }
        assertEquals(6, battery.size)
        assertTrue(search.any { it.page == FeaturePageMode.SettingsAppearance })
        assertEquals(oxygen15MobileNetworkTitles, search.filter { it.page == FeaturePageMode.MobileNetwork }.map { it.title }.toSet())
        assertEquals(listOf("com.android.phone"), featureRestartPackages(FeaturePageMode.MobileNetwork, oos))
        assertEquals(setOf(R.string.engineer_show_hidden, R.string.engineer_spoof_keys),
            search.filter { it.page == FeaturePageMode.EngineerMode }.map { it.title }.toSet())
        assertEquals(listOf(R.string.phone_manager_skip_countdown_title), search.filter { it.page == FeaturePageMode.PhoneManager }.map { it.title })
        assertEquals(listOf(R.string.secure_pay_hide_risk_cloud_title), search.filter { it.page == FeaturePageMode.SecurePay }.map { it.title })
        assertEquals(setOf(R.string.weather_block_browser, R.string.weather_hide_forecast, R.string.weather_fifteen_days),
            search.filter { it.page == FeaturePageMode.Weather }.map { it.title }.toSet())
        assertFalse(search.any { it.title == R.string.feature_aod_all_day_unlock_title })
        assertEquals(listOf("com.android.systemui"), featureRestartPackages(FeaturePageMode.Aod, oos))
        assertTrue(search.all { it.page in oxygen15AppPages || it.page in oxygen15SettingsPages })
        assertEquals(setOf(R.string.feature_settings_app_info_card_title), search.filter { it.page == FeaturePageMode.SettingsApps }.map { it.title }.toSet())
        assertEquals(setOf(R.string.ota_art_choose, R.string.ota_art_hide), search.filter { it.page == FeaturePageMode.SettingsAboutDevice }.map { it.title }.toSet())
        assertFalse(search.any { it.title in setOf(R.string.settings_realme_heart_rate, R.string.settings_realme_multiple_faces,
            R.string.settings_realme_directional_sound, R.string.settings_realme_sleep_capsule) })
        assertTrue(search.any { it.title == R.string.settings_realme_dc_dimming })
        assertEquals(battery.map { it.title }.toSet(), enabledFeatureEntries(oos).filter { it.page == FeaturePageMode.Battery }.map { it.title }.toSet())
        assertEquals(listOf("com.oplus.battery"), featureRestartPackages(FeaturePageMode.Battery, oos))
        assertEquals(SystemAdaptationVersion.ColorOs16, versions.resolve(16, 17).adaptation)
        assertEquals(SystemAdaptationVersion.ColorOs17, versions.resolve(17, 16).adaptation)
        assertEquals(SystemAdaptationVersion.ColorOs16, versions.resolve(42, 16).adaptation)
    }

    @Test fun availabilityComesFromTheAuditedRegistryAndAllCategoriesHaveChildren() {
        assertTrue(ColorOs16FeatureRegistry.entries.isNotEmpty())
        ColorOs16FeaturePolicy.categories.forEach { (page, children) ->
            assertTrue(page.name, children.isNotEmpty())
            assertEquals(children.size, children.distinct().size)
            children.forEach { assertTrue(it.name, ColorOs16FeaturePolicy.isPageAvailable(it)) }
        }
        FeaturePageMode.entries.forEach { page ->
            val titles = ColorOs16FeatureRegistry.titlesForPage(page)
            assertEquals(page.name, titles, ColorOs16FeaturePolicy.featureTitles[page].orEmpty())
            assertEquals(page.name, page in ColorOs16FeaturePolicy.categories || titles.isNotEmpty() ||
                page in setOf(FeaturePageMode.EnabledFeatures, FeaturePageMode.Updates), isColorOs16FeaturePageAvailable(page))
        }
    }

    @Test fun c16SearchAndInventoryContainAuditedFeaturesAndTheRelocatedInstallerCategory() {
        val search = featureSearchEntries(SystemAdaptationVersion.ColorOs16)
        val inventory = enabledFeatureEntries(SystemAdaptationVersion.ColorOs16)
        assertTrue(search.size > 7)
        assertTrue(inventory.size > 7)
        search.forEach {
            if (it.page == FeaturePageMode.PackageInstaller && it.title == R.string.package_installer_title) {
                assertEquals(listOf(FeaturePageMode.Installer, FeaturePageMode.CorePatch),
                    ColorOs16FeaturePolicy.categories[it.page])
            } else assertTrue(it.title.toString(), it.title in ColorOs16FeatureRegistry.titlesForPage(it.page))
        }
        inventory.forEach { assertTrue(it.title.toString(), it.title in ColorOs16FeatureRegistry.titlesForPage(it.page)) }
        assertFalse(ColorOs16FeaturePolicy.isFeatureAvailable(SystemAdaptationVersion.ColorOs16,
            FeaturePageMode.DesktopIcons, R.string.feature_hide_disconnected_bluetooth_title))
        assertFalse(search.any { it.title == R.string.feature_permanent_clock_seconds_title })
        assertFalse(search.any { it.title == R.string.feature_monet_color_spec_title })
        assertFalse(search.any { it.title == R.string.keyguard_swipe_pin_title })
    }

    @Test fun c17RetainsCommonFeaturesAndItsOwnGestureAdapter() {
        val c17 = SystemAdaptationVersion.ColorOs17
        val expected = setOf(R.string.feature_aod_all_day_unlock_title, R.string.feature_assistant_gesture_c17_title)
        assertTrue(featureSearchEntries(c17).map { it.title }.containsAll(expected))
        assertTrue(enabledFeatureEntries(c17).map { it.title }.containsAll(expected))
    }

    @Test fun advancedEditorsAreNotDuplicatedByGenericToggles() {
        val advanced = setOf(R.string.statusbar_order_title, R.string.carrier_name_title, R.string.power_indicator_title)
        val entries = listOf(FeaturePageMode.SystemUiStatusBarLayout,
            FeaturePageMode.SystemUiStatusBarNetwork, FeaturePageMode.SystemUiStatusBarPower)
            .flatMap { colorOs16CatalogEntries(it, advanced) }
        assertTrue(colorOs16CatalogEntries(FeaturePageMode.SystemUiStatusBar, emptySet()).isEmpty())
        assertTrue(entries.none { it.title in advanced })
        assertTrue(entries.any { it.title == R.string.feature_hide_disconnected_bluetooth_title })
        val actions = EnabledFeatureActions()
        entries.forEach { assertTrue(it.title.toString(), actions.supports(it.title)) }
    }

    @Test fun reusedWholePagesRequireEveryCurrentOptionAndRealmeFiltersUnsupportedChildren() {
        assertTrue(colorOs16PageHasAll(FeaturePageMode.MobileNetwork, colorOs16MobileNetworkTitles))
        assertTrue(colorOs16PageHasAll(FeaturePageMode.SecurityPermission, colorOs16SecurityPermissionTitles))
        assertTrue(colorOs16PageHasAll(FeaturePageMode.SystemUiNative, setOf(R.string.feature_aosp_volume_title,
            R.string.feature_aosp_volume_scale, R.string.feature_aosp_volume_hide_in_qs)))
        assertFalse(colorOs16PageHasAll(FeaturePageMode.SystemUiNative, setOf(R.string.feature_aosp_volume_title,
            R.string.native_live_update_title)))
        val actions = EnabledFeatureActions()
        colorOs16AdditionalCatalogEntries.forEach { entry ->
            assertTrue(actions.supports(entry.title))
            assertTrue(entry.title in ColorOs16FeatureRegistry.titlesForPage(entry.page))
        }
        assertTrue(source("SettingsRealmePage.kt").contains("availableTitles == null || title in availableTitles"))
        assertTrue(source("ColorOs16Features.kt").contains("SettingsRealmePage(availableTitles ="))
    }

    @Test fun parentsAndExclusionsRemainTheCatalogRules() {
        val child = R.string.feature_settings_force_app_auto_start_title
        val parent = R.string.feature_settings_international_title
        assertFalse(ColorOs16FeaturePolicy.isAutoStartVisible(false))
        assertTrue(ColorOs16FeaturePolicy.isAutoStartVisible(true))
        assertFalse(EnabledFeatureCatalog.isActive(child, setOf(child)))
        assertTrue(EnabledFeatureCatalog.isActive(child, setOf(child, parent)))
        val artifact = R.string.feature_large_network_artwork_title
        val main = R.string.feature_large_network_type_title
        assertFalse(EnabledFeatureCatalog.dependenciesActive(artifact, emptySet()))
        assertTrue(EnabledFeatureCatalog.dependenciesActive(artifact, setOf(main)))
    }

    @Test fun restartTargetsUseAllRegisteredScopesAndDoNotRestartCorePatchOrInventory() {
        val c16 = SystemAdaptationVersion.ColorOs16
        val recorders = featureRestartPackages(FeaturePageMode.ScreenRecording, c16)
        assertTrue(recorders.containsAll(listOf("system", "com.android.systemui", "com.oplus.screenrecorder")))
        assertTrue(featureRestartPackages(FeaturePageMode.CorePatch, c16).isEmpty())
        assertTrue(featureRestartPackages(FeaturePageMode.EnabledFeatures, c16).isEmpty())
        FeaturePageMode.entries.forEach { page ->
            assertEquals(featureRestartPackages(page), featureRestartPackages(page, SystemAdaptationVersion.ColorOs17))
        }
    }

    @Test fun rendererPreservesAdvancedEditorsAndSerializedDependencyCheckedWrites() {
        val renderer = source("ColorOs16Features.kt")
        assertTrue(renderer.contains("actions.enqueue(app, entry, next)"))
        assertTrue(renderer.contains("EnabledFeatureCatalog.dependenciesActive(it.title, configured)"))
        assertTrue(renderer.contains("FeatureSettingWriteQueue.application.enqueue"))
        assertTrue(renderer.contains("preferences.unregisterOnSharedPreferenceChangeListener(listener)"))
        assertFalse(renderer.contains("SystemUiFeaturesPage("))
        assertFalse(renderer.contains("SettingsFeaturesPage("))
        val advanced = source("ColorOs16AdvancedFeatures.kt")
        listOf("LauncherGridSettingsGroup(", "CarrierNameSettingsGroup(", "PowerIndicatorSettingsGroup(",
            "StatusBarLayoutSettingsGroup", "QsTileCornerSettingsGroup(", "SideVolumePercentageSettingsGroup",
            "SettingsHomeEntrySettingsGroup(", "RecentTaskRadiusRow(", "WallpaperMotionGroup(",
            "NetworkIdentitySettingsGroup(", "openDefaultAssistantSettings(context)")
            .forEach { assertTrue(it, advanced.contains(it)) }
        assertTrue(source("FeaturesScreen.kt").contains("mode != FeaturePageMode.Aod && mode != FeaturePageMode.SystemMessages"))
    }

    private fun source(name: String): String = listOf(File("src/main/java/com/mi/onextbox/ui/screens/$name"),
        File("app/src/main/java/com/mi/onextbox/ui/screens/$name")).first { it.isFile }.readText()
}
