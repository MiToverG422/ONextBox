package com.mi.onextbox.ui.screens

import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.StatusBarLayoutSettings
import com.mi.onextbox.R

internal val oxygen15SystemUiEntries = ColorOs16FeatureRegistry.entries.filter { it.id in setOf(
    "systemui:statusbar_order", "systemui:statusbar_sim_order", "systemui:statusbar_margins", "systemui:statusbar_vertical_margins",
    "systemui:hide_qs_top_carrier", "systemui:hide_qs_settings", "systemui:hide_roaming", "systemui:hide_activity",
    "systemui:hide_qs_edit", "systemui:hide_qs_more", "systemui:navigation_handle", "systemui:keyguard_gesture_handle",
    "systemui:fluid_media_blacklist", "systemui:large_network_type", "systemui:large_network_artwork", "systemui:fluid_battery", "systemui:small_window_safe_inset", "framework:framework.small_window.CompactCaption",
    "framework:framework.small_window.MuteStashed", "framework:framework.small_window.LandscapeRatio",
    "framework:framework.small_window.UnlimitedCount", "framework:framework.small_window.UnlimitedFrameRate",
    "systemui:face_tap", "systemui:qs_corners", "systemui:qs_percentage", "systemui:volume_safety", "systemui:notification_remove_charging", "systemui:notification_remove_flashlight",
    "systemui:notification_remove_developer", "systemui:notification_remove_mute", "systemui:notification_remove_dnd",
    "systemui:clock_period", "systemui:network_speed", "systemui:carrier_name", "systemui:power_indicator",
    "systemui:side_volume_percentage", "systemui:side_volume_wide", "systemui:hide_notification_clear",
    "systemui:hide_rotation_suggestion", "systemui:hide_disconnected_bluetooth", "systemui:data_sim",
) }.map { entry ->
    if (entry.id == "systemui:fluid_media_blacklist") entry.copy(packages = setOf("com.oplus.mediacontroller"),
        titles = entry.titles + R.string.fluid_media_apps_title)
    else if (entry.id == "systemui:clock_period") entry.copy(titles = entry.titles + R.string.clock_lock_seconds)
    else if (entry.id == "systemui:data_sim") entry.copy(titles = entry.titles - R.string.feature_only_data_sim_independent_title)
    else entry
} + listOf(
    ColorOs16FeatureRegistry.Entry("systemui:face_auth_capsule", setOf(R.string.keyguard_face_capsule_title),
        setOf(FeaturePageMode.SystemUiLockScreen), setOf("com.android.systemui")),
    ColorOs16FeatureRegistry.Entry("systemui:back_area", setOf(R.string.back_gesture_haptics, R.string.back_gesture_release, R.string.back_gesture_area, R.string.back_gesture_area_custom),
        setOf(FeaturePageMode.SystemUiBackGesture, FeaturePageMode.SystemUiBackGestureArea), setOf("com.android.systemui")),
    ColorOs16FeatureRegistry.Entry("systemui:o15_clock_seconds", setOf(R.string.feature_permanent_clock_seconds_title),
        setOf(FeaturePageMode.SystemUiClock), setOf("com.android.systemui")),
    ColorOs16FeatureRegistry.Entry("systemui:small_window", setOf(R.string.small_window_hide_recents, R.string.small_window_larger_size),
        setOf(FeaturePageMode.SystemUiSmallWindow), setOf("system")),
    ColorOs16FeatureRegistry.Entry("systemui:volume_steps", setOf(R.string.custom_volume_steps, R.string.custom_volume_media,
        R.string.custom_volume_ring, R.string.custom_volume_notification, R.string.custom_volume_alarm, R.string.custom_volume_call),
        setOf(FeaturePageMode.SystemUiVolume), setOf("system")),
    ColorOs16FeatureRegistry.Entry("systemui:scroll_to_top", setOf(R.string.feature_status_bar_remove_to_top_whitelist_title),
        setOf(FeaturePageMode.SystemUiStatusBarInteraction), setOf("system")),
    ColorOs16FeatureRegistry.Entry("systemui:notification_appearance", setOf(
        R.string.feature_round_notification_clear_button_title, R.string.custom_notification_clear_size, R.string.custom_clear_size,
        R.string.retain_lockscreen_notifications_title, R.string.shade_hide_notification_settings, R.string.shade_custom_notification_corners, R.string.shade_notification_radius, R.string.shade_notification_popup,
        R.string.shade_notification_center, R.string.keyguard_page_title), setOf(FeaturePageMode.SystemUiNotificationCenter), setOf("com.android.systemui")),
    ColorOs16FeatureRegistry.Entry("systemui:statusbar_appearance", com.mi.onextbox.lsp.StatusBarIconLayout.options.map { it.title }.toSet() + R.string.sb_mirror_layout,
        setOf(FeaturePageMode.SystemUiStatusBarLayout), setOf("com.android.systemui")),
)
internal val oxygen15SystemUiPages = oxygen15SystemUiEntries.flatMap { it.pages }.toSet() +
    setOf(FeaturePageMode.SystemUi, FeaturePageMode.SystemUiStatusBar)

