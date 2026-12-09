package com.mi.onextbox.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mi.onextbox.R
import com.mi.onextbox.lsp.ClockPeriodSettings
import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.ui.common.rememberSystemAdaptationVersion
import com.mi.onextbox.ui.settings.SettingsRecommendedLinks
import io.github.suqi8.coui.kmp.preference.RecommendedItem

internal object FeatureRecommendations {
    private val titlesByPage = mapOf(
        FeaturePageMode.SystemUiStatusBarNetwork to listOf(R.string.native_5ga_title),
        FeaturePageMode.GlobalNetwork to listOf(R.string.network_identity_title),
        FeaturePageMode.MobileNetwork to listOf(R.string.native_5ga_title),
        FeaturePageMode.SystemUiNavigationBar to listOf(R.string.keyguard_gesture_handle_title),
        FeaturePageMode.SystemUiBackGesture to listOf(
            R.string.keyguard_gesture_handle_title,
            R.string.feature_navigation_handle_length_title,
        ),
        FeaturePageMode.SystemUiLockScreen to listOf(
            R.string.feature_navigation_handle_length_title,
            R.string.retain_lockscreen_notifications_title,
            R.string.keyguard_aod_screenshot_title,
        ),
        FeaturePageMode.Screenshot to listOf(R.string.feature_screen_capture_title),
        FeaturePageMode.ScreenRecording to listOf(R.string.feature_screen_capture_title),
        FeaturePageMode.SystemUiSmallWindow to listOf(
            R.string.translation_allow_floating_title,
            R.string.hide_screenshot_floating_title,
        ),
        FeaturePageMode.SystemUiFluidCloud to listOf(
            R.string.phone_manager_risk_cloud_title,
            R.string.secure_pay_hide_risk_cloud_title,
            R.string.native_live_update_title,
        ),
        FeaturePageMode.SystemUiNotificationCenter to listOf(
            R.string.clock_period_shade,
            R.string.notification_batch_title,
            R.string.soft_light_glass_title,
        ),
        FeaturePageMode.SystemUiControlCenter to listOf(
            R.string.soft_light_glass_title,
            R.string.side_volume_percentage_title,
        ),
        FeaturePageMode.SystemUiVolume to listOf(R.string.qs_slider_percentage_title),
        FeaturePageMode.DesktopLayout to listOf(R.string.soft_light_glass_title),
        FeaturePageMode.SoftLightGlass to listOf(
            R.string.launcher_dock,
            R.string.qs_tile_corner_title,
        ),
        FeaturePageMode.Aod to listOf(
            R.string.keyguard_gesture_handle_title,
            R.string.keyguard_aod_screenshot_title,
        ),
        FeaturePageMode.AppInstaller to listOf(
            R.string.installer_native_ui_title,
            R.string.installer_title,
        ),
        FeaturePageMode.PackageInstaller to listOf(
            R.string.installer_skip_detection_title,
            R.string.installer_remove_ads_title,
        ),
    )

    fun destinations(page: FeaturePageMode, version: SystemAdaptationVersion): List<FeatureSearchIndex.Entry> {
        val related = if (version == SystemAdaptationVersion.OxygenOs15) when (page) {
            FeaturePageMode.AndroidSystem -> listOf(R.string.keyguard_aod_screenshot_title, R.string.power_indicator_title)
            FeaturePageMode.Screenshot, FeaturePageMode.ScreenRecording -> listOf(R.string.feature_screen_capture_title, R.string.display_density_title)
            FeaturePageMode.DesktopLayout, FeaturePageMode.SmartSidebar -> listOf(R.string.display_density_title)
            FeaturePageMode.SystemUiClock, FeaturePageMode.SystemUiStatusBarPower -> listOf(R.string.network_speed_title, R.string.clock_period_title)
            FeaturePageMode.SystemUiStatusBarSpeed -> listOf(R.string.carrier_name_title, R.string.power_indicator_title)
            FeaturePageMode.SystemUiControlCenter -> listOf(R.string.side_volume_percentage_title, R.string.shade_hide_notification_settings)
            FeaturePageMode.SystemUiFluidCloud -> listOf(R.string.keyguard_face_capsule_title, R.string.feature_fluid_cloud_battery_title)
            FeaturePageMode.SystemUiNavigationBar -> listOf(R.string.back_gesture_haptics, R.string.keyguard_gesture_handle_title)
            else -> emptyList()
        } else emptyList()
        val titles = related + titlesByPage[page].orEmpty()
        val available = featureSearchEntries(version).associateBy { it.title }
        return titles.mapNotNull(available::get).filter { it.page != page }.distinctBy { it.title }.take(5)
    }
}

@Composable
internal fun FeatureRecommendedLinks(page: FeaturePageMode, onOpenSubPage: (FeaturePageMode) -> Unit) {
    val version = rememberSystemAdaptationVersion() ?: return
    val destinations = remember(page, version) { FeatureRecommendations.destinations(page, version) }
    if (destinations.isEmpty()) return
    val context = LocalContext.current
    val spotlight = LocalFeatureSpotlight.current
    val openPage by rememberUpdatedState(onOpenSubPage)
    val items = destinations.map { destination ->
        val title = stringResource(destination.title)
        remember(title, destination, context, spotlight) {
            RecommendedItem(title) {
                val targetTitle = when {
                    destination.title == R.string.installer_title -> R.string.installer_enable
                    destination.title == R.string.clock_period_shade && !ClockPeriodSettings.state(context).enabled ->
                        R.string.clock_period_title
                    else -> destination.title
                }
                if (destination.page != FeaturePageMode.NotificationBatch) {
                    spotlight?.show(destination.copy(title = targetTitle))
                }
                openPage(destination.page)
            }
        }
    }
    SettingsRecommendedLinks(items)
}
