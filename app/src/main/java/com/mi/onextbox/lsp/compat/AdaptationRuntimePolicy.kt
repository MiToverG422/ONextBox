package com.mi.onextbox.lsp.compat

import com.mi.onextbox.lsp.DisplayEnhancementThermalSettings
import com.mi.onextbox.lsp.EngineerKeySettings
import com.mi.onextbox.lsp.PhoneManagerSettings
import com.mi.onextbox.lsp.RegionalAppPackages
import com.mi.onextbox.lsp.SecurePaySettings
import com.mi.onextbox.lsp.SystemExtrasSettings
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.OtaArtwork
import com.mi.onextbox.lsp.oxygen15RealmeFeatures
import com.mi.onextbox.lsp.SettingsAppearanceSettings
import com.mi.onextbox.lsp.SettingsHomeCleanupSettings
import com.mi.onextbox.lsp.SettingsHomeEntrySettings
import com.mi.onextbox.lsp.SoftwareUpdateSettings
import com.mi.onextbox.lsp.SystemAdaptationVersion

internal object AdaptationRuntimePolicy {
    fun allowsHook(owner: SystemAdaptationVersion, selected: SystemAdaptationVersion): Boolean =
        owner == selected

    fun allowsSystemServer(version: SystemAdaptationVersion): Boolean =
        version == SystemAdaptationVersion.OxygenOs15 || version == SystemAdaptationVersion.ColorOs17 || version == SystemAdaptationVersion.ColorOs16 && "system" in ColorOs16Capabilities.packages

    val oxygen15Packages = setOf(
        com.mi.onextbox.lsp.Oxygen15FluidMedia.PACKAGE, com.mi.onextbox.lsp.SmartSidebarSettings.PACKAGE_NAME, "com.oplus.notificationmanager", "com.android.launcher", "com.oplus.battery", "com.android.settings", "com.android.phone",
        RegionalAppPackages.WEATHER_GLOBAL, "com.oplus.screenshot", "com.oplus.screenrecorder", "com.android.systemui",
        SystemExtrasSettings.ENGINEER, RegionalAppPackages.PHONE_MANAGER_GLOBAL, RegionalAppPackages.SECURE_PAY_GLOBAL,
        SoftwareUpdateSettings.PACKAGE_NAME, SoftwareUpdateSettings.SYSTEM_FILES_PACKAGE_NAME, SoftwareUpdateSettings.DOWNLOAD_PROVIDER,
    )

    fun allowsPackage(version: SystemAdaptationVersion, packageName: String): Boolean =
        when (version) {
            SystemAdaptationVersion.ColorOs17 -> true
            SystemAdaptationVersion.ColorOs16 -> packageName in ColorOs16Capabilities.packages
            SystemAdaptationVersion.OxygenOs15 -> packageName in oxygen15Packages
        }

    fun allowsFeatureBoolean(version: SystemAdaptationVersion, key: String): Boolean =
        allowsFeatureValue(version, key)

    fun allowsFeatureValue(version: SystemAdaptationVersion, key: String): Boolean =
        when (version) {
            SystemAdaptationVersion.ColorOs17 -> true
            SystemAdaptationVersion.ColorOs16 -> key in ColorOs16Capabilities.featureKeys
            SystemAdaptationVersion.OxygenOs15 -> key in oxygen15Keys && key != com.mi.onextbox.lsp.DataSimSignalSettings.INDEPENDENT_ONLY
        }