internal val oxygen15AppPages = oxygen15SystemUiPages + setOf(FeaturePageMode.AndroidSystem, FeaturePageMode.SmartSidebar, FeaturePageMode.DesktopRecent, FeaturePageMode.DesktopHiddenApps, FeaturePageMode.DesktopPages, FeaturePageMode.Desktop, FeaturePageMode.DesktopLayout, FeaturePageMode.DesktopIcons, FeaturePageMode.Weather, FeaturePageMode.Screenshot, FeaturePageMode.ScreenRecording, FeaturePageMode.Aod,
    FeaturePageMode.MobileNetwork, FeaturePageMode.Battery,
    FeaturePageMode.Settings, FeaturePageMode.SoftwareUpdate, FeaturePageMode.EngineerMode, FeaturePageMode.PhoneManager, FeaturePageMode.SecurePay)

internal val oxygen15SettingsPages = setOf(FeaturePageMode.SettingsAppearance, FeaturePageMode.SettingsApps,
    FeaturePageMode.SettingsAboutDevice, FeaturePageMode.SettingsRealme)

internal val oxygen15DesktopIconTitles = (LauncherFeatureItems.badges + LauncherFeatureItems.folder)
    .filter { it.feature in com.mi.onextbox.lsp.Oxygen15Launcher.features }.map { it.title }.toSet() +
    setOf(R.string.desktop_category_icons, R.string.custom_folder_layout, R.string.custom_folder_columns, R.string.custom_folder_rows, R.string.custom_icon_size, R.string.launcher_folder_icon_size,
        R.string.launcher_icon_label_spacing_title, R.string.launcher_icon_label_spacing_offset, R.string.launcher_widgets_menu_title)

internal val oxygen15RealmeTitles = realmeFeatureTitles.filter { it.first in com.mi.onextbox.lsp.oxygen15RealmeFeatures }
    .map { it.second }.toSet()

