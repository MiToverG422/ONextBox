package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import com.mi.onextbox.lsp.LspPreferenceStore.prefs
import com.mi.onextbox.lsp.compat.HookConfigSnapshot

/** Device-protected preferences published to LSPosed, including for direct boot. */
@SuppressLint("ApplySharedPref", "UseKtx")
object LspConfig {
    private val xposedPreferences get() = LspXposedReads.preferences

    private const val PREFS_NAME = "lsp_features"

    private const val KEY_SYSTEM_ROOT_DETECTION = "system_root_detection_blocked"

    fun isSystemRootDetectionBlocked(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_SYSTEM_ROOT_DETECTION, false)

    fun setSystemRootDetectionBlocked(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEM_ROOT_DETECTION, enabled)
    }

    fun isSystemRootDetectionBlockedXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEM_ROOT_DETECTION, false)

    private const val KEY_SETTINGS_TITLE_COLLAPSED = "settings_title_collapsed"

    fun isSettingsTitleCollapsedEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_SETTINGS_TITLE_COLLAPSED, false)

    fun setSettingsTitleCollapsedEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_TITLE_COLLAPSED, enabled)
    }

    fun isSettingsTitleCollapsedEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_TITLE_COLLAPSED, false)

    internal const val KEY_SETTINGS_APP_INFO_CARD = "settings_app_info_card"

    fun isSettingsAppInfoCardEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_SETTINGS_APP_INFO_CARD, false)

    fun setSettingsAppInfoCardEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_APP_INFO_CARD, enabled)
    }

    fun isSettingsAppInfoCardEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_APP_INFO_CARD, false)

    private const val KEY_AOSP_BACK_PANEL = "systemui_aosp_back_panel"

    fun isAospBackPanelEnabled(context: Context): Boolean {
        val style = LspPreferenceStore.prefs(context).getInt(BackGestureSettings.STYLE, -1)
        return BackGestureRules.style(LspPreferenceStore.readBoolean(context, KEY_AOSP_BACK_PANEL, false), style) == 0
    }

    fun setAospBackPanelEnabled(context: Context, enabled: Boolean) {
        if (LspPreferenceStore.prefs(context).contains(BackGestureSettings.STYLE)) {
            BackGestureSettings.set(context, BackGestureSettings.STYLE, if (enabled) 0 else 1)
            return
        }
        setSyncedBooleanPreference(context, KEY_AOSP_BACK_PANEL, enabled)
    }

    fun isAospBackPanelEnabledXposed(): Boolean {
        val style = HookConfigSnapshot.int(BackGestureSettings.STYLE, -1) ?: -1
        if (style in 0..2) return style == 0
        return LspXposedReads.boolean(KEY_AOSP_BACK_PANEL, false)
    }

    internal const val KEY_ROUND_NOTIFICATION_CLEAR_BUTTON = "systemui_round_notification_clear_button"

    fun isRoundNotificationClearButtonEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_ROUND_NOTIFICATION_CLEAR_BUTTON, false)

    fun setRoundNotificationClearButtonEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ROUND_NOTIFICATION_CLEAR_BUTTON, enabled)
    }

    fun isRoundNotificationClearButtonEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ROUND_NOTIFICATION_CLEAR_BUTTON, false)

    internal const val KEY_FLUID_CLOUD_BATTERY = "systemui_fluid_cloud_battery"

    fun isFluidCloudBatteryEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_FLUID_CLOUD_BATTERY, false)

    fun setFluidCloudBatteryEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_FLUID_CLOUD_BATTERY, enabled)
    }

    fun isFluidCloudBatteryEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_FLUID_CLOUD_BATTERY, false)

    internal const val KEY_FLUID_CLOUD_MATERIAL = "systemui_fluid_cloud_unified_material"

    fun isFluidCloudMaterialEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_FLUID_CLOUD_MATERIAL, false)

    fun setFluidCloudMaterialEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_FLUID_CLOUD_MATERIAL, enabled)
    }

    fun isFluidCloudMaterialEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_FLUID_CLOUD_MATERIAL, false)

    fun isKeyboardMaterialUnlocked(context: Context): Boolean =
        KeyboardFeatureSettings.enabled(context, KeyboardFeatureSettings.Option.Material)

    fun setKeyboardMaterialUnlocked(context: Context, enabled: Boolean) =
        KeyboardFeatureSettings.set(context, KeyboardFeatureSettings.Option.Material, enabled)

    fun isKeyboardMaterialUnlockedXposed(): Boolean =
        KeyboardFeatureSettings.enabledXposed(KeyboardFeatureSettings.Option.Material)

    fun isKeyboardFlagEmojiEnabled(context: Context): Boolean =
        KeyboardFeatureSettings.enabled(context, KeyboardFeatureSettings.Option.FlagEmoji)

    fun setKeyboardFlagEmojiEnabled(context: Context, enabled: Boolean) =
        KeyboardFeatureSettings.set(context, KeyboardFeatureSettings.Option.FlagEmoji, enabled)

    fun isKeyboardFlagEmojiEnabledXposed(): Boolean =
        KeyboardFeatureSettings.enabledXposed(KeyboardFeatureSettings.Option.FlagEmoji)

    fun isKeyboardBottomLiftFixEnabled(context: Context): Boolean =
        KeyboardFeatureSettings.enabled(context, KeyboardFeatureSettings.Option.BottomLift)

    fun setKeyboardBottomLiftFixEnabled(context: Context, enabled: Boolean) =
        KeyboardFeatureSettings.set(context, KeyboardFeatureSettings.Option.BottomLift, enabled)

    fun isKeyboardBottomLiftFixEnabledXposed(): Boolean =
        KeyboardFeatureSettings.enabledXposed(KeyboardFeatureSettings.Option.BottomLift)

    fun isKeyboardDismissHidden(context: Context): Boolean =
        KeyboardFeatureSettings.enabled(context, KeyboardFeatureSettings.Option.HideDismiss)

    fun setKeyboardDismissHidden(context: Context, enabled: Boolean) =
        KeyboardFeatureSettings.set(context, KeyboardFeatureSettings.Option.HideDismiss, enabled)

    fun isKeyboardDismissHiddenXposed(): Boolean =
        KeyboardFeatureSettings.enabledXposed(KeyboardFeatureSettings.Option.HideDismiss)

    enum class TrafficFeature(val key: String) {
        GoogleNetworkControl("traffic_google_network_control"),
        OtaNetworkControl("traffic_ota_network_control"),
        ShowPreinstalledApps("traffic_show_preinstalled_apps"),
        BlockCloudNetworkRules("traffic_block_cloud_network_rules"),
        ShowHiddenControls("traffic_show_hidden_controls"),
        RoamingBackgroundMode("traffic_roaming_background_mode"),
        RemoveDefaultLimit("traffic_remove_default_limit"),
    }

    fun isTrafficFeatureEnabled(context: Context, feature: TrafficFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setTrafficFeatureEnabled(context: Context, feature: TrafficFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isTrafficFeatureEnabledXposed(feature: TrafficFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class BatteryFeature(val key: String) {
        ShowCycleCount("show_battery_cycle_count"),
        ShowHealthStatus("show_battery_health_status"),
        ShowFullChargeCapacity("show_battery_full_charge_capacity"),
        ShowRatedCapacity("show_battery_rated_capacity"),
        ShowTypicalCapacity("show_battery_typical_capacity"),
        ShowCalculatedHealth("show_battery_calculated_health"),
        RemoveRestrictPlugin("remove_battery_restrict_plugin"),
        RestoreDefaultWhitelist("restore_default_battery_optimization_whitelist"),
        BlockWhitelistRestore("block_battery_optimization_whitelist_restore");

        companion object {
            val information = listOf(ShowCycleCount, ShowHealthStatus, ShowFullChargeCapacity,
                ShowRatedCapacity, ShowTypicalCapacity, ShowCalculatedHealth)
        }
    }

    fun isBatteryFeatureEnabled(context: Context, feature: BatteryFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setBatteryFeatureEnabled(context: Context, feature: BatteryFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isBatteryFeatureEnabledXposed(feature: BatteryFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class NetworkSpeedFeature(val key: String) {
        CustomRefreshInterval("systemui_network_speed_refresh_second"),
        HidePerSecond("systemui_network_speed_hide_per_second"),
        HideUnits("systemui_network_speed_hide_units"),
        SingleLine("systemui_network_speed_single_line"),
        FollowSystemFontWeight("systemui_network_speed_follow_font_weight"),
        CustomFontSize("systemui_network_speed_custom_font_size"),
        HideLowSpeed("systemui_network_speed_hide_low_speed"),
    }

    fun isNetworkSpeedFeatureEnabled(context: Context, feature: NetworkSpeedFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setNetworkSpeedFeatureEnabled(context: Context, feature: NetworkSpeedFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isNetworkSpeedFeatureEnabledXposed(feature: NetworkSpeedFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class StatusBarInteractionFeature(val key: String) {
        DoubleTapToTop("systemui_double_tap_scroll_to_top"),
        RemoveToTopWhitelist("systemui_scroll_to_top_whitelist_bypass"),
    }

    fun isStatusBarInteractionFeatureEnabled(context: Context, feature: StatusBarInteractionFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setStatusBarInteractionFeatureEnabled(context: Context, feature: StatusBarInteractionFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isStatusBarInteractionFeatureEnabledXposed(feature: StatusBarInteractionFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    private const val KEY_HIDE_DISCONNECTED_BLUETOOTH = "systemui_hide_disconnected_bluetooth"

    fun isHideDisconnectedBluetoothEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_HIDE_DISCONNECTED_BLUETOOTH, false)

    fun setHideDisconnectedBluetoothEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_HIDE_DISCONNECTED_BLUETOOTH, enabled)
    }

    fun isHideDisconnectedBluetoothEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_HIDE_DISCONNECTED_BLUETOOTH, false)

    private const val KEY_PERMANENT_CLOCK_SECONDS = "systemui_permanent_clock_seconds"

    fun isPermanentClockSecondsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_PERMANENT_CLOCK_SECONDS, false)

    fun setPermanentClockSecondsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_PERMANENT_CLOCK_SECONDS, enabled)
    }

    fun isPermanentClockSecondsEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_PERMANENT_CLOCK_SECONDS, false)

    private const val KEY_EXPRESS_NO_MINI_PROGRAM = "express_no_mini_program"

    fun isExpressNoMiniProgramEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_EXPRESS_NO_MINI_PROGRAM, false)

    fun setExpressNoMiniProgramEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_EXPRESS_NO_MINI_PROGRAM, enabled)
    }

    fun isExpressNoMiniProgramEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_EXPRESS_NO_MINI_PROGRAM, false)

    internal const val KEY_IMMERSIVE_NAVIGATION = "immersive_navigation"

    fun isImmersiveNavigationEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_IMMERSIVE_NAVIGATION, false)

    fun setImmersiveNavigationEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_IMMERSIVE_NAVIGATION, enabled)
    }

    fun isImmersiveNavigationEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_IMMERSIVE_NAVIGATION, false)

    internal const val KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH = "navigation_handle_custom_length"
    private const val KEY_NAVIGATION_HANDLE_LENGTH_DP = "navigation_handle_length_dp"
    private const val KEY_NAVIGATION_HANDLE_OPACITY = "navigation_handle_opacity"
    internal const val KEY_NAVIGATION_HANDLE_AUTO_HIDE = "navigation_handle_auto_hide"

    fun isNavigationHandleAutoHideEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_NAVIGATION_HANDLE_AUTO_HIDE, false)

    fun setNavigationHandleAutoHideEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_NAVIGATION_HANDLE_AUTO_HIDE, enabled)
    }

    fun isNavigationHandleAutoHideEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_NAVIGATION_HANDLE_AUTO_HIDE, false)

    fun isNavigationHandleCustomLengthEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH, false)

    fun setNavigationHandleCustomLengthEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH, enabled)
    }

    fun isNavigationHandleCustomLengthEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH, false)

    fun getNavigationHandleLengthDp(context: Context): Int = ImmersiveNavigationRules.normalizeLengthPreference(
        LspPreferenceStore.readInt(context, KEY_NAVIGATION_HANDLE_LENGTH_DP, ImmersiveNavigationRules.SYSTEM_DEFAULT),
    )

    fun setNavigationHandleLengthDp(context: Context, valueDp: Int) {
        val lengthDp = ImmersiveNavigationRules.normalizeLengthPreference(valueDp)
        if (!prefs(context).edit().putInt(KEY_NAVIGATION_HANDLE_LENGTH_DP, lengthDp).commitOrReport()) return
        syncReadableState(context)
    }

    fun getNavigationHandleLengthDpXposed(): Int {
        val value = HookConfigSnapshot.int(KEY_NAVIGATION_HANDLE_LENGTH_DP, ImmersiveNavigationRules.SYSTEM_DEFAULT)
            ?: runCatching {
                xposedPreferences.getInt(KEY_NAVIGATION_HANDLE_LENGTH_DP, ImmersiveNavigationRules.SYSTEM_DEFAULT)
            }.getOrDefault(ImmersiveNavigationRules.SYSTEM_DEFAULT)
        return ImmersiveNavigationRules.normalizeLengthPreference(value)
    }

    fun getNavigationHandleOpacity(context: Context): Int = ImmersiveNavigationRules.normalizeOpacity(
        LspPreferenceStore.readInt(context, KEY_NAVIGATION_HANDLE_OPACITY, ImmersiveNavigationRules.SYSTEM_DEFAULT),
    )

    fun setNavigationHandleOpacity(context: Context, value: Int) {
        val opacity = ImmersiveNavigationRules.normalizeOpacity(value)
        if (!prefs(context).edit().putInt(KEY_NAVIGATION_HANDLE_OPACITY, opacity).commitOrReport()) return
        syncReadableState(context)
    }

    fun getNavigationHandleOpacityXposed(): Int {
        val value = HookConfigSnapshot.int(KEY_NAVIGATION_HANDLE_OPACITY, ImmersiveNavigationRules.SYSTEM_DEFAULT)
            ?: runCatching {
                xposedPreferences.getInt(KEY_NAVIGATION_HANDLE_OPACITY, ImmersiveNavigationRules.SYSTEM_DEFAULT)
            }.getOrDefault(ImmersiveNavigationRules.SYSTEM_DEFAULT)
        return ImmersiveNavigationRules.normalizeOpacity(value)
    }

    internal const val KEY_FILE_MANAGER_HIDE_SECURE_ACCESS_TIP = "file_manager_hide_secure_access_tip"

    fun isFileManagerHideSecureAccessTipEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_FILE_MANAGER_HIDE_SECURE_ACCESS_TIP, false)

    fun setFileManagerHideSecureAccessTipEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_FILE_MANAGER_HIDE_SECURE_ACCESS_TIP, enabled)
    }

    fun isFileManagerHideSecureAccessTipEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_FILE_MANAGER_HIDE_SECURE_ACCESS_TIP, false)

    private const val KEY_FILE_MANAGER_NATIVE_PICKER = "file_manager_native_picker"

    fun isFileManagerNativePickerEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_FILE_MANAGER_NATIVE_PICKER, false)

    fun setFileManagerNativePickerEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_FILE_MANAGER_NATIVE_PICKER, enabled)
    }

    fun isFileManagerNativePickerEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_FILE_MANAGER_NATIVE_PICKER, false)

    /** Independent small-window options have no master gate. */
    enum class SmallWindowFeature(val key: String) {
        WhiteBar("small_window_white_bar"),
        SafeEdgeInset("small_window_safe_edge_inset"),
        HideRecents("small_window_hide_recents"),
        KeepRunning("small_window_keep_running"),
        MuteStashed("small_window_mute_stashed"),
        LandscapeRatio("small_window_landscape_ratio"),
        LargerSize("small_window_larger_size"),
        CompactCaption("small_window_compact_caption"),
        UnlimitedCount("small_window_unlimited_count"),
        UnlimitedFrameRate("small_window_unlimited_frame_rate"),
    }

    fun isSmallWindowFeatureEnabled(context: Context, feature: SmallWindowFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setSmallWindowFeatureEnabled(context: Context, feature: SmallWindowFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isSmallWindowFeatureEnabledXposed(feature: SmallWindowFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class LauncherFeature(val key: String) {
        RightmostCategories("launcher_rightmost_categories"),
        RecentMemory("launcher_recent_memory"),
        DisablePreviousTaskAutoFocus("launcher_disable_previous_task_auto_focus"),
        RecentIconAppDetails("launcher_recent_icon_app_details"),
        OldClearButton("launcher_old_clear_button"),
        HideClearButton("launcher_hide_clear_button"),
        HideShortcutBadge("launcher_hide_shortcut_badge"),
        HideWorkBadge("launcher_hide_work_badge"),
        HideCloneBadge("launcher_hide_clone_badge"),
        HideUpdateDot("launcher_hide_update_dot"),
        ColorfulNotificationDot("launcher_colorful_notification_dot"),
        NotificationDotShadow("launcher_notification_dot_shadow"),
        AllNumberBadge("launcher_all_number_badge"),
        UnlimitedFolderInput("launcher_unlimited_folder_input"),
        FolderReturnHome("launcher_folder_return_home"),
        HideFolderBackground("launcher_hide_folder_background"),
        HideFolderIndicator("launcher_hide_folder_indicator"),
        BlockFolderIndicatorTouch("launcher_block_folder_indicator_touch"),
        FreeFolder("launcher_free_folder"),
        ForceBlur("launcher_force_blur"),
        Dock("launcher_dock"),
        DockBlur("launcher_dock_blur"),
    }

    fun isLauncherFeatureEnabled(context: Context, feature: LauncherFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setLauncherFeatureEnabled(context: Context, feature: LauncherFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isLauncherFeatureEnabledXposed(feature: LauncherFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class KeyguardFeature(val key: String) {
        GestureHandle("keyguard_gesture_handle"),
        FaceAuthCapsule("keyguard_face_auth_capsule"),
        FaceTapUnlock("keyguard_face_tap_unlock"),
        FaceTapAnimation("keyguard_face_tap_animation"),
        BlockPasswordHighlight("keyguard_block_password_highlight"),
        SwipePinInput("keyguard_swipe_pin_input"),
        ShufflePinKeys("keyguard_shuffle_pin_keys"),
        HidePasswordEmergency("keyguard_hide_password_emergency"),
        AodScreenshot("keyguard_aod_screenshot"),
        ScreenOffRecording("keyguard_screen_off_recording"),
    }

    fun isKeyguardFeatureEnabled(context: Context, feature: KeyguardFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setKeyguardFeatureEnabled(context: Context, feature: KeyguardFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isKeyguardFeatureEnabledXposed(feature: KeyguardFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    /** Permission Manager features use the same API 102 preferences. */
    enum class PermissionFeature(val key: String) {
        OldAppStartDialog("permission_old_app_start_dialog"),
        AlwaysAllowAppStart("permission_always_allow_app_start"),
        AutoUnlockRestrictedSettings("permission_auto_unlock_restricted_settings"),
        DisableMaliciousAppIntercept("permission_disable_malicious_app_intercept"),
        ExportPermissionPages("permission_export_pages"),
        ExportPermissionToolbarFix("permission_export_toolbar_fix"),
        NativePermissionDialogs("permission_native_dialogs"),
    }

    fun isPermissionFeatureEnabled(context: Context, feature: PermissionFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setPermissionFeatureEnabled(context: Context, feature: PermissionFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isPermissionFeatureEnabledXposed(feature: PermissionFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class NotificationRemovalFeature(val key: String) {
        Overlay("notify_remove_overlay"),
        Vpn("notify_remove_vpn"),
        DeveloperMode("notify_remove_developer"),
        ExtremeRefreshRate("notify_remove_extreme_refresh_rate"),
        ChargingCompleted("notify_remove_charging"),
        Flashlight("notify_remove_flashlight"),
        HighBatteryConsumption("notify_remove_consumption"),
        HighPerformance("notify_remove_performance"),
        DoNotDisturb("notify_remove_dnd"),
        HotspotPowerConsumption("notify_remove_hotspot"),
        MuteNotifications("notify_remove_mute"),
        GtMode("notify_remove_gt"),
    }

    fun isNotificationRemovalEnabled(context: Context, feature: NotificationRemovalFeature): Boolean =
        LspPreferenceStore.readBoolean(context, feature.key, false)

    fun setNotificationRemovalEnabled(context: Context, feature: NotificationRemovalFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isNotificationRemovalEnabledXposed(feature: NotificationRemovalFeature): Boolean =
        LspXposedReads.boolean(feature.key, false)

    enum class InstallerFeature(val key: String, val defaultValue: Boolean = false) {
        Enabled("installer_enabled"),
        Uninstall("installer_intercept_uninstall"),
        Session("installer_intercept_session_install"),
        InterceptSystem("installer_intercept_system"),
        RemoveDefaultAppPolicy("installer_remove_default_app_policy"),
    }

    const val INSTALLER_PACKAGE = "installer_selected_package"
    const val INSTALLER_SYSTEM_PACKAGE = "installer_system_package"
    private val installerTextKeys = setOf(INSTALLER_PACKAGE, INSTALLER_SYSTEM_PACKAGE)

    fun isInstallerFeatureEnabled(context: Context, feature: InstallerFeature): Boolean =
        prefs(context).getBoolean(feature.key, feature.defaultValue)

    fun setInstallerFeatureEnabled(context: Context, feature: InstallerFeature, enabled: Boolean) {
        setSyncedBooleanPreference(context, feature.key, enabled)
    }

    fun isInstallerFeatureEnabledXposed(feature: InstallerFeature): Boolean =
        LspXposedReads.boolean(feature.key, feature.defaultValue)

    fun installerText(context: Context, key: String): String = prefs(context).getString(key, "").orEmpty()

    fun installerTextXposed(key: String): String =
        if (HookConfigSnapshot.isAvailable) HookConfigSnapshot.string(key, "").orEmpty()
        else xposedPreferences.getString(key, "").orEmpty()

    fun setInstallerText(context: Context, key: String, value: String) {
        require(key in installerTextKeys && value.length <= 8192)
        require(InstallerRoutingPolicy.validPackage(value))
        val editor = prefs(context).edit().putString(key, value.trim())
        require(editor.commit())
        syncReadableState(context)
    }

    private fun refreshSystemInstaller(context: Context) {
        runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(
                android.net.Uri.parse("content://onextbox/choice.apk"), InstallerRoutingPolicy.APK_TYPE)
            val systemPackage = context.packageManager.queryIntentActivities(intent,
                android.content.pm.PackageManager.MATCH_ALL or android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                .firstOrNull {
                    it.activityInfo.exported && it.activityInfo.enabled && it.activityInfo.applicationInfo.enabled &&
                        it.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                }?.activityInfo?.packageName.orEmpty()
            if (installerText(context, INSTALLER_SYSTEM_PACKAGE) != systemPackage) {
                setInstallerText(context, INSTALLER_SYSTEM_PACKAGE, systemPackage)
            }
        }.onFailure { HookLog.w("ONextBox-Installer", "System installer discovery failed", it) }
    }

    internal const val KEY_NATIVE_NOTIFY_ICON = "native_notify_icon_enabled"
    private const val KEY_RECENT_TASK_RADIUS = "recent_task_radius_enabled"
    private const val KEY_AOD_ENHANCE = "aod_enhance_enabled"
    private const val KEY_ASSISTANT_POWER_MODE = "assistant_power_mode"
    private const val KEY_ASSISTANT_GESTURE_CIRCLE_C17 = "assistant_gesture_circle_c17_enabled"
    private const val KEY_ASSISTANT_NATIVE_POWER = "assistant_native_power_enabled"
    private const val KEY_ASSISTANT_INTERNATIONAL_POWER_CHORD =
        "assistant_international_power_chord_enabled"
    private const val KEY_ASSISTANT_NATIVE_CIRCLE = "assistant_native_circle_enabled"
    private const val KEY_RECENT_TASK_RADIUS_DP = "recent_task_radius_dp"
    private const val KEY_AOD_INIT_DARK_BRIGHTNESS = "aod_init_dark_brightness"
    private const val KEY_AOD_INIT_BRIGHT_BRIGHTNESS = "aod_init_bright_brightness"
    private const val KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER = "aod_running_brightness_multiplier"
    private const val KEY_AOD_PANORAMIC_SUPPORT = "aod_panoramic_support"
    private const val KEY_AOD_SETTINGS_SWITCH = "aod_settings_switch"
    private const val KEY_AOD_SINGLE_CLICK_BLOCK = "aod_single_click_block"
    internal const val KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY =
        "systemui_international_network_display"
    internal const val KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR =
        "systemui_hide_mobile_roaming_indicator"
    internal const val KEY_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR =
        "systemui_hide_network_activity_indicator"
    internal const val KEY_SYSTEMUI_NATIVE_POWER_MENU = "systemui_native_power_menu"
    internal const val KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE =
        "systemui_international_notification_style"
    internal const val KEY_SYSTEMUI_FORCE_TONAL_SPOT = "systemui_force_tonal_spot"
    internal const val KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE = "systemui_monet_color_spec_mode"
    private const val KEY_SYSTEMUI_HIDE_QS_EDIT = "systemui_hide_qs_edit"
    private const val KEY_SYSTEMUI_HIDE_QS_SETTINGS = "systemui_hide_qs_settings"
    private const val KEY_SYSTEMUI_HIDE_QS_TOP_CARRIER = "systemui_hide_qs_top_carrier"
    private const val KEY_SYSTEMUI_HIDE_QS_MORE = "systemui_hide_qs_more"
    internal const val KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY = "systemui_force_native_clipboard_overlay"
    private const val KEY_SETTINGS_INTERNATIONAL = "settings_international_enabled"
    private const val KEY_SETTINGS_FORCE_APP_AUTO_START = "settings_force_app_auto_start"
    private const val KEY_SETTINGS_INTERNATIONAL_WALLET = "settings_international_wallet"
    private const val KEY_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE =
        "settings_restore_domestic_about_device"
    private const val KEY_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS =
        "settings_restore_domestic_auxiliary_functions"
    private const val KEY_SETTINGS_RESTORE_SMART_LOCK = "settings_restore_smart_lock"
    private const val KEY_SETTINGS_FORCE_GOOGLE_ENTRY = "settings_force_google_entry"
    internal const val KEY_SETTINGS_C15_ABOUT_LAYOUT = "settings_c15_about_layout"
    private const val KEY_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM = "settings_skip_special_permission_risk_confirm"
    private const val KEY_SETTINGS_RESTORE_APP_OPEN_BUTTON = "settings_restore_app_open_button"
    internal const val KEY_WALLPAPERS_RED_ONE_ENTRY = "wallpapers_red_one_entry"
    internal const val KEY_SETTINGS_UNLOCK_REFRESH_RATE = "settings_unlock_refresh_rate"
    private const val KEY_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE = "settings_disable_adaptive_refresh_rate"
    internal const val RETIRED_GLOBAL_EXTREME_REFRESH_KEY =
        "settings_force_global_extreme_refresh_rate"
    private const val KEY_GMS_REGION_RESTRICTION_BYPASS = "gms_region_restriction_bypass"
    private const val KEY_ESIM_REGION_RESTRICTION_BYPASS = "esim_region_restriction_bypass"
    private const val KEY_ESIM_CONFIRMATION_CODE_PROMPT = "esim_confirmation_code_prompt"
    private const val KEY_ESIM_REGION_RESTRICTION_OVERRIDE = "esim_region_restriction_override"
    private const val KEY_ESIM_PROFILE_LIMIT_BYPASS = "esim_profile_limit_bypass"
    private const val KEY_MOBILE_NETWORK_HIDE_AI_LINK_BOOST =
        "mobile_network_hide_ai_link_boost"
    internal const val KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE =
        "mobile_network_hide_roaming_service"
    private const val KEY_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD =
        "mobile_network_hide_high_data_sim_card"
    internal const val KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER =
        "mobile_network_hide_phone_number"
    private const val KEY_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS =
        "mobile_network_force_carrier_options"
    internal const val KEY_APP_MARKET_REGION_RESTRICTION_BYPASS =
        "app_market_region_restriction_bypass"
    internal const val KEY_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS =
        "app_market_remove_splash_recommendations"
    private const val KEY_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS =
        "app_market_remove_update_download_recommendations"
    internal const val KEY_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS =
        "app_market_remove_mine_recommendations"
    internal const val KEY_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS =
        "app_market_hide_search_home_recommendations"
    internal const val KEY_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS =
        "app_market_hide_search_result_recommendations"
    internal const val KEY_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS =
        "app_market_hide_detail_recommendations"
    private const val KEY_ATHENA_C17_SWIPE_UP_PROTECTION = "athena_c17_vpn_protection_enabled"
    private const val KEY_OK_GOOGLE_HOTWORD_COMPATIBILITY = "ok_google_hotword_compatibility_enabled"
    private const val KEY_LAUNCHER_HIDE_WIDGET_LABELS = "launcher_hide_widget_labels"
    private const val KEY_LAUNCHER_SEARCH_BAR_MODE = "launcher_taskbar_search_box"
    private const val KEY_LAUNCHER_SEARCH_COMPATIBILITY = "launcher_search_compatibility"
    internal const val SETTINGS_KEY_SETTINGS_UNLOCK_REFRESH_RATE = "oost_settings_unlock_refresh_rate"
    private const val SETTINGS_KEY_SETTINGS_FORCE_GLOBAL_EXTREME_REFRESH_RATE =
        "oost_settings_force_global_extreme_refresh_rate"

    // Missing feature preferences must never opt users into a Hook. Share these
    // defaults across UI snapshots, live readers, Hook fallbacks and explicit reset.
    private const val DEFAULT_NATIVE_NOTIFY_ICON = false
    private const val DEFAULT_ASSISTANT_INTERNATIONAL_POWER_CHORD = false
    private const val DEFAULT_RECENT_TASK_RADIUS_DP = FeatureSliderRules.SYSTEM_DEFAULT
    private const val DEFAULT_AOD_INIT_DARK_BRIGHTNESS = FeatureSliderRules.SYSTEM_DEFAULT
    private const val DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS = FeatureSliderRules.SYSTEM_DEFAULT
    private const val DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER = FeatureSliderRules.SYSTEM_DEFAULT_MULTIPLIER
    private const val DEFAULT_AOD_PANORAMIC_SUPPORT = false
    private const val DEFAULT_AOD_SETTINGS_SWITCH = false
    private const val DEFAULT_AOD_SINGLE_CLICK_BLOCK = false
    private const val DEFAULT_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY = false
    private const val DEFAULT_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR = false
    private const val DEFAULT_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR = false
    private const val DEFAULT_SYSTEMUI_NATIVE_POWER_MENU = false
    private const val DEFAULT_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE = false
    private const val DEFAULT_SYSTEMUI_FORCE_TONAL_SPOT = false
    const val SYSTEMUI_MONET_COLOR_SPEC_OFF = 0
    const val SYSTEMUI_MONET_COLOR_SPEC_2025 = 1
    const val SYSTEMUI_MONET_COLOR_SPEC_2021 = 2
    private const val DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE = SYSTEMUI_MONET_COLOR_SPEC_OFF
    private const val DEFAULT_SYSTEMUI_HIDE_QS_EDIT = false
    private const val DEFAULT_SYSTEMUI_HIDE_QS_SETTINGS = false
    private const val DEFAULT_SYSTEMUI_HIDE_QS_TOP_CARRIER = false
    private const val DEFAULT_SYSTEMUI_HIDE_QS_MORE = false
    private const val DEFAULT_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY = false
    private const val DEFAULT_SETTINGS_INTERNATIONAL = false
    private const val DEFAULT_SETTINGS_FORCE_APP_AUTO_START = false
    private const val DEFAULT_SETTINGS_INTERNATIONAL_WALLET = false
    private const val DEFAULT_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE = false
    private const val DEFAULT_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS = false
    private const val DEFAULT_SETTINGS_RESTORE_SMART_LOCK = false
    private const val DEFAULT_SETTINGS_FORCE_GOOGLE_ENTRY = false
    private const val DEFAULT_SETTINGS_C15_ABOUT_LAYOUT = false
    private const val DEFAULT_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM = false
    private const val DEFAULT_SETTINGS_RESTORE_APP_OPEN_BUTTON = false
    private const val DEFAULT_WALLPAPERS_RED_ONE_ENTRY = false
    private const val DEFAULT_SETTINGS_UNLOCK_REFRESH_RATE = false
    private const val DEFAULT_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE = false
    private const val DEFAULT_GMS_REGION_RESTRICTION_BYPASS = false
    private const val DEFAULT_ESIM_REGION_RESTRICTION_BYPASS = false
    private const val DEFAULT_ESIM_CONFIRMATION_CODE_PROMPT = false
    private const val DEFAULT_ESIM_REGION_RESTRICTION_OVERRIDE = false
    private const val DEFAULT_ESIM_PROFILE_LIMIT_BYPASS = false
    private const val DEFAULT_MOBILE_NETWORK_HIDE_AI_LINK_BOOST = false
    private const val DEFAULT_MOBILE_NETWORK_HIDE_ROAMING_SERVICE = false
    private const val DEFAULT_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD = false
    private const val DEFAULT_MOBILE_NETWORK_HIDE_PHONE_NUMBER = false
    private const val DEFAULT_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS = false
    private const val DEFAULT_APP_MARKET_REGION_RESTRICTION_BYPASS = false
    private const val DEFAULT_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS = false
    private const val DEFAULT_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS = false
    private const val DEFAULT_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS = false
    private const val DEFAULT_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS = false
    private const val DEFAULT_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS = false
    private const val DEFAULT_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS = false
    private const val DEFAULT_ATHENA_C17_SWIPE_UP_PROTECTION = false
    private const val DEFAULT_OK_GOOGLE_HOTWORD_COMPATIBILITY = false
    private const val DEFAULT_LAUNCHER_HIDE_WIDGET_LABELS = false
    const val LAUNCHER_SEARCH_BAR_MODE_OFF = 0
    const val LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL = 1
    const val LAUNCHER_SEARCH_BAR_MODE_CHINA = 2
    private const val DEFAULT_LAUNCHER_SEARCH_BAR_MODE = LAUNCHER_SEARCH_BAR_MODE_OFF
    const val ASSISTANT_POWER_MODE_NONE = -1
    const val ASSISTANT_POWER_MODE_SYSTEM_DEFAULT = 0
    private const val DEFAULT_ASSISTANT_POWER_MODE = ASSISTANT_POWER_MODE_NONE

    data class UiSnapshot(
        val nativeNotifyIconEnabled: Boolean,
        val recentTaskRadiusEnabled: Boolean,
        val recentTaskRadiusDp: Int,
        val aodEnhanceEnabled: Boolean,
        val aodInitDarkBrightness: Int,
        val aodInitBrightBrightness: Int,
        val aodRunningBrightnessMultiplier: Float,
        val aodAllDayUnlockEnabled: Boolean,
        val aodSingleClickBlockEnabled: Boolean,
        val systemUiInternationalNetworkDisplayEnabled: Boolean,
        val systemUiHideMobileRoamingIndicatorEnabled: Boolean,
        val systemUiInternationalNotificationStyleEnabled: Boolean,
        val systemUiHideQsEditEnabled: Boolean,
        val systemUiHideQsSettingsEnabled: Boolean,
        val systemUiHideQsTopCarrierEnabled: Boolean,
        val systemUiHideQsMoreEnabled: Boolean,
        val systemUiForceNativeClipboardOverlayEnabled: Boolean,
        val settingsForceGoogleEntryEnabled: Boolean,
        val gmsRegionRestrictionBypassEnabled: Boolean,
        val athenaC17SwipeUpProtectionEnabled: Boolean,
        val okGoogleHotwordCompatibilityEnabled: Boolean,
        val assistantPowerMode: Int,
        val assistantGestureCircleC17Enabled: Boolean,
        val assistantNativePowerEnabled: Boolean,
        val assistantNativeCircleEnabled: Boolean,
    )

    fun readCachedUiSnapshot(context: Context): UiSnapshot = readCachedUiSnapshot(prefs(context))

    internal fun readCachedUiSnapshot(prefs: SharedPreferences): UiSnapshot {
        return UiSnapshot(
            nativeNotifyIconEnabled = prefs.getBoolean(KEY_NATIVE_NOTIFY_ICON, DEFAULT_NATIVE_NOTIFY_ICON),
            recentTaskRadiusEnabled = prefs.getBoolean(KEY_RECENT_TASK_RADIUS, false),
            recentTaskRadiusDp = FeatureSliderRules.normalizeRadius(prefs.getInt(
                KEY_RECENT_TASK_RADIUS_DP,
                DEFAULT_RECENT_TASK_RADIUS_DP
            )),
            aodEnhanceEnabled = prefs.getBoolean(KEY_AOD_ENHANCE, false),
            aodInitDarkBrightness = FeatureSliderRules.normalizeBrightness(prefs.getInt(
                KEY_AOD_INIT_DARK_BRIGHTNESS,
                DEFAULT_AOD_INIT_DARK_BRIGHTNESS
            )),
            aodInitBrightBrightness = FeatureSliderRules.normalizeBrightness(prefs.getInt(
                KEY_AOD_INIT_BRIGHT_BRIGHTNESS,
                DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS
            )),
            aodRunningBrightnessMultiplier = FeatureSliderRules.normalizeMultiplier(prefs.getFloat(
                KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER,
                DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER
            )),
            aodAllDayUnlockEnabled = prefs.getBoolean(
                KEY_AOD_PANORAMIC_SUPPORT,
                DEFAULT_AOD_PANORAMIC_SUPPORT
            ) && prefs.getBoolean(
                KEY_AOD_SETTINGS_SWITCH,
                DEFAULT_AOD_SETTINGS_SWITCH
            ),
            aodSingleClickBlockEnabled = prefs.getBoolean(
                KEY_AOD_SINGLE_CLICK_BLOCK,
                DEFAULT_AOD_SINGLE_CLICK_BLOCK
            ),
            systemUiInternationalNetworkDisplayEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY,
                DEFAULT_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY
            ),
            systemUiHideMobileRoamingIndicatorEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR,
                DEFAULT_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR
            ),
            systemUiInternationalNotificationStyleEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE,
                DEFAULT_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE
            ),
            systemUiHideQsEditEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_HIDE_QS_EDIT,
                DEFAULT_SYSTEMUI_HIDE_QS_EDIT
            ),
            systemUiHideQsSettingsEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_HIDE_QS_SETTINGS,
                DEFAULT_SYSTEMUI_HIDE_QS_SETTINGS
            ),
            systemUiHideQsTopCarrierEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_HIDE_QS_TOP_CARRIER,
                DEFAULT_SYSTEMUI_HIDE_QS_TOP_CARRIER
            ),
            systemUiHideQsMoreEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_HIDE_QS_MORE,
                DEFAULT_SYSTEMUI_HIDE_QS_MORE
            ),
            systemUiForceNativeClipboardOverlayEnabled = prefs.getBoolean(
                KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY,
                DEFAULT_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY
            ),
            settingsForceGoogleEntryEnabled = prefs.getBoolean(
                KEY_SETTINGS_FORCE_GOOGLE_ENTRY,
                DEFAULT_SETTINGS_FORCE_GOOGLE_ENTRY
            ),
            gmsRegionRestrictionBypassEnabled = prefs.getBoolean(
                KEY_GMS_REGION_RESTRICTION_BYPASS,
                DEFAULT_GMS_REGION_RESTRICTION_BYPASS,
            ),
            athenaC17SwipeUpProtectionEnabled = prefs.getBoolean(
                KEY_ATHENA_C17_SWIPE_UP_PROTECTION,
                DEFAULT_ATHENA_C17_SWIPE_UP_PROTECTION,
            ),
            okGoogleHotwordCompatibilityEnabled = prefs.getBoolean(
                KEY_OK_GOOGLE_HOTWORD_COMPATIBILITY,
                DEFAULT_OK_GOOGLE_HOTWORD_COMPATIBILITY,
            ),
            assistantPowerMode = prefs.getInt(
                KEY_ASSISTANT_POWER_MODE,
                DEFAULT_ASSISTANT_POWER_MODE
            ).sanitizeAssistantPowerMode(),
            assistantGestureCircleC17Enabled = prefs.getBoolean(
                KEY_ASSISTANT_GESTURE_CIRCLE_C17,
                false
            ),
            assistantNativePowerEnabled = prefs.getBoolean(
                KEY_ASSISTANT_NATIVE_POWER,
                false
            ),
            assistantNativeCircleEnabled = prefs.getBoolean(
                KEY_ASSISTANT_NATIVE_CIRCLE,
                false
            ),
        )
    }

    fun readSyncedUiSnapshot(context: Context): UiSnapshot {
        return UiSnapshot(
            nativeNotifyIconEnabled = isNativeNotifyIconEnabled(context),
            recentTaskRadiusEnabled = isRecentTaskRadiusEnabled(context),
            recentTaskRadiusDp = getRecentTaskRadiusDp(context),
            aodEnhanceEnabled = isAodEnhanceEnabled(context),
            aodInitDarkBrightness = getAodInitDarkBrightness(context),
            aodInitBrightBrightness = getAodInitBrightBrightness(context),
            aodRunningBrightnessMultiplier = getAodRunningBrightnessMultiplier(context),
            aodAllDayUnlockEnabled = isAodAllDayUnlockEnabled(context),
            aodSingleClickBlockEnabled = isAodSingleClickBlockEnabled(context),
            systemUiInternationalNetworkDisplayEnabled =
                isSystemUiInternationalNetworkDisplayEnabled(context),
            systemUiHideMobileRoamingIndicatorEnabled =
                isSystemUiHideMobileRoamingIndicatorEnabled(context),
            systemUiInternationalNotificationStyleEnabled =
                isSystemUiInternationalNotificationStyleEnabled(context),
            systemUiHideQsEditEnabled = isSystemUiHideQsEditEnabled(context),
            systemUiHideQsSettingsEnabled = isSystemUiHideQsSettingsEnabled(context),
            systemUiHideQsTopCarrierEnabled = isSystemUiHideQsTopCarrierEnabled(context),
            systemUiHideQsMoreEnabled = isSystemUiHideQsMoreEnabled(context),
            systemUiForceNativeClipboardOverlayEnabled = isSystemUiForceNativeClipboardOverlayEnabled(context),
            settingsForceGoogleEntryEnabled = isSettingsForceGoogleEntryEnabled(context),
            gmsRegionRestrictionBypassEnabled = isGmsRegionRestrictionBypassEnabled(context),
            athenaC17SwipeUpProtectionEnabled = isAthenaC17SwipeUpProtectionEnabled(context),
            okGoogleHotwordCompatibilityEnabled = isOkGoogleHotwordCompatibilityEnabled(context),
            assistantPowerMode = getAssistantPowerMode(context),
            assistantGestureCircleC17Enabled = isAssistantGestureCircleC17Enabled(context),
            assistantNativePowerEnabled = isAssistantNativePowerEnabled(context),
            assistantNativeCircleEnabled = isAssistantNativeCircleEnabled(context),
        )
    }

    fun isNativeNotifyIconEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_NATIVE_NOTIFY_ICON, DEFAULT_NATIVE_NOTIFY_ICON)
    }

    fun setNativeNotifyIconEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_NATIVE_NOTIFY_ICON, enabled)
    }

    fun isRecentTaskRadiusEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_RECENT_TASK_RADIUS, false)
    }

    fun setRecentTaskRadiusEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_RECENT_TASK_RADIUS, enabled)
    }

    fun isAodEnhanceEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_AOD_ENHANCE, false)
    }

    fun setAodEnhanceEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_AOD_ENHANCE, enabled)
    }

    fun getAssistantPowerMode(context: Context): Int {
        return LspPreferenceStore.readInt(context, KEY_ASSISTANT_POWER_MODE, DEFAULT_ASSISTANT_POWER_MODE).sanitizeAssistantPowerMode()
    }

    fun setAssistantPowerMode(context: Context, mode: Int) {
        val normalized = mode.sanitizeAssistantPowerMode()
        if (!prefs(context).edit().putInt(KEY_ASSISTANT_POWER_MODE, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun isAssistantGestureCircleC17Enabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ASSISTANT_GESTURE_CIRCLE_C17, false)
    }

    fun setAssistantGestureCircleC17Enabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ASSISTANT_GESTURE_CIRCLE_C17, enabled)
    }

    fun isAssistantNativePowerEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ASSISTANT_NATIVE_POWER, false)
    }

    fun setAssistantNativePowerEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ASSISTANT_NATIVE_POWER, enabled)
    }

    fun isAssistantInternationalPowerChordEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ASSISTANT_INTERNATIONAL_POWER_CHORD, DEFAULT_ASSISTANT_INTERNATIONAL_POWER_CHORD)
    }

    fun setAssistantInternationalPowerChordEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ASSISTANT_INTERNATIONAL_POWER_CHORD, enabled)
    }

    fun isAssistantNativeCircleEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ASSISTANT_NATIVE_CIRCLE, false)
    }

    fun setAssistantNativeCircleEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ASSISTANT_NATIVE_CIRCLE, enabled)
    }

    fun getRecentTaskRadiusDp(context: Context): Int {
        return FeatureSliderRules.normalizeRadius(
            prefs(context).getInt(KEY_RECENT_TASK_RADIUS_DP, DEFAULT_RECENT_TASK_RADIUS_DP),
        )
    }

    fun setRecentTaskRadiusDp(context: Context, value: Int) {
        val normalized = FeatureSliderRules.normalizeRadius(value)
        if (!prefs(context).edit().putInt(KEY_RECENT_TASK_RADIUS_DP, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun getAodInitDarkBrightness(context: Context): Int {
        return FeatureSliderRules.normalizeBrightness(
            prefs(context).getInt(KEY_AOD_INIT_DARK_BRIGHTNESS, DEFAULT_AOD_INIT_DARK_BRIGHTNESS),
        )
    }

    fun setAodInitDarkBrightness(context: Context, value: Int) {
        val normalized = FeatureSliderRules.normalizeBrightness(value)
        if (!prefs(context).edit().putInt(KEY_AOD_INIT_DARK_BRIGHTNESS, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun getAodInitBrightBrightness(context: Context): Int {
        return FeatureSliderRules.normalizeBrightness(
            prefs(context).getInt(KEY_AOD_INIT_BRIGHT_BRIGHTNESS, DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS),
        )
    }

    fun setAodInitBrightBrightness(context: Context, value: Int) {
        val normalized = FeatureSliderRules.normalizeBrightness(value)
        if (!prefs(context).edit().putInt(KEY_AOD_INIT_BRIGHT_BRIGHTNESS, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun getAodRunningBrightnessMultiplier(context: Context): Float {
        return FeatureSliderRules.normalizeMultiplier(
            prefs(context).getFloat(
                KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER,
                DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER
            ),
        )
    }

    fun setAodRunningBrightnessMultiplier(context: Context, value: Float) {
        val normalized = FeatureSliderRules.normalizeMultiplier(value)
        if (!prefs(context).edit().putFloat(KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun isAodAllDayUnlockEnabled(context: Context): Boolean {
        val preferences = prefs(context)
        return preferences.getBoolean(KEY_AOD_PANORAMIC_SUPPORT, DEFAULT_AOD_PANORAMIC_SUPPORT) &&
            preferences.getBoolean(KEY_AOD_SETTINGS_SWITCH, DEFAULT_AOD_SETTINGS_SWITCH)
    }

    fun setAodAllDayUnlockEnabled(context: Context, enabled: Boolean) {
        // Keep both legacy keys in one transaction for existing configs and resident generations.
        if (!prefs(context).edit()
                .putBoolean(KEY_AOD_PANORAMIC_SUPPORT, enabled)
                .putBoolean(KEY_AOD_SETTINGS_SWITCH, enabled)
                .commitOrReport()
        ) return
        syncReadableState(context)
    }

    fun isAodSingleClickBlockEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_AOD_SINGLE_CLICK_BLOCK, DEFAULT_AOD_SINGLE_CLICK_BLOCK)
    }

    fun setAodSingleClickBlockEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_AOD_SINGLE_CLICK_BLOCK, enabled)
    }

    fun isSystemUiInternationalNetworkDisplayEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY, DEFAULT_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY)
    }

    fun setSystemUiInternationalNetworkDisplayEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY, enabled)
    }

    fun isSystemUiHideMobileRoamingIndicatorEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR, DEFAULT_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR)
    }

    fun setSystemUiHideMobileRoamingIndicatorEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR, enabled)
    }

    fun isSystemUiHideNetworkActivityIndicatorEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR, DEFAULT_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR)
    }

    fun setSystemUiHideNetworkActivityIndicatorEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR, enabled)
    }

    fun isSystemUiNativePowerMenuEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_NATIVE_POWER_MENU, DEFAULT_SYSTEMUI_NATIVE_POWER_MENU)
    }

    fun setSystemUiNativePowerMenuEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_NATIVE_POWER_MENU, enabled)
    }

    fun isSystemUiInternationalNotificationStyleEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE, DEFAULT_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE)
    }

    fun setSystemUiInternationalNotificationStyleEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE, enabled)
    }

    fun isSystemUiForceTonalSpotEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_FORCE_TONAL_SPOT, DEFAULT_SYSTEMUI_FORCE_TONAL_SPOT)
    }

    fun setSystemUiForceTonalSpotEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_FORCE_TONAL_SPOT, enabled)
    }

    fun getSystemUiMonetColorSpecMode(context: Context): Int {
        return LspPreferenceStore.readInt(context, KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE, DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE).sanitizeSystemUiMonetColorSpecMode()
    }

    fun setSystemUiMonetColorSpecMode(context: Context, mode: Int) {
        val normalized = mode.sanitizeSystemUiMonetColorSpecMode()
        if (!prefs(context).edit().putInt(KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun isSystemUiHideQsEditEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_QS_EDIT, DEFAULT_SYSTEMUI_HIDE_QS_EDIT)
    }

    fun setSystemUiHideQsEditEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_QS_EDIT, enabled)
    }

    fun isSystemUiHideQsSettingsEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_QS_SETTINGS, DEFAULT_SYSTEMUI_HIDE_QS_SETTINGS)
    }

    fun setSystemUiHideQsSettingsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_QS_SETTINGS, enabled)
    }

    fun isSystemUiHideQsTopCarrierEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_QS_TOP_CARRIER, DEFAULT_SYSTEMUI_HIDE_QS_TOP_CARRIER)
    }

    fun setSystemUiHideQsTopCarrierEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_QS_TOP_CARRIER, enabled)
    }

    fun isSystemUiHideQsMoreEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_HIDE_QS_MORE, DEFAULT_SYSTEMUI_HIDE_QS_MORE)
    }

    fun setSystemUiHideQsMoreEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_HIDE_QS_MORE, enabled)
    }

    fun isSystemUiForceNativeClipboardOverlayEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY, DEFAULT_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY)
    }

    fun setSystemUiForceNativeClipboardOverlayEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY, enabled)
    }

    fun isSettingsInternationalEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_INTERNATIONAL, DEFAULT_SETTINGS_INTERNATIONAL)
    }

    fun setSettingsInternationalEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_INTERNATIONAL, enabled)
    }

    fun isSettingsForceAppAutoStartEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_FORCE_APP_AUTO_START, DEFAULT_SETTINGS_FORCE_APP_AUTO_START)
    }

    fun setSettingsForceAppAutoStartEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_FORCE_APP_AUTO_START, enabled)
    }

    fun isSettingsInternationalWalletEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_INTERNATIONAL_WALLET, DEFAULT_SETTINGS_INTERNATIONAL_WALLET)
    }

    fun setSettingsInternationalWalletEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_INTERNATIONAL_WALLET, enabled)
    }

    fun isSettingsRestoreDomesticAboutDeviceEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE, DEFAULT_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE)
    }

    fun isSettingsRestoreDomesticAuxiliaryFunctionsEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS, DEFAULT_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS)
    }

    fun setSettingsRestoreDomesticAboutDeviceEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE, enabled)
    }

    fun setSettingsRestoreDomesticAuxiliaryFunctionsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS, enabled)
    }

    fun isSettingsSkipSpecialPermissionRiskConfirmEnabled(context: Context): Boolean = LspPreferenceStore.readBoolean(context, KEY_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM, DEFAULT_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM)

    fun setSettingsSkipSpecialPermissionRiskConfirmEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM, enabled)
    }

    fun isSettingsRestoreAppOpenButtonEnabled(context: Context): Boolean = LspPreferenceStore.readBoolean(context, KEY_SETTINGS_RESTORE_APP_OPEN_BUTTON, DEFAULT_SETTINGS_RESTORE_APP_OPEN_BUTTON)

    fun setSettingsRestoreAppOpenButtonEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_RESTORE_APP_OPEN_BUTTON, enabled)
    }

    fun isSettingsC15AboutLayoutEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_C15_ABOUT_LAYOUT, DEFAULT_SETTINGS_C15_ABOUT_LAYOUT)
    }

    fun setSettingsC15AboutLayoutEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_C15_ABOUT_LAYOUT, enabled)
    }

    fun isWallpapersRedOneEntryEnabled(context: Context): Boolean = LspPreferenceStore.readBoolean(context, KEY_WALLPAPERS_RED_ONE_ENTRY, DEFAULT_WALLPAPERS_RED_ONE_ENTRY)

    fun setWallpapersRedOneEntryEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_WALLPAPERS_RED_ONE_ENTRY, enabled)
    }

    fun isSettingsRefreshRateUnlocked(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_UNLOCK_REFRESH_RATE, DEFAULT_SETTINGS_UNLOCK_REFRESH_RATE)
    }

    @Synchronized
    fun setSettingsRefreshRateUnlocked(context: Context, enabled: Boolean) {
        val wasEnabled = isSettingsRefreshRateUnlocked(context)
        val initialization = if (enabled && !wasEnabled) {
            runCatching {
                SettingsRefreshRateSelectionRules.initializeOnEnable(
                    wasEnabled = wasEnabled,
                    enabled = enabled,
                    currentMode = Settings.Secure.getInt(
                        context.contentResolver, SettingsRefreshRateSelectionRules.MODE_KEY, -1,
                    ),
                    currentChoice = Settings.Secure.getInt(
                        context.contentResolver, SettingsRefreshRateSelectionRules.CHOICE_KEY, -1,
                    ),
                )
            }.getOrElse {
                ConfigSyncStatus.failed("read native refresh-rate selection")
                return
            }
        } else null
        if (!prefs(context).edit().putBoolean(KEY_SETTINGS_UNLOCK_REFRESH_RATE, enabled).commitOrReport()) return
        syncReadableState(context)
        if (!syncRefreshRateSettings(context)) return
        // Do this only on an actual off -> on transition, never at boot synchronization or
        // while disabling. Later 90/120/extreme selections remain exclusively OEM menu actions.
        if (initialization != null && isSettingsRefreshRateUnlocked(context)) {
            val commands = buildList {
                add("settings --user 0 put secure ${SettingsRefreshRateSelectionRules.CHOICE_KEY} ${initialization.choiceHertz}")
                initialization.mode?.let { mode ->
                    add("settings --user 0 put secure ${SettingsRefreshRateSelectionRules.MODE_KEY} $mode")
                }
            }
            executeSyncCommands("initialize unlocked refresh-rate selection", commands)
        }
    }

    // Only these switches still have Settings.Global observers in system_server.
    // An absent row already means off. Never materialize default values at startup.
    private fun syncRefreshRateSettings(context: Context): Boolean {
        val unlocked = isSettingsRefreshRateUnlocked(context)
        val fixed = isSettingsDisableAdaptiveRefreshRateEnabled(context)
        val commands = buildList {
            fun update(key: String, enabled: Boolean, existingOnly: Boolean = false) {
                val value = if (enabled) "1" else "0"
                val current = runCatching { Settings.Global.getString(context.contentResolver, key) }
                if (current.isSuccess) {
                    val saved = current.getOrNull()
                    if (saved == value || (saved == null && (!enabled || existingOnly))) return
                    add("settings put global $key $value")
                } else {
                    // Some ROMs allow only shell to read custom global settings.
                    val skip = if (!enabled || existingOnly) "null|$value" else value
                    add(
                        "saved=\$(settings get global $key) || exit 1\n" +
                            "case \"\$saved\" in $skip) ;; null|0|1) settings put global $key $value ;; *) exit 1 ;; esac"
                    )
                }
            }
            update(SETTINGS_KEY_SETTINGS_UNLOCK_REFRESH_RATE, unlocked)
            update(SettingsFixedRefreshRateRules.TOGGLE_KEY, fixed)
            // A previous system_server generation can still be observing this row during upgrade.
            update(SETTINGS_KEY_SETTINGS_FORCE_GLOBAL_EXTREME_REFRESH_RATE, unlocked, existingOnly = true)
        }
        return executeSyncCommands("refresh-rate settings", commands)
    }

    fun isSettingsDisableAdaptiveRefreshRateEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE,
            DEFAULT_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE)

    @Synchronized
    fun setSettingsDisableAdaptiveRefreshRateEnabled(context: Context, enabled: Boolean) {
        if (!prefs(context).edit().putBoolean(KEY_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE, enabled).commitOrReport()) return
        syncReadableState(context)
        syncRefreshRateSettings(context)
    }

    fun isSettingsRestoreSmartLockEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_RESTORE_SMART_LOCK, DEFAULT_SETTINGS_RESTORE_SMART_LOCK)
    }

    fun setSettingsRestoreSmartLockEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_RESTORE_SMART_LOCK, enabled)
    }

    fun isSettingsForceGoogleEntryEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_SETTINGS_FORCE_GOOGLE_ENTRY, DEFAULT_SETTINGS_FORCE_GOOGLE_ENTRY)
    }

    fun setSettingsForceGoogleEntryEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_SETTINGS_FORCE_GOOGLE_ENTRY, enabled)
    }

    fun isGmsRegionRestrictionBypassEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_GMS_REGION_RESTRICTION_BYPASS, DEFAULT_GMS_REGION_RESTRICTION_BYPASS)
    }

    fun setGmsRegionRestrictionBypassEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_GMS_REGION_RESTRICTION_BYPASS, enabled)
    }

    fun isEsimRegionRestrictionBypassEnabled(context: Context): Boolean {
        val enabled = LspPreferenceStore.readBoolean(context, KEY_ESIM_REGION_RESTRICTION_BYPASS, DEFAULT_ESIM_REGION_RESTRICTION_BYPASS)
        return enabled && isEsimRegionRestrictionBypassAvailable(context)
    }

    fun setEsimRegionRestrictionBypassEnabled(context: Context, enabled: Boolean) {
        val hiddenOverrideEnabled = prefs(context).getBoolean(
            KEY_ESIM_REGION_RESTRICTION_OVERRIDE,
            DEFAULT_ESIM_REGION_RESTRICTION_OVERRIDE,
        )
        val effectiveEnabled = enabled && (
            hiddenOverrideEnabled || !isEsimRegionRestrictionCountryRestricted(context)
        )
        setSyncedBooleanPreference(context, KEY_ESIM_REGION_RESTRICTION_BYPASS, effectiveEnabled)
    }

    fun isEsimRegionRestrictionBypassAvailable(context: Context): Boolean {
        return isEsimRegionRestrictionOverrideEnabled(context) ||
            !isEsimRegionRestrictionCountryRestricted(context)
    }

    fun isEsimRegionRestrictionCountryRestricted(context: Context): Boolean {
        return CurrentNetworkCountryGuard.isChina(context)
    }

    fun isEsimRegionRestrictionOverrideEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ESIM_REGION_RESTRICTION_OVERRIDE, DEFAULT_ESIM_REGION_RESTRICTION_OVERRIDE)
    }

    fun setEsimRegionRestrictionOverrideEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ESIM_REGION_RESTRICTION_OVERRIDE, enabled)
    }

    fun setEsimRegionRestrictionHiddenOverride(context: Context, enabled: Boolean) {
        if (enabled) {
            setEsimRegionRestrictionOverrideEnabled(context, true)
            setSyncedBooleanPreference(context, KEY_ESIM_REGION_RESTRICTION_BYPASS, true)
        } else {
            setEsimRegionRestrictionBypassEnabled(context, false)
            setEsimRegionRestrictionOverrideEnabled(context, false)
        }
    }

    fun isEsimConfirmationCodePromptEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ESIM_CONFIRMATION_CODE_PROMPT, isEsimRegionRestrictionBypassEnabled(context))
    }

    fun setEsimConfirmationCodePromptEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ESIM_CONFIRMATION_CODE_PROMPT, enabled)
    }

    fun isEsimProfileLimitBypassEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ESIM_PROFILE_LIMIT_BYPASS, DEFAULT_ESIM_PROFILE_LIMIT_BYPASS)
    }

    fun setEsimProfileLimitBypassEnabled(context: Context, enabled: Boolean) {
        if (enabled) LspFrameworkService.requestScopes(setOf("com.oplus.euicc", "com.android.phone"))
        setSyncedBooleanPreference(context, KEY_ESIM_PROFILE_LIMIT_BYPASS, enabled)
    }

    fun isMobileNetworkHideAiLinkBoostEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_MOBILE_NETWORK_HIDE_AI_LINK_BOOST, DEFAULT_MOBILE_NETWORK_HIDE_AI_LINK_BOOST)

    fun setMobileNetworkHideAiLinkBoostEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_MOBILE_NETWORK_HIDE_AI_LINK_BOOST, enabled)
    }

    fun isMobileNetworkHideRoamingServiceEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE, DEFAULT_MOBILE_NETWORK_HIDE_ROAMING_SERVICE)

    fun setMobileNetworkHideRoamingServiceEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE, enabled)
    }

    fun isMobileNetworkHideHighDataSimCardEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD, DEFAULT_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD)

    fun setMobileNetworkHideHighDataSimCardEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD, enabled)
    }

    fun isMobileNetworkHidePhoneNumberEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER, DEFAULT_MOBILE_NETWORK_HIDE_PHONE_NUMBER)

    fun setMobileNetworkHidePhoneNumberEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER, enabled)
    }

    fun isMobileNetworkForceCarrierOptionsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS, DEFAULT_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS)

    fun setMobileNetworkForceCarrierOptionsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS, enabled)
    }

    fun isAppMarketRegionRestrictionBypassEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_REGION_RESTRICTION_BYPASS, DEFAULT_APP_MARKET_REGION_RESTRICTION_BYPASS)

    fun setAppMarketRegionRestrictionBypassEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_REGION_RESTRICTION_BYPASS, enabled)
    }

    fun isAppMarketRemoveSplashRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS, DEFAULT_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS)

    fun setAppMarketRemoveSplashRecommendationsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS, enabled)
    }

    fun isAppMarketRemoveUpdateDownloadRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS, DEFAULT_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS)

    fun setAppMarketRemoveUpdateDownloadRecommendationsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS, enabled)
    }

    fun isAppMarketRemoveMineRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS, DEFAULT_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS)

    fun setAppMarketRemoveMineRecommendationsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS, enabled)
    }

    fun isAppMarketHideSearchHomeRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS, DEFAULT_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS)

    fun setAppMarketHideSearchHomeRecommendationsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS, enabled)
    }

    fun isAppMarketHideSearchResultRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS, DEFAULT_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS)

    fun setAppMarketHideSearchResultRecommendationsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS, enabled)
    }

    fun isAppMarketHideDetailRecommendationsEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS, DEFAULT_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS)

    fun setAppMarketHideDetailRecommendationsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS, enabled)
    }

    /** Unified UI state backed by the existing per-surface switches for hook compatibility. */
    fun isAppMarketSimplifyRecommendationsEnabled(context: Context): Boolean =
        isAppMarketRemoveSplashRecommendationsEnabled(context) ||
            isAppMarketRemoveUpdateDownloadRecommendationsEnabled(context) ||
            isAppMarketRemoveMineRecommendationsEnabled(context) ||
            isAppMarketHideSearchHomeRecommendationsEnabled(context) ||
            isAppMarketHideSearchResultRecommendationsEnabled(context) ||
            isAppMarketHideDetailRecommendationsEnabled(context)

    fun setAppMarketSimplifyRecommendationsEnabled(context: Context, enabled: Boolean) {
        setAppMarketRemoveSplashRecommendationsEnabled(context, enabled)
        setAppMarketRemoveUpdateDownloadRecommendationsEnabled(context, enabled)
        setAppMarketRemoveMineRecommendationsEnabled(context, enabled)
        setAppMarketHideSearchHomeRecommendationsEnabled(context, enabled)
        setAppMarketHideSearchResultRecommendationsEnabled(context, enabled)
        setAppMarketHideDetailRecommendationsEnabled(context, enabled)
    }

    fun isAthenaC17SwipeUpProtectionEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_ATHENA_C17_SWIPE_UP_PROTECTION, DEFAULT_ATHENA_C17_SWIPE_UP_PROTECTION)
    }

    fun setAthenaC17SwipeUpProtectionEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_ATHENA_C17_SWIPE_UP_PROTECTION, enabled)
    }

    fun isOkGoogleHotwordCompatibilityEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_OK_GOOGLE_HOTWORD_COMPATIBILITY, DEFAULT_OK_GOOGLE_HOTWORD_COMPATIBILITY)
    }

    fun setOkGoogleHotwordCompatibilityEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_OK_GOOGLE_HOTWORD_COMPATIBILITY, enabled)
    }

    fun isLauncherHideWidgetLabelsEnabled(context: Context): Boolean {
        return LspPreferenceStore.readBoolean(context, KEY_LAUNCHER_HIDE_WIDGET_LABELS, DEFAULT_LAUNCHER_HIDE_WIDGET_LABELS)
    }

    fun setLauncherHideWidgetLabelsEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_LAUNCHER_HIDE_WIDGET_LABELS, enabled)
    }

    fun getLauncherSearchBarMode(context: Context): Int {
        val preferences = prefs(context)
        val stored = preferences.all[KEY_LAUNCHER_SEARCH_BAR_MODE]
        val mode = launcherSearchBarModeValue(stored).sanitizeLauncherSearchBarMode()
        // Migrate the old Boolean setting to a three-state mode.
        if (stored is Boolean && preferences.edit()
                .putInt(KEY_LAUNCHER_SEARCH_BAR_MODE, mode).commitOrReport()
        ) {
            syncReadableState(context)
        }
        return mode
    }

    fun setLauncherSearchBarMode(context: Context, mode: Int) {
        val normalized = mode.sanitizeLauncherSearchBarMode()
        if (!prefs(context).edit().putInt(KEY_LAUNCHER_SEARCH_BAR_MODE, normalized).commitOrReport()) return
        syncReadableState(context)
    }

    fun isLauncherSearchCompatibilityEnabled(context: Context): Boolean =
        LspPreferenceStore.readBoolean(context, KEY_LAUNCHER_SEARCH_COMPATIBILITY, false)

    fun setLauncherSearchCompatibilityEnabled(context: Context, enabled: Boolean) {
        setSyncedBooleanPreference(context, KEY_LAUNCHER_SEARCH_COMPATIBILITY, enabled)
    }

    @Synchronized
    fun resetToDefaults(context: Context): Boolean {
        com.mi.onextbox.boot.DisplayDensity.restore(context)
        require(prefs(context).edit().clear().commit()) {
            "Failed to clear $PREFS_NAME"
        }

        // Clear system_server state even if a later feature reset requires an unavailable service.
        val refreshRateSynced = syncRefreshRateSettings(context)
        SideKeySettings.save(context, false, SideKeyConfig())
        setImmersiveNavigationEnabled(context, false)
        setNavigationHandleCustomLengthEnabled(context, false)
        setNavigationHandleLengthDp(context, ImmersiveNavigationRules.SYSTEM_DEFAULT)
        setNavigationHandleOpacity(context, ImmersiveNavigationRules.SYSTEM_DEFAULT)
        setNavigationHandleAutoHideEnabled(context, false)
        setSettingsTitleCollapsedEnabled(context, false)
        CouiDividerSettings.setEnabled(context, false)
        SoftLightGlassSettings.setEnabled(context, false)
        SettingsAppearanceSettings.setEnabled(context, SettingsAppearanceSettings.TITLE_LOCK, false)
        CameraGallerySettings.set(context, false)
        NativeFiveGaSettings.setEnabled(context, false)
        ScreenTranslationSettings.keys.forEach { ScreenTranslationSettings.set(context, it, false) }
        SmartSidebarSettings.keys.forEach { SmartSidebarSettings.set(context, it, false) }
        InstallerCleanupSettings.reset(context)
        SettingsAppearanceSettings.setEnabled(context, SettingsAppearanceSettings.ACCOUNT_SIZE, false)
        SettingsAppearanceSettings.setPercent(context, SettingsAppearanceSettings.DEFAULT_PERCENT)
        setSettingsAppInfoCardEnabled(context, false)
        setSystemRootDetectionBlocked(context, false)
        setExpressNoMiniProgramEnabled(context, false)
        setFluidCloudBatteryEnabled(context, false)
        setFluidCloudMaterialEnabled(context, false)
        FluidCloudRecentsSettings.setEnabled(context, false)
        StatusBarKeepSettings.setEnabled(context, false)
        setRoundNotificationClearButtonEnabled(context, false)
        setAospBackPanelEnabled(context, false)
        BackGestureSettings.reset(context)
        AospVolumeSettings.reset(context)
        VolumeSafetyWarningSettings.set(context, false)
        ScreenCaptureSettings.set(context, false)
        LargeNetworkTypeSettings.set(context, false)
        LargeNetworkTypeSettings.setSystemFont(context, false)
        LargeNetworkTypeSettings.setBold(context, false)
        LargeNetworkTypeSettings.setArtwork(context, false)
        LargeNetworkTypeSettings.setLte(context, false)
        LargeNetworkTypeSettings.setPosition(context, LargeNetworkPositionRules.RIGHT)
        setHideDisconnectedBluetoothEnabled(context, false)
        NetworkSpeedFeature.entries.forEach { setNetworkSpeedFeatureEnabled(context, it, false) }
        StatusBarInteractionFeature.entries.forEach { setStatusBarInteractionFeatureEnabled(context, it, false) }
        BatteryFeature.entries.forEach { setBatteryFeatureEnabled(context, it, false) }
        TrafficFeature.entries.forEach { setTrafficFeatureEnabled(context, it, false) }
        setPermanentClockSecondsEnabled(context, false)
        ClockPeriodSettings.setEnabled(context, false)
        ClockPeriodSettings.setCompact(context, false)
        ClockPeriodSettings.setTabularDigits(context, false)
        ClockPeriodSettings.setShade(context, false)
        ClockPeriodSettings.setSecondsLocked(context, false)
        SmallWindowFeature.entries.forEach { setSmallWindowFeatureEnabled(context, it, false) }
        LauncherFeature.entries.forEach { setLauncherFeatureEnabled(context, it, false) }
        KeyguardFeature.entries.forEach { setKeyguardFeatureEnabled(context, it, false) }
        PermissionFeature.entries.forEach { setPermissionFeatureEnabled(context, it, false) }
        NotificationRemovalFeature.entries.forEach { setNotificationRemovalEnabled(context, it, false) }
        InstallerFeature.entries.forEach { setInstallerFeatureEnabled(context, it, it.defaultValue) }
        setNativeNotifyIconEnabled(context, DEFAULT_NATIVE_NOTIFY_ICON)
        setRecentTaskRadiusEnabled(context, false)
        setAodEnhanceEnabled(context, false)
        setAssistantPowerMode(context, DEFAULT_ASSISTANT_POWER_MODE)
        setAssistantGestureCircleC17Enabled(context, false)
        setAssistantNativePowerEnabled(context, false)
        setAssistantInternationalPowerChordEnabled(context, DEFAULT_ASSISTANT_INTERNATIONAL_POWER_CHORD)
        setAssistantNativeCircleEnabled(context, false)
        setRecentTaskRadiusDp(context, DEFAULT_RECENT_TASK_RADIUS_DP)
        setAodInitDarkBrightness(context, DEFAULT_AOD_INIT_DARK_BRIGHTNESS)
        setAodInitBrightBrightness(context, DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS)
        setAodRunningBrightnessMultiplier(context, DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER)
        setAodAllDayUnlockEnabled(context, DEFAULT_AOD_PANORAMIC_SUPPORT)
        setAodSingleClickBlockEnabled(context, DEFAULT_AOD_SINGLE_CLICK_BLOCK)
        setSystemUiInternationalNetworkDisplayEnabled(
            context,
            DEFAULT_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY,
        )
        setSystemUiHideMobileRoamingIndicatorEnabled(
            context,
            DEFAULT_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR,
        )
        setSystemUiHideNetworkActivityIndicatorEnabled(
            context,
            DEFAULT_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR,
        )
        setSystemUiNativePowerMenuEnabled(
            context,
            DEFAULT_SYSTEMUI_NATIVE_POWER_MENU,
        )
        setSystemUiInternationalNotificationStyleEnabled(
            context,
            DEFAULT_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE,
        )
        setSystemUiForceTonalSpotEnabled(context, DEFAULT_SYSTEMUI_FORCE_TONAL_SPOT)
        setSystemUiMonetColorSpecMode(context, DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE)
        setSystemUiHideQsEditEnabled(context, DEFAULT_SYSTEMUI_HIDE_QS_EDIT)
        setSystemUiHideQsSettingsEnabled(context, DEFAULT_SYSTEMUI_HIDE_QS_SETTINGS)
        setSystemUiHideQsTopCarrierEnabled(context, DEFAULT_SYSTEMUI_HIDE_QS_TOP_CARRIER)
        setSystemUiHideQsMoreEnabled(context, DEFAULT_SYSTEMUI_HIDE_QS_MORE)
        setSystemUiForceNativeClipboardOverlayEnabled(
            context,
            DEFAULT_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY,
        )
        setSettingsInternationalEnabled(context, DEFAULT_SETTINGS_INTERNATIONAL)
        setSettingsForceAppAutoStartEnabled(context, DEFAULT_SETTINGS_FORCE_APP_AUTO_START)
        setSettingsInternationalWalletEnabled(context, DEFAULT_SETTINGS_INTERNATIONAL_WALLET)
        setSettingsRestoreDomesticAboutDeviceEnabled(
            context,
            DEFAULT_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE,
        )
        setSettingsRestoreDomesticAuxiliaryFunctionsEnabled(
            context,
            DEFAULT_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS,
        )
        setSettingsC15AboutLayoutEnabled(context, DEFAULT_SETTINGS_C15_ABOUT_LAYOUT)
        setSettingsSkipSpecialPermissionRiskConfirmEnabled(context, DEFAULT_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM)
        setSettingsRestoreAppOpenButtonEnabled(context, DEFAULT_SETTINGS_RESTORE_APP_OPEN_BUTTON)
        setWallpapersRedOneEntryEnabled(context, DEFAULT_WALLPAPERS_RED_ONE_ENTRY)
        setSettingsRestoreSmartLockEnabled(context, DEFAULT_SETTINGS_RESTORE_SMART_LOCK)
        setSettingsForceGoogleEntryEnabled(context, DEFAULT_SETTINGS_FORCE_GOOGLE_ENTRY)
        setGmsRegionRestrictionBypassEnabled(context, DEFAULT_GMS_REGION_RESTRICTION_BYPASS)
        setEsimRegionRestrictionBypassEnabled(context, DEFAULT_ESIM_REGION_RESTRICTION_BYPASS)
        setEsimConfirmationCodePromptEnabled(context, DEFAULT_ESIM_CONFIRMATION_CODE_PROMPT)
        setEsimProfileLimitBypassEnabled(context, DEFAULT_ESIM_PROFILE_LIMIT_BYPASS)
        setEsimRegionRestrictionOverrideEnabled(
            context,
            DEFAULT_ESIM_REGION_RESTRICTION_OVERRIDE,
        )
        setMobileNetworkHideAiLinkBoostEnabled(
            context,
            DEFAULT_MOBILE_NETWORK_HIDE_AI_LINK_BOOST,
        )
        setMobileNetworkHideRoamingServiceEnabled(
            context,
            DEFAULT_MOBILE_NETWORK_HIDE_ROAMING_SERVICE,
        )
        setMobileNetworkHideHighDataSimCardEnabled(
            context,
            DEFAULT_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD,
        )
        setMobileNetworkHidePhoneNumberEnabled(
            context,
            DEFAULT_MOBILE_NETWORK_HIDE_PHONE_NUMBER,
        )
        setMobileNetworkForceCarrierOptionsEnabled(
            context,
            DEFAULT_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS,
        )
        setAppMarketRegionRestrictionBypassEnabled(
            context,
            DEFAULT_APP_MARKET_REGION_RESTRICTION_BYPASS,
        )
        setAppMarketRemoveSplashRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS,
        )
        setAppMarketRemoveUpdateDownloadRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS,
        )
        setAppMarketRemoveMineRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS,
        )
        setAppMarketHideSearchHomeRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS,
        )
        setAppMarketHideSearchResultRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS,
        )
        setAppMarketHideDetailRecommendationsEnabled(
            context,
            DEFAULT_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS,
        )
        setFileManagerHideSecureAccessTipEnabled(context, false)
        setFileManagerNativePickerEnabled(context, false)
        DefaultFileManagerSettings.setEnabled(context, false)
        KeyboardFeatureSettings.reset(context)
        setAthenaC17SwipeUpProtectionEnabled(
            context,
            DEFAULT_ATHENA_C17_SWIPE_UP_PROTECTION,
        )
        setOkGoogleHotwordCompatibilityEnabled(context, DEFAULT_OK_GOOGLE_HOTWORD_COMPATIBILITY)
        setLauncherHideWidgetLabelsEnabled(context, DEFAULT_LAUNCHER_HIDE_WIDGET_LABELS)
        setLauncherSearchBarMode(context, DEFAULT_LAUNCHER_SEARCH_BAR_MODE)
        setLauncherSearchCompatibilityEnabled(context, false)
        syncReadableState(context)
        return refreshRateSynced
    }

    @Synchronized
    fun syncTogglesForBoot(context: Context): Boolean {
        getLauncherSearchBarMode(context) // Migrate the old Boolean setting on upgrade.
        refreshSystemInstaller(context)
        syncReadableState(context)
        return syncRefreshRateSettings(context)
    }

    fun syncReadableState(context: Context) {
        ModernXposedPreferenceSync.syncNow(context)
    }

    fun isNativeNotifyIconEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_NATIVE_NOTIFY_ICON, DEFAULT_NATIVE_NOTIFY_ICON)

    fun isRecentTaskRadiusEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_RECENT_TASK_RADIUS, false)

    fun isAodEnhanceEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_AOD_ENHANCE, false)

    fun getAssistantPowerModeXposed(): Int {
        HookConfigSnapshot.int(KEY_ASSISTANT_POWER_MODE, DEFAULT_ASSISTANT_POWER_MODE)?.let {
            return it.sanitizeAssistantPowerMode()
        }
        return runCatching {
            val prefs = xposedPreferences
            prefs.getInt(KEY_ASSISTANT_POWER_MODE, DEFAULT_ASSISTANT_POWER_MODE)
        }.getOrDefault(DEFAULT_ASSISTANT_POWER_MODE).sanitizeAssistantPowerMode()
    }

    fun isAssistantGestureCircleC17EnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ASSISTANT_GESTURE_CIRCLE_C17, false)

    fun isAssistantNativePowerEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ASSISTANT_NATIVE_POWER, false)

    fun isAssistantInternationalPowerChordEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ASSISTANT_INTERNATIONAL_POWER_CHORD, DEFAULT_ASSISTANT_INTERNATIONAL_POWER_CHORD)

    fun isAssistantNativeCircleEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ASSISTANT_NATIVE_CIRCLE, false)

    fun getRecentTaskRadiusDpXposed(): Float {
        HookConfigSnapshot.int(KEY_RECENT_TASK_RADIUS_DP, DEFAULT_RECENT_TASK_RADIUS_DP)?.let {
            return FeatureSliderRules.normalizeRadius(it.toFloat())
        }
        return FeatureSliderRules.normalizeRadius(runCatching {
            val prefs = xposedPreferences
            prefs.getInt(KEY_RECENT_TASK_RADIUS_DP, DEFAULT_RECENT_TASK_RADIUS_DP).toFloat()
        }.getOrDefault(DEFAULT_RECENT_TASK_RADIUS_DP.toFloat()))
    }

    fun getAodInitDarkBrightnessXposed(): Int {
        HookConfigSnapshot.int(KEY_AOD_INIT_DARK_BRIGHTNESS, DEFAULT_AOD_INIT_DARK_BRIGHTNESS)?.let {
            return FeatureSliderRules.normalizeBrightness(it)
        }
        return FeatureSliderRules.normalizeBrightness(runCatching {
            val prefs = xposedPreferences
            prefs.getInt(KEY_AOD_INIT_DARK_BRIGHTNESS, DEFAULT_AOD_INIT_DARK_BRIGHTNESS)
        }.getOrDefault(DEFAULT_AOD_INIT_DARK_BRIGHTNESS))
    }

    fun getAodInitBrightBrightnessXposed(): Int {
        HookConfigSnapshot.int(KEY_AOD_INIT_BRIGHT_BRIGHTNESS, DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS)?.let {
            return FeatureSliderRules.normalizeBrightness(it)
        }
        return FeatureSliderRules.normalizeBrightness(runCatching {
            val prefs = xposedPreferences
            prefs.getInt(KEY_AOD_INIT_BRIGHT_BRIGHTNESS, DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS)
        }.getOrDefault(DEFAULT_AOD_INIT_BRIGHT_BRIGHTNESS))
    }

    fun getAodRunningBrightnessMultiplierXposed(): Float {
        HookConfigSnapshot.float(
            KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER,
            DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER,
        )?.let { return FeatureSliderRules.normalizeMultiplier(it) }
        return FeatureSliderRules.normalizeMultiplier(runCatching {
            val prefs = xposedPreferences
            prefs.getFloat(
                KEY_AOD_RUNNING_BRIGHTNESS_MULTIPLIER,
                DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER
            )
        }.getOrDefault(DEFAULT_AOD_RUNNING_BRIGHTNESS_MULTIPLIER))
    }

    fun isAodAllDayUnlockEnabledXposed(): Boolean {
        return readAodPanoramicSupportEnabledXposed() && readAodSettingsSupportEnabledXposed()
    }

    private fun readAodPanoramicSupportEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_AOD_PANORAMIC_SUPPORT, DEFAULT_AOD_PANORAMIC_SUPPORT)

    private fun readAodSettingsSupportEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_AOD_SETTINGS_SWITCH, DEFAULT_AOD_SETTINGS_SWITCH)

    fun isAodSingleClickBlockEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_AOD_SINGLE_CLICK_BLOCK, DEFAULT_AOD_SINGLE_CLICK_BLOCK)

    fun isSystemUiInternationalNetworkDisplayEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY,
            DEFAULT_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY,
        )

    fun isSystemUiHideMobileRoamingIndicatorEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR,
            DEFAULT_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR,
        )

    fun isSystemUiHideNetworkActivityIndicatorEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR,
            DEFAULT_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR,
        )

    fun isSystemUiNativePowerMenuEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_NATIVE_POWER_MENU, DEFAULT_SYSTEMUI_NATIVE_POWER_MENU)

    fun isSystemUiInternationalNotificationStyleEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE,
            DEFAULT_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE,
        )

    fun isSystemUiForceTonalSpotEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_FORCE_TONAL_SPOT, DEFAULT_SYSTEMUI_FORCE_TONAL_SPOT)

    fun getSystemUiMonetColorSpecModeXposed(): Int {
        HookConfigSnapshot.int(
            KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE,
            DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE,
        )?.let { return it.sanitizeSystemUiMonetColorSpecMode() }
        return runCatching {
            xposedPreferences.getInt(
                KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE,
                DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE,
            )
        }.getOrDefault(DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE)
            .sanitizeSystemUiMonetColorSpecMode()
    }

    fun isSystemUiHideQsEditEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_HIDE_QS_EDIT, DEFAULT_SYSTEMUI_HIDE_QS_EDIT)

    fun isSystemUiHideQsSettingsEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_HIDE_QS_SETTINGS, DEFAULT_SYSTEMUI_HIDE_QS_SETTINGS)

    fun isSystemUiHideQsTopCarrierEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_HIDE_QS_TOP_CARRIER, DEFAULT_SYSTEMUI_HIDE_QS_TOP_CARRIER)

    fun isSystemUiHideQsMoreEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SYSTEMUI_HIDE_QS_MORE, DEFAULT_SYSTEMUI_HIDE_QS_MORE)

    fun isSystemUiForceNativeClipboardOverlayEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY,
            DEFAULT_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY,
        )

    fun isSettingsForceGoogleEntryEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_FORCE_GOOGLE_ENTRY, DEFAULT_SETTINGS_FORCE_GOOGLE_ENTRY)

    fun isSettingsForceAppAutoStartEnabledXposed(): Boolean {
        return isSettingsInternationalEnabledXposed() && LspXposedReads.boolean(KEY_SETTINGS_FORCE_APP_AUTO_START, DEFAULT_SETTINGS_FORCE_APP_AUTO_START)
    }

    fun isSettingsInternationalWalletEnabledXposed(): Boolean {
        return isSettingsInternationalEnabledXposed() && LspXposedReads.boolean(KEY_SETTINGS_INTERNATIONAL_WALLET, DEFAULT_SETTINGS_INTERNATIONAL_WALLET)
    }

    fun isSettingsRestoreDomesticAboutDeviceEnabledXposed(): Boolean {
        return isSettingsInternationalEnabledXposed() && LspXposedReads.boolean(
            KEY_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE,
            DEFAULT_SETTINGS_RESTORE_DOMESTIC_ABOUT_DEVICE,
        )
    }

    fun isSettingsRestoreDomesticAuxiliaryFunctionsEnabledXposed(): Boolean {
        return isSettingsInternationalEnabledXposed() && LspXposedReads.boolean(
            KEY_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS,
            DEFAULT_SETTINGS_RESTORE_DOMESTIC_AUXILIARY_FUNCTIONS,
        )
    }

    fun isSettingsSkipSpecialPermissionRiskConfirmEnabledXposed(): Boolean = LspXposedReads.boolean(
            KEY_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM,
            DEFAULT_SETTINGS_SKIP_SPECIAL_PERMISSION_RISK_CONFIRM,
        )

    fun isSettingsRestoreAppOpenButtonEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_RESTORE_APP_OPEN_BUTTON, DEFAULT_SETTINGS_RESTORE_APP_OPEN_BUTTON)

    fun isSettingsC15AboutLayoutEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_C15_ABOUT_LAYOUT, DEFAULT_SETTINGS_C15_ABOUT_LAYOUT)

    fun isWallpapersRedOneEntryEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_WALLPAPERS_RED_ONE_ENTRY, DEFAULT_WALLPAPERS_RED_ONE_ENTRY)

    fun isSettingsRefreshRateUnlockedXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_UNLOCK_REFRESH_RATE, DEFAULT_SETTINGS_UNLOCK_REFRESH_RATE)

    fun isSettingsDisableAdaptiveRefreshRateEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE, DEFAULT_SETTINGS_DISABLE_ADAPTIVE_REFRESH_RATE)

    fun isSettingsRestoreSmartLockEnabledXposed(): Boolean {
        return isSettingsInternationalEnabledXposed() && LspXposedReads.boolean(KEY_SETTINGS_RESTORE_SMART_LOCK, DEFAULT_SETTINGS_RESTORE_SMART_LOCK)
    }

    fun isSettingsInternationalEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_SETTINGS_INTERNATIONAL, DEFAULT_SETTINGS_INTERNATIONAL)

    fun isGmsRegionRestrictionBypassEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_GMS_REGION_RESTRICTION_BYPASS, DEFAULT_GMS_REGION_RESTRICTION_BYPASS)

    fun isEsimRegionRestrictionBypassEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ESIM_REGION_RESTRICTION_BYPASS, DEFAULT_ESIM_REGION_RESTRICTION_BYPASS)

    fun isEsimConfirmationCodePromptEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_ESIM_CONFIRMATION_CODE_PROMPT,
            // Older builds coupled the prompt to region bypass. Use that value only as the
            // migration default; once this setting is written it is fully independent.
            isEsimRegionRestrictionBypassEnabledXposed(),
        )

    fun isEsimRegionRestrictionOverrideEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ESIM_REGION_RESTRICTION_OVERRIDE, DEFAULT_ESIM_REGION_RESTRICTION_OVERRIDE)

    fun isEsimProfileLimitBypassEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ESIM_PROFILE_LIMIT_BYPASS, DEFAULT_ESIM_PROFILE_LIMIT_BYPASS)

    fun isMobileNetworkHideAiLinkBoostEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_MOBILE_NETWORK_HIDE_AI_LINK_BOOST, DEFAULT_MOBILE_NETWORK_HIDE_AI_LINK_BOOST)

    fun isMobileNetworkHideRoamingServiceEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE, DEFAULT_MOBILE_NETWORK_HIDE_ROAMING_SERVICE)

    fun isMobileNetworkHideHighDataSimCardEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD,
            DEFAULT_MOBILE_NETWORK_HIDE_HIGH_DATA_SIM_CARD,
        )

    fun isMobileNetworkHidePhoneNumberEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER, DEFAULT_MOBILE_NETWORK_HIDE_PHONE_NUMBER)

    fun isMobileNetworkForceCarrierOptionsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS,
            DEFAULT_MOBILE_NETWORK_FORCE_CARRIER_OPTIONS,
        )

    fun isAppMarketRegionRestrictionBypassEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_REGION_RESTRICTION_BYPASS,
            DEFAULT_APP_MARKET_REGION_RESTRICTION_BYPASS,
        )

    fun isAppMarketRemoveSplashRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_REMOVE_SPLASH_RECOMMENDATIONS,
        )

    fun isAppMarketRemoveUpdateDownloadRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_REMOVE_UPDATE_DOWNLOAD_RECOMMENDATIONS,
        )

    fun isAppMarketRemoveMineRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_REMOVE_MINE_RECOMMENDATIONS,
        )

    fun isAppMarketHideSearchHomeRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_HIDE_SEARCH_HOME_RECOMMENDATIONS,
        )

    fun isAppMarketHideSearchResultRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_HIDE_SEARCH_RESULT_RECOMMENDATIONS,
        )

    fun isAppMarketHideDetailRecommendationsEnabledXposed(): Boolean =
        LspXposedReads.boolean(
            KEY_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS,
            DEFAULT_APP_MARKET_HIDE_DETAIL_RECOMMENDATIONS,
        )

    fun isAthenaC17SwipeUpProtectionEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_ATHENA_C17_SWIPE_UP_PROTECTION, DEFAULT_ATHENA_C17_SWIPE_UP_PROTECTION)

    fun isOkGoogleHotwordCompatibilityEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_OK_GOOGLE_HOTWORD_COMPATIBILITY, DEFAULT_OK_GOOGLE_HOTWORD_COMPATIBILITY)

    fun isLauncherHideWidgetLabelsEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_LAUNCHER_HIDE_WIDGET_LABELS, DEFAULT_LAUNCHER_HIDE_WIDGET_LABELS)

    fun getLauncherSearchBarModeXposed(): Int {
        HookConfigSnapshot.int(KEY_LAUNCHER_SEARCH_BAR_MODE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }
            ?.let { return it.sanitizeLauncherSearchBarMode() }
        return runCatching {
            xposedPreferences.getInt(
                KEY_LAUNCHER_SEARCH_BAR_MODE,
                DEFAULT_LAUNCHER_SEARCH_BAR_MODE,
            )
        }.getOrDefault(DEFAULT_LAUNCHER_SEARCH_BAR_MODE).sanitizeLauncherSearchBarMode()
    }

    fun isLauncherSearchCompatibilityEnabledXposed(): Boolean =
        LspXposedReads.boolean(KEY_LAUNCHER_SEARCH_COMPATIBILITY, false)

    internal fun setSyncedBooleanPreference(context: Context, prefsKey: String, enabled: Boolean) {
        if (!prefs(context).edit().putBoolean(prefsKey, enabled).commitOrReport()) return
        syncReadableState(context)
    }

    private fun Int.sanitizeAssistantPowerMode(): Int {
        return when (this) {
            ASSISTANT_POWER_MODE_NONE,
            ASSISTANT_POWER_MODE_SYSTEM_DEFAULT -> this
            else -> DEFAULT_ASSISTANT_POWER_MODE
        }
    }

    private fun Int.sanitizeLauncherSearchBarMode(): Int {
        return when (this) {
            LAUNCHER_SEARCH_BAR_MODE_OFF,
            LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL,
            LAUNCHER_SEARCH_BAR_MODE_CHINA -> this
            else -> DEFAULT_LAUNCHER_SEARCH_BAR_MODE
        }
    }

    private fun Int.sanitizeSystemUiMonetColorSpecMode(): Int {
        return when (this) {
            SYSTEMUI_MONET_COLOR_SPEC_OFF,
            SYSTEMUI_MONET_COLOR_SPEC_2025,
            SYSTEMUI_MONET_COLOR_SPEC_2021 -> this
            else -> DEFAULT_SYSTEMUI_MONET_COLOR_SPEC_MODE
        }
    }

    private fun executeSyncCommands(tag: String, commands: List<String>): Boolean = LspMirrorCommands.execute(tag, commands)
}