    private val oxygen15SystemUiPrefixes = listOf("statusbar_custom_", "statusbar_left_margin_offset", "statusbar_right_margin_offset",
        "statusbar_top_margin_offset", "statusbar_bottom_margin_offset", "systemui_hide_mobile_roaming_indicator", "systemui_hide_network_activity_indicator", "systemui_hide_qs_settings", "systemui_hide_qs_top_carrier", "systemui_hide_qs_edit", "systemui_hide_qs_more", "navigation_handle_", "immersive_navigation", "keyguard_gesture_handle", "systemui_clock_", "systemui_network_speed_", "statusbar_power_",
        "systemui_hide_notification_clear", "systemui_hide_rotation_suggestion",
        "systemui_only_data_sim_signal", "systemui_hide_disconnected_bluetooth", "systemui_side_volume_keep_wide",
        "systemui_custom_carrier_name_", "systemui_side_volume_percentage_")
    private val oxygen15Keys = com.mi.onextbox.lsp.SmartSidebarSettings.keys +
        com.mi.onextbox.lsp.StatusBarIconLayout.keys + com.mi.onextbox.lsp.QsSliderPercentageSettings.keys +
        setOf(LspConfig.KeyguardFeature.FaceAuthCapsule.key, LspConfig.KeyguardFeature.FaceTapUnlock.key, LspConfig.KeyguardFeature.FaceTapAnimation.key,
            com.mi.onextbox.lsp.QsTileCornerSettings.ENABLED, com.mi.onextbox.lsp.QsTileCornerSettings.Size.OneXOne.key,
            com.mi.onextbox.lsp.QsTileCornerSettings.Size.TwoXOne.key, com.mi.onextbox.lsp.LargeNetworkTypeSettings.KEY, com.mi.onextbox.lsp.LargeNetworkTypeSettings.POSITION_KEY,
            com.mi.onextbox.lsp.LargeNetworkTypeSettings.ARTWORK_KEY, com.mi.onextbox.lsp.LargeNetworkTypeSettings.LTE_KEY,
            com.mi.onextbox.lsp.RetainLockscreenNotificationsSettings.KEY, com.mi.onextbox.lsp.VolumeSafetyWarningSettings.KEY, LspConfig.NotificationRemovalFeature.ChargingCompleted.key, LspConfig.NotificationRemovalFeature.Flashlight.key,
            LspConfig.NotificationRemovalFeature.DeveloperMode.key, LspConfig.NotificationRemovalFeature.DoNotDisturb.key,
            LspConfig.NotificationRemovalFeature.MuteNotifications.key) +
        com.mi.onextbox.lsp.SystemCustomizationSettings.streamSteps.values.map { it.key } +
        setOf(com.mi.onextbox.lsp.BackGestureSettings.HAPTICS, com.mi.onextbox.lsp.BackGestureSettings.RELEASE,
            com.mi.onextbox.lsp.ClockPeriodSettings.LOCK_SECONDS, "shade_hide_notification_settings", "systemui_back_gesture_custom_area", "systemui_back_gesture_left_height", "systemui_back_gesture_right_height",
            "systemui_back_gesture_left_position", "systemui_back_gesture_right_position", "systemui_permanent_clock_seconds", "small_window_hide_recents", "small_window_larger_size", "small_window_safe_edge_inset", "small_window_compact_caption",
            "small_window_mute_stashed", "small_window_landscape_ratio", "small_window_unlimited_count", "small_window_unlimited_frame_rate", "systemui_fluid_cloud_battery", "audio_custom_volume_steps", "systemui_scroll_to_top_whitelist_bypass", "statusbar_mirror_layout", "shade_custom_notification_corners",
            "shade_notification_radius_tenths_dp", "shade_notification_radius_popup", "shade_notification_radius_center", "shade_notification_radius_lock",
            "notification_clear_custom_size", "notification_clear_size_percent", "systemui_round_notification_clear_button", "system_display_density", "system_root_detection_blocked", "allow_secure_window_capture") +
        setOf(com.mi.onextbox.lsp.FluidCloudMediaSettings.ENABLED, com.mi.onextbox.lsp.FluidCloudMediaSettings.PACKAGES) +
        ColorOs16Capabilities.featureKeys.filter { key -> oxygen15SystemUiPrefixes.any(key::startsWith) } + com.mi.onextbox.lsp.Oxygen15Launcher.keys + setOf("aod_enhance_enabled", "aod_init_dark_brightness", "aod_init_bright_brightness",
        "aod_running_brightness_multiplier", "aod_single_click_block", "screenshot_exclude_floating_apps",
        LspConfig.KeyguardFeature.AodScreenshot.key, LspConfig.KeyguardFeature.ScreenOffRecording.key,
        SystemExtrasSettings.WEATHER_BROWSER, SystemExtrasSettings.WEATHER_FORECAST,
        SystemExtrasSettings.WEATHER_DAYS, PhoneManagerSettings.ENABLED, SecurePaySettings.HIDE_RISK_CLOUD,
        SystemExtrasSettings.ENGINEER_HIDDEN, SystemExtrasSettings.ENGINEER_KEYS) +
        EngineerKeySettings.oxygen15Entries.map(EngineerKeySettings::pref) +
        com.mi.onextbox.lsp.NetworkIdentitySettings.keys +
        setOf(LspConfig.KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER, LspConfig.KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE) +
        SettingsHomeEntrySettings.keys + SoftwareUpdateSettings.oxygen15Features.map { it.key } +
        setOf(LspConfig.KEY_SETTINGS_APP_INFO_CARD, OtaArtwork.KEY, OtaArtwork.HIDE) + oxygen15RealmeFeatures.map { it.key } +
        setOf(SettingsHomeCleanupSettings.ACCOUNT, SettingsHomeCleanupSettings.UPDATE, SettingsHomeCleanupSettings.DIRECT_ACCOUNT) +
        DisplayEnhancementThermalSettings.keys + SettingsAppearanceSettings.ACCOUNT_SIZE +
        SettingsAppearanceSettings.ACCOUNT_PERCENT + com.mi.onextbox.lsp.LspConfig.BatteryFeature.information.map { it.key }.toSet()
}

/** One module generation must never mix hooks belonging to different system versions. */
internal open class AdaptationProfileGate(
    private val enabled: () -> Boolean = { true },
    private val selectedVersion: () -> SystemAdaptationVersion,
) {
    @Volatile private var owner: SystemAdaptationVersion? = null

    @Synchronized
    fun bind(): SystemAdaptationVersion = owner ?: selectedVersion().also { owner = it }

    fun isActive(profile: SystemAdaptationVersion): Boolean =
        enabled() && AdaptationRuntimePolicy.allowsHook(profile, selectedVersion())

    fun isBoundProfileActive(): Boolean = enabled() &&
        (owner?.let { AdaptationRuntimePolicy.allowsHook(it, selectedVersion()) } ?: true)
}

internal object AdaptationHookGate : AdaptationProfileGate({ !SafeModeRuntime.blocked }, HookConfigSnapshot::adaptationVersion)