internal object ColorOs16FeaturePolicy {
    internal val candidateCategories = linkedMapOf(
        FeaturePageMode.Desktop to listOf(FeaturePageMode.DesktopLayout, FeaturePageMode.DesktopIcons,
            FeaturePageMode.DesktopRecent, FeaturePageMode.DesktopPages),
        FeaturePageMode.SystemUi to listOf(
            FeaturePageMode.SystemUiNative,
            FeaturePageMode.SystemUiStatusBar,
            FeaturePageMode.SystemUiClock,
            FeaturePageMode.SystemUiFluidCloud,
            FeaturePageMode.SystemUiNotificationCenter,
            FeaturePageMode.SystemUiControlCenter,
            FeaturePageMode.SystemUiVolume,
            FeaturePageMode.SystemUiSmallWindow,
            FeaturePageMode.SystemUiLockScreen,
            FeaturePageMode.SystemUiNavigationBar,
            FeaturePageMode.SystemUiBackGesture,
            FeaturePageMode.SystemUiDynamicColor,
        ),
        FeaturePageMode.SystemUiStatusBar to listOf(
            FeaturePageMode.SystemUiStatusBarLayout,
            FeaturePageMode.SystemUiStatusBarNetwork,
            FeaturePageMode.SystemUiStatusBarSpeed,
            FeaturePageMode.SystemUiStatusBarPower,
            FeaturePageMode.SystemUiStatusBarBattery,
            FeaturePageMode.SystemUiStatusBarInteraction,
        ),
        FeaturePageMode.Settings to listOf(
            FeaturePageMode.SettingsAppearance,
            FeaturePageMode.SettingsRegion,
            FeaturePageMode.SettingsApps,
            FeaturePageMode.SettingsPermissions,
            FeaturePageMode.SettingsAboutDevice,
            FeaturePageMode.SettingsRealme,
        ),
        FeaturePageMode.PackageInstaller to SharedFeatureDefinitions.installerSubPages.map { it.first },
    )

    val featureTitles: Map<FeaturePageMode, Set<Int>> by lazy {
        FeaturePageMode.entries.mapNotNull { page ->
            ColorOs16FeatureRegistry.titlesForPage(page).takeIf { it.isNotEmpty() }?.let { page to it }
        }.toMap()
    }

    val categories: Map<FeaturePageMode, List<FeaturePageMode>> by lazy {
            fun available(page: FeaturePageMode): Boolean = page in featureTitles ||
                candidateCategories[page].orEmpty().any(::available)
            val groups = candidateCategories.mapValues { (_, children) -> children.filter(::available) }
                .filterValues { it.isNotEmpty() }
            val nested = groups.values.flatten().toSet() + setOf(FeaturePageMode.SystemUiIconOrder,
                FeaturePageMode.SystemUiCornerSettings, FeaturePageMode.SystemUiPercentageSettings,
                FeaturePageMode.SystemUiSideVolumePercentageSettings, FeaturePageMode.SystemUiFluidCloudMediaBlacklist,
                FeaturePageMode.DesktopHiddenApps, FeaturePageMode.EsimDiagnostics, FeaturePageMode.NotificationRemoval,
                FeaturePageMode.Installer, FeaturePageMode.CorePatch, FeaturePageMode.Coui, FeaturePageMode.Tools)
            val main = groups.keys.filter { it !in nested } + FeaturePageMode.entries.filter { page ->
                page in featureTitles && page !in nested && page !in groups && page != FeaturePageMode.EnabledFeatures
            }
            linkedMapOf(FeaturePageMode.Main to main) + groups
        }

    fun isPageAvailable(page: FeaturePageMode): Boolean =
        page in categories || page in featureTitles || page in setOf(FeaturePageMode.EnabledFeatures, FeaturePageMode.Updates)

    private val c16Exclusive = setOf(
        R.string.feature_extreme_refresh_165_title,
        R.string.feature_native_notification_bubbles_title,
        R.string.feature_assistant_gesture_title,
    )

    private val batteryInformationTitles = setOf(R.string.battery_show_cycle_count_title, R.string.battery_show_health_status_title,
        R.string.battery_show_full_charge_capacity_title, R.string.battery_show_rated_capacity_title,
        R.string.battery_show_typical_capacity_title, R.string.battery_show_calculated_health_title)

    private val oxygen15AppearanceTitles = setOf(
        R.string.settings_home_cleanup_group, R.string.settings_home_hide_account_title,
        R.string.settings_home_hide_update_title,
        R.string.settings_account_size_group, R.string.settings_account_size_title, R.string.settings_account_size_percent,
        R.string.display_enhancement_group, R.string.display_enhancement_sr_thermal_title,
        R.string.display_enhancement_color_thermal_title,
    )

