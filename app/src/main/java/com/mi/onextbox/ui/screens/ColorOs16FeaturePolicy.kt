package com.mi.onextbox.ui.screens

import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.StatusBarLayoutSettings
import com.mi.onextbox.R

internal val oxygen15SettingsPages = setOf(FeaturePageMode.SettingsAppearance, FeaturePageMode.SettingsApps,
    FeaturePageMode.SettingsAboutDevice, FeaturePageMode.SettingsRealme)

internal val oxygen15RealmeTitles = realmeFeatureTitles.filter { it.first in com.mi.onextbox.lsp.oxygen15RealmeFeatures }
    .map { it.second }.toSet()

internal object ColorOs16FeaturePolicy {
    private val candidateCategories = linkedMapOf(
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
        if (version == SystemAdaptationVersion.OxygenOs15) when (page) {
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
            R.string.feature_mobile_network_hide_smart_cloud_acceleration_summary)) else emptyList()).filter { ColorOs16FeaturePolicy.isFeatureAvailable(version, it.page, it.title) }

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
        FeaturePageMode.SoftwareUpdate -> featureRestartPackages(mode)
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