    fun isFeatureAvailable(version: SystemAdaptationVersion, page: FeaturePageMode, title: Int): Boolean =
        if (title == R.string.ota_vpn_files_title) version == SystemAdaptationVersion.OxygenOs15 && page == FeaturePageMode.SoftwareUpdate
        else if (title == R.string.settings_oneplus_direct_account) version == SystemAdaptationVersion.OxygenOs15 && page == FeaturePageMode.SettingsAppearance
        else if (version == SystemAdaptationVersion.OxygenOs15) when (page) {
            in oxygen15SystemUiPages -> oxygen15SystemUiEntries.any { page in it.pages && title in it.titles }
            FeaturePageMode.AndroidSystem -> title in setOf(R.string.display_density_title, R.string.feature_system_root_detection_title, R.string.feature_screen_capture_title)
            FeaturePageMode.SmartSidebar -> true
            FeaturePageMode.Desktop -> title in setOf(R.string.desktop_category_layout, R.string.desktop_category_icons, R.string.feature_group_recent_tasks, R.string.desktop_category_pages)
            FeaturePageMode.DesktopPages -> title in setOf(R.string.event_page_tool_title, R.string.desktop_category_pages)
            FeaturePageMode.DesktopHiddenApps -> title == R.string.hide_recent_apps_title
            FeaturePageMode.DesktopRecent -> title in setOf(R.string.feature_group_recent_tasks, R.string.hide_recent_apps_title,
                R.string.launcher_swipe_top_title, R.string.launcher_float_trigger_width, R.string.feature_recent_task_radius_title,
                R.string.feature_recent_task_radius_label) || LauncherFeatureItems.recent.any { it.title == title }
            FeaturePageMode.DesktopLayout -> title in setOf(R.string.desktop_category_layout, R.string.feature_launcher_layout_unlock_title,
                R.string.launcher_custom_grid_title, R.string.launcher_custom_grid_columns, R.string.launcher_custom_grid_rows,
                R.string.feature_launcher_hide_widget_labels_title)
            FeaturePageMode.DesktopIcons -> title in oxygen15DesktopIconTitles
            FeaturePageMode.Weather -> title in setOf(R.string.weather_block_browser,
                R.string.weather_hide_forecast, R.string.weather_fifteen_days)
            FeaturePageMode.Screenshot -> title == R.string.hide_screenshot_floating_title || title == R.string.keyguard_aod_screenshot_title
            FeaturePageMode.ScreenRecording -> title == R.string.keyguard_screen_off_recording_title
            FeaturePageMode.Aod -> title in setOf(R.string.feature_aod_enhance_title, R.string.feature_aod_enhance_toggle_title,
                R.string.feature_aod_dark_brightness_label, R.string.feature_aod_bright_brightness_label, R.string.feature_aod_multiplier_label,
                R.string.feature_aod_single_click_block_title)
            FeaturePageMode.EngineerMode -> title == R.string.engineer_show_hidden || title == R.string.engineer_spoof_keys
            FeaturePageMode.PhoneManager -> title == R.string.phone_manager_skip_countdown_title
            FeaturePageMode.SecurePay -> title == R.string.secure_pay_hide_risk_cloud_title
            FeaturePageMode.MobileNetwork -> title in oxygen15MobileNetworkTitles
            FeaturePageMode.SoftwareUpdate -> SoftwareUpdateFeatureItems.all.any { it.title == title && it.feature in com.mi.onextbox.lsp.SoftwareUpdateSettings.oxygen15Features }
            FeaturePageMode.Battery -> title in batteryInformationTitles
            FeaturePageMode.SettingsAppearance -> title in oxygen15AppearanceTitles
            FeaturePageMode.SettingsApps -> title == R.string.feature_settings_app_info_card_title
            FeaturePageMode.SettingsAboutDevice -> title in setOf(R.string.ota_art_choose, R.string.ota_art_hide)
            FeaturePageMode.SettingsRealme -> title in oxygen15RealmeTitles || title == R.string.settings_realme_title
            else -> false
        }
        else if (version == SystemAdaptationVersion.ColorOs17) title !in c16Exclusive
        else title in featureTitles[page].orEmpty() ||
            (page == FeaturePageMode.PackageInstaller && title == R.string.package_installer_title && isPageAvailable(page))

    fun isAutoStartVisible(internationalEnabled: Boolean): Boolean = internationalEnabled
}

internal fun featureSearchEntries(version: SystemAdaptationVersion): List<FeatureSearchIndex.Entry> =
    (FeatureSearchIndex.entries + if (version == SystemAdaptationVersion.ColorOs16) listOf(
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_margins_title),
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_vertical_margins_title),
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_margin_left),
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_margin_right),
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_margin_top),
        FeatureSearchIndex.Entry(FeaturePageMode.SystemUiStatusBarLayout, R.string.statusbar_margin_bottom),
        FeatureSearchIndex.Entry(FeaturePageMode.MobileNetwork, R.string.feature_mobile_network_hide_smart_cloud_acceleration_title,
            R.string.feature_mobile_network_hide_smart_cloud_acceleration_summary)) else emptyList())
        .filter { ColorOs16FeaturePolicy.isFeatureAvailable(version, it.page, it.title) }
        .map { entry ->
            if (version == SystemAdaptationVersion.OxygenOs15 && entry.title == R.string.feature_mobile_network_hide_phone_number_title)
                entry.copy(description = R.string.oxygen15_mobile_number_summary)
            else if (version == SystemAdaptationVersion.OxygenOs15 && entry.title == R.string.keyguard_screen_off_recording_title)
                entry.copy(description = R.string.oxygen15_recording_summary)
            else entry
        }

internal fun enabledFeatureEntries(version: SystemAdaptationVersion): List<EnabledFeatureCatalog.Entry> =
    (EnabledFeatureCatalog.entries + if (version == SystemAdaptationVersion.ColorOs16) colorOs16AdditionalCatalogEntries else emptyList())
        .filter { ColorOs16FeaturePolicy.isFeatureAvailable(version, it.page, it.title) }

internal val colorOs16AdditionalCatalogEntries = listOf(
    EnabledFeatureCatalog.Entry(R.string.statusbar_margins_title, FeaturePageMode.SystemUiStatusBarLayout) {
        StatusBarLayoutSettings.state(it).marginsEnabled
    },
    EnabledFeatureCatalog.Entry(R.string.statusbar_vertical_margins_title, FeaturePageMode.SystemUiStatusBarLayout) {
        StatusBarLayoutSettings.state(it).verticalMarginsEnabled
    },
    EnabledFeatureCatalog.Entry(R.string.feature_mobile_network_hide_smart_cloud_acceleration_title, FeaturePageMode.MobileNetwork) {
        LspConfig.isMobileNetworkHideSmartCloudAccelerationEnabled(it)
    },
    EnabledFeatureCatalog.Entry(R.string.feature_permission_export_pages_title, FeaturePageMode.SecurityPermission) {
        LspConfig.isPermissionFeatureEnabled(it, LspConfig.PermissionFeature.ExportPermissionPages)
    },
    EnabledFeatureCatalog.Entry(R.string.feature_permission_native_dialogs_title, FeaturePageMode.SecurityPermission) {
        LspConfig.isPermissionFeatureEnabled(it, LspConfig.PermissionFeature.NativePermissionDialogs)
    },
)

internal val oxygen15MobileNetworkTitles = setOf(R.string.network_identity_title,
    R.string.feature_mobile_network_hide_phone_number_title, R.string.feature_mobile_network_hide_roaming_service_title)

internal val colorOs16MobileNetworkTitles = setOf(R.string.network_identity_title,
    R.string.feature_mobile_network_hide_ai_link_boost_title, R.string.feature_mobile_network_hide_roaming_service_title,
    R.string.feature_mobile_network_hide_high_data_sim_card_title, R.string.feature_mobile_network_hide_phone_number_title,
    R.string.feature_mobile_network_force_carrier_options_title, R.string.feature_mobile_network_hide_smart_cloud_acceleration_title)

internal val colorOs16SecurityPermissionTitles = setOf(R.string.app_lock_delay_title,
    R.string.feature_permission_export_pages_title, R.string.feature_permission_native_dialogs_title,
    R.string.feature_permission_old_dialog_title, R.string.feature_permission_always_allow_title,
    R.string.feature_permission_unlock_restricted_title, R.string.feature_permission_disable_malicious_title)

internal fun colorOs16PageHasAll(page: FeaturePageMode, titles: Set<Int>) =
    ColorOs16FeatureRegistry.titlesForPage(page).containsAll(titles)

internal fun featureRestartPackages(mode: FeaturePageMode, version: SystemAdaptationVersion): List<String> {
    if (version == SystemAdaptationVersion.OxygenOs15) return when (mode) {
        in oxygen15SystemUiPages -> oxygen15SystemUiEntries.filter { mode in it.pages }.flatMap { it.packages }.distinct()
            .ifEmpty { listOf("com.android.systemui") }
        FeaturePageMode.AndroidSystem, FeaturePageMode.SmartSidebar -> featureRestartPackages(mode)
        FeaturePageMode.Desktop, FeaturePageMode.DesktopIcons -> listOf("com.android.launcher", "com.oplus.notificationmanager")
        FeaturePageMode.DesktopLayout, FeaturePageMode.DesktopRecent, FeaturePageMode.DesktopHiddenApps, FeaturePageMode.DesktopPages -> listOf("com.android.launcher")
        FeaturePageMode.Weather -> listOf(com.mi.onextbox.lsp.RegionalAppPackages.WEATHER_GLOBAL)
        FeaturePageMode.Screenshot -> featureRestartPackages(mode)
        FeaturePageMode.ScreenRecording -> listOf("com.oplus.screenrecorder")
        FeaturePageMode.Aod -> listOf("com.android.systemui")
        FeaturePageMode.PhoneManager -> listOf(com.mi.onextbox.lsp.RegionalAppPackages.PHONE_MANAGER_GLOBAL)
        FeaturePageMode.SecurePay -> listOf(com.mi.onextbox.lsp.RegionalAppPackages.SECURE_PAY_GLOBAL)
        FeaturePageMode.SoftwareUpdate -> featureRestartPackages(mode) + com.mi.onextbox.lsp.SoftwareUpdateSettings.DOWNLOAD_PROVIDER
        FeaturePageMode.EngineerMode, FeaturePageMode.MobileNetwork -> featureRestartPackages(mode)
        FeaturePageMode.Battery -> listOf("com.oplus.battery")
        FeaturePageMode.Settings, in oxygen15SettingsPages -> listOf("com.android.settings")
        else -> emptyList()
    }
    if (version != SystemAdaptationVersion.ColorOs16) return featureRestartPackages(mode)
    if (!ColorOs16FeaturePolicy.isPageAvailable(mode)) return emptyList()
    if (mode in setOf(FeaturePageMode.Main, FeaturePageMode.EnabledFeatures, FeaturePageMode.Updates,
            FeaturePageMode.CorePatch, FeaturePageMode.PackageInstaller)) return emptyList()
    return (ColorOs16FeatureRegistry.packagesForPage(mode) +
        ColorOs16FeaturePolicy.categories[mode].orEmpty().flatMap(ColorOs16FeatureRegistry::packagesForPage)).distinct()
}
