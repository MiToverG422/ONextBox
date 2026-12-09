package com.mi.onextbox.ui.screens

import com.mi.onextbox.ui.common.FeatureCatalogPreference
import android.content.Context
import com.mi.onextbox.R
import com.mi.onextbox.lsp.*
import com.mi.onextbox.errors.AppErrorTrackingSettings
import com.mi.onextbox.ui.common.queryLauncherLayoutUnlocked
import com.mi.onextbox.ui.common.queryPermissionMonitorVisibility

/** Explicit configuration inventory. Never treat configuration as proof of Hook success. */
internal object EnabledFeatureCatalog {
    data class Entry(
        val title: Int,
        val page: FeaturePageMode,
        val parents: Set<Int> = emptySet(),
        val excludes: Set<Int> = emptySet(),
        val read: suspend (Context) -> Boolean,
    )
    val entries = AospFeatureDefinitions.all.map { it.catalogEntry() } + MediaUnlockFeatureDefinitions.all.map { it.catalogEntry() } + KeyboardPictorialSettings.options.map { option ->
        Entry(option.title, if (option.key.startsWith("keyboard_")) FeaturePageMode.Keyboard else FeaturePageMode.Pictorial) { context -> KeyboardPictorialSettings.enabled(context, option.key) }
    } + BrowserSettings.options.map { option ->
        Entry(option.title, FeaturePageMode.Browser) { context -> BrowserSettings.enabled(context, option.key) }
    } + AppMarketCleanupSettings.options.map { option ->
        Entry(option.title, FeaturePageMode.AppMarket) { context -> AppMarketCleanupSettings.enabled(context, option.key) }
    } + SystemExtrasSettings.options.map { option ->
        Entry(option.title, systemExtrasPage(option.pkg)) { context -> SystemExtrasSettings.enabled(context, option.key) }
    } + listOf(
        Entry(R.string.coui_hide_dividers_title, FeaturePageMode.Coui) { CouiDividerSettings.enabled(it) },
        Entry(R.string.display_density_title, FeaturePageMode.AndroidSystem) { com.mi.onextbox.boot.DisplayDensity.enabled(it) },
        Entry(R.string.block_low_power_auto_super, FeaturePageMode.Battery) { context ->
            com.mi.onextbox.lsp.LspPreferenceStore.readBoolean(context, com.mi.onextbox.lsp.LowBatteryAutoSwitch.KEY, false)
        },
        Entry(R.string.soft_light_glass_title, FeaturePageMode.SoftLightGlass) { SoftLightGlassSettings.enabled(it) },
        Entry(R.string.app_lock_delay_title, FeaturePageMode.SecurityPermission) { AppLockDelaySettings.enabled(it) },
        *systemUiAppearanceFeatures.map { it.catalogEntry() }.toTypedArray(),
        SharedFeatureDefinitions.networkIdentity.catalogEntry(),
        SharedFeatureDefinitions.qsCorner.catalogEntry(),
        SharedFeatureDefinitions.qsPercentage.catalogEntry(),
        SharedFeatureDefinitions.sideVolumePercentage.catalogEntry(),
        SharedFeatureDefinitions.sideVolumeKeepWide.catalogEntry(),
        SharedFeatureDefinitions.volumeSafetyWarning.catalogEntry(),
        SharedFeatureDefinitions.nativeLiveUpdate.catalogEntry(),
        SharedFeatureDefinitions.cameraDefaultGallery.catalogEntry(),
        *SharedFeatureDefinitions.wallet.map { it.catalogEntry() }.toTypedArray(),
        SharedFeatureDefinitions.translationFloating.catalogEntry(),
        SharedFeatureDefinitions.translationBlacklist.catalogEntry(),
        SharedFeatureDefinitions.translationPages.catalogEntry(),
        SharedFeatureDefinitions.translationLandscape.catalogEntry(),
        SharedFeatureDefinitions.translationBrowser.catalogEntry(),
        SharedFeatureDefinitions.sidebarApps.catalogEntry(),
        SharedFeatureDefinitions.sidebarDisplay.catalogEntry(),
        SharedFeatureDefinitions.installerNative.catalogEntry(),
        SharedFeatureDefinitions.installerSkipScan.catalogEntry(),
        SharedFeatureDefinitions.installerRemoveAds.catalogEntry(),
        SharedFeatureDefinitions.installerHideCollectionNotice.catalogEntry(),
        SharedFeatureDefinitions.installerBlockNetwork.catalogEntry(),
        SharedFeatureDefinitions.stdspAllowInstall.catalogEntry(),
        SharedFeatureDefinitions.powerIndicator.catalogEntry(),
        SharedFeatureDefinitions.phoneManagerRiskCloud.catalogEntry(),
        SharedFeatureDefinitions.rotationSuggestion.catalogEntry(),
        SharedFeatureDefinitions.launcherLabelSpacing.catalogEntry(),
        SharedFeatureDefinitions.hideRecentApps.catalogEntry(),
        SharedFeatureDefinitions.hideNotificationClear.catalogEntry(),
        SharedFeatureDefinitions.retainLockscreenNotifications.catalogEntry(),
        SharedFeatureDefinitions.hideScreenshotFloating.catalogEntry(),
        SharedFeatureDefinitions.galleryAiRetouch.catalogEntry(),
        *com.mi.onextbox.lsp.SystemCustomizationSettings.Feature.entries.map { systemCustomizationDefinition(it).catalogEntry() }.toTypedArray(),
        Entry(R.string.statusbar_order_title, FeaturePageMode.SystemUiStatusBarLayout) { StatusBarLayoutSettings.state(it).orderEnabled },
        Entry(R.string.network_speed_refresh_second, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.CustomRefreshInterval) },
        Entry(R.string.network_speed_hide_low_speed, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.HideLowSpeed) },
        Entry(R.string.network_speed_hide_per_second, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.HidePerSecond) },
        Entry(R.string.network_speed_hide_units, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.HideUnits) },
        Entry(R.string.network_speed_single_line, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.SingleLine) },
        Entry(R.string.network_speed_follow_font_weight, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.FollowSystemFontWeight) },
        Entry(R.string.network_speed_custom_font_size, FeaturePageMode.SystemUiStatusBarSpeed) { LspConfig.isNetworkSpeedFeatureEnabled(it, LspConfig.NetworkSpeedFeature.CustomFontSize) },
        Entry(R.string.statusbar_sim_order_title, FeaturePageMode.SystemUiIconOrder, parents = setOf(R.string.statusbar_order_title)) {
            StatusBarLayoutSettings.state(it).simEnabled
        },
        Entry(R.string.carrier_name_title, FeaturePageMode.SystemUiStatusBarNetwork) { CarrierNameSettings.state(it).enabled },
        Entry(R.string.launcher_disable_icon_menu_title, FeaturePageMode.DesktopIcons) { LauncherGestureSettings.menu(it) },
        Entry(R.string.launcher_widgets_menu_title, FeaturePageMode.DesktopIcons) { LauncherGestureSettings.widgets(it) },
        Entry(R.string.launcher_swipe_top_title, FeaturePageMode.DesktopRecent) { LauncherGestureSettings.top(it) },
        Entry(R.string.wallpaper_3d_force_title, FeaturePageMode.Wallpapers) { context -> Wallpaper3DForceSettings.enabled(context) },
        Entry(R.string.wallpaper_motion_title, FeaturePageMode.Wallpapers) { context -> WallpaperMotionSettings.enabled(context) },
        Entry(R.string.feature_aod_enhance_toggle_title, FeaturePageMode.Aod) { context -> LspConfig.isAodEnhanceEnabled(context) },
        Entry(R.string.feature_aod_all_day_unlock_title, FeaturePageMode.Aod) { context -> LspConfig.isAodAllDayUnlockEnabled(context) },
        Entry(R.string.feature_aod_single_click_block_title, FeaturePageMode.Aod) { context -> LspConfig.isAodSingleClickBlockEnabled(context) },
        AdditionalFeatureDefinitions.aospVolume.catalogEntry(),
        SharedFeatureDefinitions.stackedSignal.catalogEntry(),
        Entry(R.string.app_errors_enable, FeaturePageMode.AppErrors) { context -> AppErrorTrackingSettings.isEnabled(context) },
        Entry(R.string.feature_assistant_native_combined_title, FeaturePageMode.Assistant) { context ->
            LspConfig.isAssistantNativePowerEnabled(context) &&
                (FeatureCatalogPreference.current(context).adaptation == SystemAdaptationVersion.ColorOs16 || LspConfig.isAssistantNativeCircleEnabled(context))
        },
        Entry(R.string.feature_assistant_international_power_chord_title, FeaturePageMode.Assistant, parents = setOf(R.string.feature_assistant_native_combined_title)) { context -> LspConfig.isAssistantInternationalPowerChordEnabled(context) },
        Entry(R.string.feature_assistant_ok_google_compatibility_title, FeaturePageMode.Assistant) { context -> LspConfig.isOkGoogleHotwordCompatibilityEnabled(context) },
        Entry(R.string.feature_assistant_power_title, FeaturePageMode.Assistant) { context -> LspConfig.getAssistantPowerMode(context) != LspConfig.ASSISTANT_POWER_MODE_NONE },
        Entry(R.string.feature_assistant_gesture_title, FeaturePageMode.Assistant) { context -> LspConfig.isAssistantGestureCircleEnabled(context) },
        Entry(R.string.feature_assistant_gesture_c17_title, FeaturePageMode.Assistant) { context -> LspConfig.isAssistantGestureCircleC17Enabled(context) },
        Entry(R.string.feature_athena_c17_swipe_up_protection_title, FeaturePageMode.Athena) { context -> LspConfig.isAthenaC17SwipeUpProtectionEnabled(context) },
        Entry(R.string.feature_launcher_layout_unlock_title, FeaturePageMode.DesktopLayout) { context -> queryLauncherLayoutUnlocked() },
        Entry(R.string.feature_launcher_hide_widget_labels_title, FeaturePageMode.DesktopLayout) { context -> LspConfig.isLauncherHideWidgetLabelsEnabled(context) },
        Entry(R.string.feature_launcher_search_compatibility_title, FeaturePageMode.DesktopLayout, parents = setOf(R.string.feature_launcher_taskbar_search_box_title)) { context -> LspConfig.isLauncherSearchCompatibilityEnabled(context) },
        Entry(R.string.feature_hide_disconnected_bluetooth_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> LspConfig.isHideDisconnectedBluetoothEnabled(context) },
        Entry(R.string.feature_esim_region_bypass_title, FeaturePageMode.Esim) { context -> LspConfig.isEsimRegionRestrictionBypassEnabled(context) },
        Entry(R.string.feature_esim_profile_limit_bypass_title, FeaturePageMode.Esim) { context -> LspConfig.isEsimProfileLimitBypassEnabled(context) },
        Entry(R.string.feature_esim_confirmation_prompt_title, FeaturePageMode.Esim) { context -> LspConfig.isEsimConfirmationCodePromptEnabled(context) },
        Entry(R.string.feature_file_manager_hide_secure_access_tip_title, FeaturePageMode.FileManager) { context -> LspConfig.isFileManagerHideSecureAccessTipEnabled(context) },
        Entry(R.string.feature_file_manager_native_picker_title, FeaturePageMode.FileManager) { context -> LspConfig.isFileManagerNativePickerEnabled(context) },
        Entry(R.string.file_manager_default_title, FeaturePageMode.FileManager) { context -> DefaultFileManagerSettings.enabled(context) },
        Entry(R.string.feature_fluid_cloud_battery_title, FeaturePageMode.SystemUiStatusBarBattery) { context -> LspConfig.isFluidCloudBatteryEnabled(context) },
        Entry(R.string.feature_fluid_cloud_material_title, FeaturePageMode.SystemUiFluidCloud) { context -> LspConfig.isFluidCloudMaterialEnabled(context) },
        Entry(R.string.fluid_media_blacklist_title, FeaturePageMode.SystemUiFluidCloud) { context -> FluidCloudMediaSettings.isEnabled(context) },
        Entry(R.string.fluid_browser_title, FeaturePageMode.SystemUiFluidCloud) { context -> FluidCloudBrowserSettings.isEnabled(context) },
        Entry(R.string.fluid_recents_title, FeaturePageMode.SystemUiFluidCloud) { context -> FluidCloudRecentsSettings.isEnabled(context) },
        Entry(R.string.feature_google_messages_gemini_title, FeaturePageMode.GoogleMessages) { context -> GoogleMessagesConfig.isEnabled(context, GoogleMessagesConfig.Switch.Gemini) },
        Entry(R.string.feature_google_messages_copy_otp_title, FeaturePageMode.GoogleMessages) { context -> GoogleMessagesConfig.isEnabled(context, GoogleMessagesConfig.Switch.CopyOtp) },
        AdditionalFeatureDefinitions.launcherIosMotion.catalogEntry(),
        AdditionalFeatureDefinitions.keyboardMaterial.catalogEntry(),
        AdditionalFeatureDefinitions.keyboardBottomLift.catalogEntry(),
        AdditionalFeatureDefinitions.keyboardHideDismiss.catalogEntry(),
        AdditionalFeatureDefinitions.keyboardFlagEmoji.catalogEntry(),
        Entry(R.string.keyguard_face_tap_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.FaceTapUnlock) },
        Entry(R.string.keyguard_face_capsule_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.FaceAuthCapsule) },
        Entry(R.string.keyguard_gesture_handle_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.GestureHandle) },
        Entry(R.string.keyguard_face_tap_animation_title, FeaturePageMode.SystemUiLockScreen, parents = setOf(R.string.keyguard_face_tap_title)) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.FaceTapAnimation) },
        Entry(R.string.keyguard_block_password_highlight_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.BlockPasswordHighlight) },
        Entry(R.string.keyguard_swipe_pin_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.SwipePinInput) },
        Entry(R.string.keyguard_shuffle_pin_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.ShufflePinKeys) },
        Entry(R.string.keyguard_hide_emergency_title, FeaturePageMode.SystemUiLockScreen) { context -> LspConfig.isKeyguardFeatureEnabled(context, LspConfig.KeyguardFeature.HidePasswordEmergency) },
        Entry(R.string.feature_large_network_type_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> LargeNetworkTypeSettings.enabled(context) },
        Entry(R.string.feature_large_network_artwork_title, FeaturePageMode.SystemUiStatusBarNetwork, parents = setOf(R.string.feature_large_network_type_title)) { context -> LargeNetworkTypeSettings.usesArtwork(context) },
        Entry(R.string.feature_large_network_lte_title, FeaturePageMode.SystemUiStatusBarNetwork, parents = setOf(R.string.feature_large_network_artwork_title)) { context -> LargeNetworkTypeSettings.usesLte(context) },
        Entry(R.string.feature_large_network_font_title, FeaturePageMode.SystemUiStatusBarNetwork, parents = setOf(R.string.feature_large_network_type_title), excludes = setOf(R.string.feature_large_network_artwork_title)) { context -> LargeNetworkTypeSettings.followsSystemFont(context) },
        Entry(R.string.feature_large_network_bold_title, FeaturePageMode.SystemUiStatusBarNetwork, parents = setOf(R.string.feature_large_network_font_title)) { context -> LargeNetworkTypeSettings.usesBold(context) },
        Entry(R.string.launcher_custom_grid_title, FeaturePageMode.DesktopLayout) { context -> LauncherGridSettings.state(context).enabled },
        Entry(R.string.feature_navigation_handle_length_title, FeaturePageMode.SystemUiNavigationBar) { context -> LspConfig.isNavigationHandleCustomLengthEnabled(context) },
        Entry(R.string.feature_immersive_navigation_title, FeaturePageMode.SystemUiNavigationBar) { context -> LspConfig.isImmersiveNavigationEnabled(context) },
        Entry(R.string.feature_navigation_handle_auto_hide_title, FeaturePageMode.SystemUiNavigationBar) { context -> LspConfig.isNavigationHandleAutoHideEnabled(context) },
        Entry(R.string.feature_round_notification_clear_button_title, FeaturePageMode.SystemUiNotificationCenter) { context -> LspConfig.isRoundNotificationClearButtonEnabled(context) },
        Entry(R.string.oshare_unlimited_title, FeaturePageMode.OShare) { context -> OShareSettings.isEnabled(context) },
        Entry(R.string.clock_compact_spacing, FeaturePageMode.SystemUiClock) { ClockPeriodSettings.state(it).compact },
        Entry(R.string.clock_tabular_digits, FeaturePageMode.SystemUiClock) { ClockPeriodSettings.state(it).tabularDigits },
        Entry(R.string.clock_lock_seconds, FeaturePageMode.SystemUiClock) { LspConfig.isPermanentClockSecondsEnabled(it) && ClockPeriodSettings.state(it).lockSeconds },
        Entry(R.string.clock_period_title, FeaturePageMode.SystemUiClock) { ClockPeriodSettings.state(it).enabled },
        Entry(R.string.clock_period_shade, FeaturePageMode.SystemUiClock) { ClockPeriodSettings.state(it).let { state -> state.enabled && state.shade } },
        Entry(R.string.feature_permanent_clock_seconds_title, FeaturePageMode.SystemUiClock) { context -> LspConfig.isPermanentClockSecondsEnabled(context) },
        Entry(R.string.phone_manager_skip_countdown_title, FeaturePageMode.PhoneManager) { context -> PhoneManagerSettings.isEnabled(context) },
        Entry(R.string.theme_store_vip_title, FeaturePageMode.ThemeStore) { context -> ThemeStoreSettings.enabled(context) },
        Entry(R.string.theme_store_ads_title, FeaturePageMode.ThemeStore) { context -> ThemeStoreSettings.adsEnabled(context) },
        Entry(R.string.theme_store_night_title, FeaturePageMode.ThemeStore) { context -> ThemeStoreSettings.nightResources(context) },
        Entry(R.string.secure_pay_hide_risk_cloud_title, FeaturePageMode.SecurePay) { context -> SecurePaySettings.enabled(context) },
        AdditionalFeatureDefinitions.gamePromotions.catalogEntry(),
        AdditionalFeatureDefinitions.gameStartup.catalogEntry(),
        AdditionalFeatureDefinitions.gameUnlimited.catalogEntry(),
        AdditionalFeatureDefinitions.gameMusic.catalogEntry(),
        AdditionalFeatureDefinitions.gameTemperature.catalogEntry(),
        AdditionalFeatureDefinitions.gameToolbarTemperature.catalogEntry(),
        AdditionalFeatureDefinitions.gameRoot.catalogEntry(),
        AdditionalFeatureDefinitions.gameDeveloper.catalogEntry(),
        AdditionalFeatureDefinitions.gameSkins.catalogEntry(),
        Entry(R.string.feature_express_no_mini_program_title, FeaturePageMode.QuickAppServices) { context -> LspConfig.isExpressNoMiniProgramEnabled(context) },
        Entry(R.string.feature_screen_capture_title, FeaturePageMode.AndroidSystem) { context -> ScreenCaptureSettings.enabled(context) },
        Entry(R.string.feature_permission_old_dialog_title, FeaturePageMode.SecurityPermission) { context -> LspConfig.isPermissionFeatureEnabled(context, LspConfig.PermissionFeature.OldAppStartDialog) },
        Entry(R.string.feature_permission_always_allow_title, FeaturePageMode.SecurityPermission) { context -> LspConfig.isPermissionFeatureEnabled(context, LspConfig.PermissionFeature.AlwaysAllowAppStart) },
        Entry(R.string.feature_permission_unlock_restricted_title, FeaturePageMode.SecurityPermission) { context -> LspConfig.isPermissionFeatureEnabled(context, LspConfig.PermissionFeature.AutoUnlockRestrictedSettings) },
        Entry(R.string.feature_permission_disable_malicious_title, FeaturePageMode.SecurityPermission) { context -> LspConfig.isPermissionFeatureEnabled(context, LspConfig.PermissionFeature.DisableMaliciousAppIntercept) },
        Entry(R.string.feature_wallpapers_red_one_entry_title, FeaturePageMode.Wallpapers) { context -> LspConfig.isWallpapersRedOneEntryEnabled(context) },
        Entry(R.string.feature_settings_title_collapsed_title, FeaturePageMode.SettingsAppearance) { context -> LspConfig.isSettingsTitleCollapsedEnabled(context) },
        Entry(R.string.settings_title_lock_title, FeaturePageMode.SettingsAppearance,
            parents = setOf(R.string.feature_settings_title_collapsed_title)) { context ->
            com.mi.onextbox.lsp.SettingsAppearanceSettings.state(context).titleLocked },
        Entry(R.string.settings_account_size_title, FeaturePageMode.SettingsAppearance) { context ->
            com.mi.onextbox.lsp.SettingsAppearanceSettings.state(context).accountSize },
        Entry(R.string.settings_home_hide_account_title, FeaturePageMode.SettingsAppearance) { SettingsHomeCleanupSettings.enabled(it, SettingsHomeCleanupSettings.ACCOUNT) },
        Entry(R.string.settings_oneplus_direct_account, FeaturePageMode.SettingsAppearance) { SettingsHomeCleanupSettings.enabled(it, SettingsHomeCleanupSettings.DIRECT_ACCOUNT) },
        Entry(R.string.settings_home_hide_guide_title, FeaturePageMode.SettingsAppearance) { SettingsHomeCleanupSettings.enabled(it, SettingsHomeCleanupSettings.GUIDE) },
        Entry(R.string.settings_show_process_manager_title, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsProcessManager.enabled(it) },
        Entry(R.string.settings_realme_app_volume, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsRealmeFeatures.enabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.AppVolume) },
        Entry(R.string.settings_realme_directional_sound, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsRealmeFeatures.enabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.DirectionalSound) },
        Entry(R.string.settings_realme_brightness_range, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsRealmeFeatures.enabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.BrightnessRange) },
        Entry(R.string.settings_realme_multiple_faces, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsRealmeFeatures.enabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.MultipleFaces) },
        Entry(R.string.settings_realme_laboratory, FeaturePageMode.SettingsRealme) { com.mi.onextbox.lsp.SettingsRealmeFeatures.enabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.Laboratory) },
        Entry(R.string.settings_realme_dc_dimming, FeaturePageMode.SettingsRealme, parents = setOf(R.string.settings_realme_laboratory)) { com.mi.onextbox.lsp.SettingsRealmeFeatures.effectiveEnabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.DcDimming) },
        Entry(R.string.settings_realme_dual_music, FeaturePageMode.SettingsRealme, parents = setOf(R.string.settings_realme_laboratory)) { com.mi.onextbox.lsp.SettingsRealmeFeatures.effectiveEnabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.DualMusic) },
        Entry(R.string.settings_realme_sleep_capsule, FeaturePageMode.SettingsRealme, parents = setOf(R.string.settings_realme_laboratory)) { com.mi.onextbox.lsp.SettingsRealmeFeatures.effectiveEnabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.SleepCapsule) },
        Entry(R.string.settings_realme_heart_rate, FeaturePageMode.SettingsRealme, parents = setOf(R.string.settings_realme_laboratory)) { com.mi.onextbox.lsp.SettingsRealmeFeatures.effectiveEnabled(it, com.mi.onextbox.lsp.SettingsRealmeFeature.HeartRate) },
        Entry(R.string.settings_home_hide_update_title, FeaturePageMode.SettingsAppearance) { SettingsHomeCleanupSettings.enabled(it, SettingsHomeCleanupSettings.UPDATE) },
        Entry(R.string.feature_permission_monitor_title, FeaturePageMode.SettingsPermissions) { context -> queryPermissionMonitorVisibility() },
        Entry(R.string.feature_settings_app_info_card_title, FeaturePageMode.SettingsApps) { context -> LspConfig.isSettingsAppInfoCardEnabled(context) },
        Entry(R.string.feature_settings_restore_app_open_button_title, FeaturePageMode.SettingsApps) { context -> LspConfig.isSettingsRestoreAppOpenButtonEnabled(context) },
        Entry(R.string.feature_settings_skip_special_permission_risk_confirm_title, FeaturePageMode.SettingsPermissions) { context -> LspConfig.isSettingsSkipSpecialPermissionRiskConfirmEnabled(context) },
        Entry(R.string.feature_settings_c15_about_layout_title, FeaturePageMode.SettingsAboutDevice) { context -> LspConfig.isSettingsC15AboutLayoutEnabled(context) },
        Entry(R.string.ota_art_hide, FeaturePageMode.SettingsAboutDevice) { LspPreferenceStore.readBoolean(it, OtaArtwork.HIDE, false) },
        Entry(R.string.feature_settings_unlock_refresh_rate_title, FeaturePageMode.SettingsAppearance) { context -> LspConfig.isSettingsRefreshRateUnlocked(context) },
        Entry(R.string.feature_settings_disable_adaptive_refresh_rate_title, FeaturePageMode.SettingsAppearance) { context -> LspConfig.isSettingsDisableAdaptiveRefreshRateEnabled(context) },
        Entry(R.string.display_enhancement_sr_thermal_title, FeaturePageMode.SettingsAppearance) { context -> DisplayEnhancementThermalSettings.enabled(context, DisplayEnhancementThermalSettings.SUPER_RESOLUTION) },
        Entry(R.string.display_enhancement_color_thermal_title, FeaturePageMode.SettingsAppearance) { context -> DisplayEnhancementThermalSettings.enabled(context, DisplayEnhancementThermalSettings.VIDEO_COLOR) },
        Entry(R.string.feature_extreme_refresh_165_title, FeaturePageMode.AndroidSystem) { context -> LspConfig.isExtremeRefresh165Enabled(context) },
        Entry(R.string.feature_settings_force_google_title, FeaturePageMode.SettingsRegion) { context -> LspConfig.isSettingsForceGoogleEntryEnabled(context) },
        Entry(R.string.feature_settings_international_title, FeaturePageMode.SettingsRegion) { context -> LspConfig.isSettingsInternationalEnabled(context) },
        Entry(R.string.feature_settings_force_app_auto_start_title, FeaturePageMode.SettingsRegion, parents = setOf(R.string.feature_settings_international_title)) { context -> LspConfig.isSettingsForceAppAutoStartEnabled(context) },
        Entry(R.string.feature_settings_international_wallet_title, FeaturePageMode.SettingsRegion, parents = setOf(R.string.feature_settings_international_title)) { context -> LspConfig.isSettingsInternationalWalletEnabled(context) },
        Entry(R.string.feature_settings_restore_domestic_about_device_title, FeaturePageMode.SettingsRegion, parents = setOf(R.string.feature_settings_international_title)) { context -> LspConfig.isSettingsRestoreDomesticAboutDeviceEnabled(context) },
        Entry(R.string.feature_settings_restore_smart_lock_title, FeaturePageMode.SettingsRegion, parents = setOf(R.string.feature_settings_international_title)) { context -> LspConfig.isSettingsRestoreSmartLockEnabled(context) },
        Entry(R.string.feature_settings_restore_domestic_auxiliary_functions_title, FeaturePageMode.SettingsRegion, parents = setOf(R.string.feature_settings_international_title)) { context -> LspConfig.isSettingsRestoreDomesticAuxiliaryFunctionsEnabled(context) },
        Entry(R.string.feature_settings_gms_region_bypass_title, FeaturePageMode.AndroidSystem) { context -> LspConfig.isGmsRegionRestrictionBypassEnabled(context) },
        Entry(R.string.feature_app_market_region_bypass_title, FeaturePageMode.AppMarket) { context -> LspConfig.isAppMarketRegionRestrictionBypassEnabled(context) },
        Entry(R.string.feature_mobile_network_hide_phone_number_title, FeaturePageMode.MobileNetwork) { context -> LspConfig.isMobileNetworkHidePhoneNumberEnabled(context) },
        Entry(R.string.feature_mobile_network_force_carrier_options_title, FeaturePageMode.MobileNetwork) { context -> LspConfig.isMobileNetworkForceCarrierOptionsEnabled(context) },
        Entry(R.string.native_5ga_title, FeaturePageMode.GlobalNetwork) { context -> NativeFiveGaSettings.enabled(context) },
        Entry(R.string.feature_mobile_network_hide_ai_link_boost_title, FeaturePageMode.MobileNetwork) { context -> LspConfig.isMobileNetworkHideAiLinkBoostEnabled(context) },
        Entry(R.string.feature_mobile_network_hide_roaming_service_title, FeaturePageMode.MobileNetwork) { context -> LspConfig.isMobileNetworkHideRoamingServiceEnabled(context) },
        Entry(R.string.feature_mobile_network_hide_high_data_sim_card_title, FeaturePageMode.MobileNetwork) { context -> LspConfig.isMobileNetworkHideHighDataSimCardEnabled(context) },
        Entry(R.string.feature_system_root_detection_title, FeaturePageMode.AndroidSystem) { context -> LspConfig.isSystemRootDetectionBlocked(context) },
        Entry(R.string.feature_native_notify_icon_title, FeaturePageMode.SystemUiNative) { context -> LspConfig.isNativeNotifyIconEnabled(context) },
        Entry(R.string.feature_native_notification_bubbles_title, FeaturePageMode.SystemUiNative) { context -> LspConfig.isNativeNotificationBubblesEnabled(context) },
        Entry(R.string.feature_native_power_menu_title, FeaturePageMode.SystemUiNative) { context -> LspConfig.isSystemUiNativePowerMenuEnabled(context) },
        Entry(R.string.feature_force_native_clipboard_overlay_title, FeaturePageMode.SystemUiNative) { context -> LspConfig.isSystemUiForceNativeClipboardOverlayEnabled(context) },
        Entry(R.string.feature_force_tonal_spot_title, FeaturePageMode.SystemUiDynamicColor) { context -> LspConfig.isSystemUiForceTonalSpotEnabled(context) },
        Entry(R.string.feature_international_network_display_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> LspConfig.isSystemUiInternationalNetworkDisplayEnabled(context) },
        Entry(R.string.feature_only_data_sim_signal_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> DataSimSignalSettings.enabled(context) },
        Entry(R.string.feature_only_data_sim_independent_title, FeaturePageMode.SystemUiStatusBarNetwork,
            parents = setOf(R.string.feature_only_data_sim_signal_title)) { context -> DataSimSignalSettings.independentOnly(context) },
        Entry(R.string.feature_hide_mobile_roaming_indicator_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> LspConfig.isSystemUiHideMobileRoamingIndicatorEnabled(context) },
        Entry(R.string.feature_hide_network_activity_indicator_title, FeaturePageMode.SystemUiStatusBarNetwork) { context -> LspConfig.isSystemUiHideNetworkActivityIndicatorEnabled(context) },
        Entry(R.string.feature_international_notification_style_title, FeaturePageMode.SystemUiNotificationCenter) { context -> LspConfig.isSystemUiInternationalNotificationStyleEnabled(context) },
        Entry(R.string.feature_hide_qs_edit_title, FeaturePageMode.SystemUiControlCenter) { context -> LspConfig.isSystemUiHideQsEditEnabled(context) },
        Entry(R.string.feature_hide_qs_settings_title, FeaturePageMode.SystemUiControlCenter) { context -> LspConfig.isSystemUiHideQsSettingsEnabled(context) },
        Entry(R.string.feature_hide_qs_top_carrier_title, FeaturePageMode.SystemUiControlCenter) { context -> LspConfig.isSystemUiHideQsTopCarrierEnabled(context) },
        Entry(R.string.feature_hide_qs_more_title, FeaturePageMode.SystemUiControlCenter) { context -> LspConfig.isSystemUiHideQsMoreEnabled(context) },
        Entry(R.string.back_gesture_style, FeaturePageMode.SystemUiBackGesture) { context -> com.mi.onextbox.lsp.BackGestureSettings.state(context).selectedStyle != 1 },
        Entry(R.string.back_gesture_release, FeaturePageMode.SystemUiBackGesture) { context -> com.mi.onextbox.lsp.BackGestureSettings.state(context).release },
        Entry(R.string.back_gesture_predictive_style, FeaturePageMode.SystemUiBackGesture) { context -> com.mi.onextbox.lsp.BackGestureSettings.state(context).predictive == 1 },
        Entry(R.string.back_gesture_area_custom, FeaturePageMode.SystemUiBackGestureArea) { context -> com.mi.onextbox.lsp.BackGestureSettings.state(context).area },
        Entry(R.string.small_window_hide_recents, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.HideRecents) },
        Entry(R.string.small_window_mute_stashed, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.MuteStashed) },
        Entry(R.string.small_window_unlimited_count, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.UnlimitedCount) },
        Entry(R.string.small_window_unlimited_frame_rate, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.UnlimitedFrameRate) },
        Entry(R.string.small_window_keep_running, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.KeepRunning) },
        Entry(R.string.small_window_white_bar, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.WhiteBar) },
        Entry(R.string.small_window_safe_inset, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.SafeEdgeInset) },
        Entry(R.string.small_window_landscape_ratio, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.LandscapeRatio) },
        Entry(R.string.small_window_larger_size, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.LargerSize) },
        Entry(R.string.small_window_compact_caption, FeaturePageMode.SystemUiSmallWindow) { context -> LspConfig.isSmallWindowFeatureEnabled(context, LspConfig.SmallWindowFeature.CompactCaption) },
        Entry(R.string.notification_removal_overlay, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.Overlay) },
        Entry(R.string.notification_removal_vpn, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.Vpn) },
        Entry(R.string.notification_removal_developer, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.DeveloperMode) },
        Entry(R.string.notification_removal_extreme_refresh_rate, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.ExtremeRefreshRate) },
        Entry(R.string.notification_removal_charging, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.ChargingCompleted) },
        Entry(R.string.notification_removal_flashlight, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.Flashlight) },
        Entry(R.string.notification_removal_consumption, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.HighBatteryConsumption) },
        Entry(R.string.notification_removal_performance, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.HighPerformance) },
        Entry(R.string.notification_removal_dnd, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.DoNotDisturb) },
        Entry(R.string.notification_removal_hotspot, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.HotspotPowerConsumption) },
        Entry(R.string.notification_removal_mute, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.MuteNotifications) },
        Entry(R.string.notification_removal_gt, FeaturePageMode.NotificationRemoval) { context -> LspConfig.isNotificationRemovalEnabled(context, LspConfig.NotificationRemovalFeature.GtMode) },
        Entry(R.string.installer_enable, FeaturePageMode.Installer) { context -> LspConfig.isInstallerFeatureEnabled(context, LspConfig.InstallerFeature.Enabled) },
        Entry(R.string.installer_uninstall, FeaturePageMode.Installer, parents = setOf(R.string.installer_enable)) { context -> LspConfig.isInstallerFeatureEnabled(context, LspConfig.InstallerFeature.Uninstall) },
        Entry(R.string.installer_session, FeaturePageMode.Installer, parents = setOf(R.string.installer_enable)) { context -> LspConfig.isInstallerFeatureEnabled(context, LspConfig.InstallerFeature.Session) },
        Entry(R.string.installer_intercept_system, FeaturePageMode.Installer, parents = setOf(R.string.installer_enable)) { context -> LspConfig.isInstallerFeatureEnabled(context, LspConfig.InstallerFeature.InterceptSystem) },
        Entry(R.string.installer_remove_default_policy, FeaturePageMode.Installer, parents = setOf(R.string.installer_enable)) { context -> LspConfig.isInstallerFeatureEnabled(context, LspConfig.InstallerFeature.RemoveDefaultAppPolicy) },
        Entry(R.string.battery_show_cycle_count_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowCycleCount) },
        Entry(R.string.battery_show_health_status_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowHealthStatus) },
        Entry(R.string.battery_show_full_charge_capacity_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowFullChargeCapacity) },
        Entry(R.string.battery_show_rated_capacity_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowRatedCapacity) },
        Entry(R.string.battery_show_typical_capacity_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowTypicalCapacity) },
        Entry(R.string.battery_show_calculated_health_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.ShowCalculatedHealth) },
        Entry(R.string.battery_remove_restrict_plugin_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.RemoveRestrictPlugin) },
        Entry(R.string.battery_restore_default_whitelist_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.RestoreDefaultWhitelist) },
        Entry(R.string.battery_block_whitelist_restore_title, FeaturePageMode.Battery) { context -> LspConfig.isBatteryFeatureEnabled(context, LspConfig.BatteryFeature.BlockWhitelistRestore) },
        Entry(R.string.feature_status_bar_double_tap_to_top_title, FeaturePageMode.SystemUiStatusBarInteraction) { context -> LspConfig.isStatusBarInteractionFeatureEnabled(context, LspConfig.StatusBarInteractionFeature.DoubleTapToTop) },
        Entry(R.string.feature_status_bar_remove_to_top_whitelist_title, FeaturePageMode.SystemUiStatusBarInteraction) { context -> LspConfig.isStatusBarInteractionFeatureEnabled(context, LspConfig.StatusBarInteractionFeature.RemoveToTopWhitelist) },
        Entry(R.string.status_bar_keep_title, FeaturePageMode.SystemUiStatusBarInteraction) { context -> StatusBarKeepSettings.isEnabled(context) },
        Entry(R.string.keyguard_aod_screenshot_title, FeaturePageMode.Screenshot) { LspConfig.isKeyguardFeatureEnabled(it, LspConfig.KeyguardFeature.AodScreenshot) },
        Entry(R.string.keyguard_screen_off_recording_title, FeaturePageMode.ScreenRecording) { LspConfig.isKeyguardFeatureEnabled(it, LspConfig.KeyguardFeature.ScreenOffRecording) },
        Entry(R.string.feature_recent_task_radius_title, FeaturePageMode.DesktopRecent) { LspConfig.isRecentTaskRadiusEnabled(it) },
        Entry(R.string.feature_launcher_taskbar_search_box_title, FeaturePageMode.DesktopLayout) { LspConfig.getLauncherSearchBarMode(it) != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF },
        Entry(R.string.feature_monet_color_spec_title, FeaturePageMode.SystemUiDynamicColor) { LspConfig.getSystemUiMonetColorSpecMode(it) != LspConfig.SYSTEMUI_MONET_COLOR_SPEC_OFF },
    ) + listOf(
        FeaturePageMode.DesktopPages to LauncherFeatureItems.pages,
        FeaturePageMode.DesktopRecent to LauncherFeatureItems.recent,
        FeaturePageMode.DesktopIcons to (LauncherFeatureItems.badges + LauncherFeatureItems.folder),
        FeaturePageMode.DesktopLayout to (LauncherFeatureItems.dock + LauncherFeatureItems.effects),
    ).flatMap { (page, items) ->
        items.map { item ->
            val parents = item.parent?.let { parent -> setOf(items.first { it.feature == parent }.title) }.orEmpty()
            Entry(item.title, page, parents = parents) { LspConfig.isLauncherFeatureEnabled(it, item.feature) }
        }
    } + TrafficFeatureItems.all.map { item ->
        Entry(item.title, FeaturePageMode.TrafficManagement) { LspConfig.isTrafficFeatureEnabled(it, item.feature) }
    } + SoftwareUpdateFeatureItems.all.map { item ->
        Entry(item.title, FeaturePageMode.SoftwareUpdate) { SoftwareUpdateSettings.enabled(it, item.feature) }
    } + CorePatchSettings.Option.entries.map { option ->
        // Navigate to the confirmation page; no quick-enable action bypasses its risk dialog.
        Entry(option.title, FeaturePageMode.CorePatch) { CorePatchSettings.enabled(it, option) }
    }

    suspend fun read(context: Context): List<Entry> {
        val version = FeatureCatalogPreference.current(context).adaptation ?: return emptyList()
        val available = enabledFeatureEntries(version)
        val configured = configured(context, available.mapTo(mutableSetOf()) { it.title })
        return available.filter { isActive(it.title, configured) }
    }

    suspend fun configured(context: Context, requestedTitles: Set<Int>? = null): Set<Int> {
        val all = entries + if (FeatureCatalogPreference.current(context).adaptation == SystemAdaptationVersion.ColorOs16)
            colorOs16AdditionalCatalogEntries else emptyList()
        val selected = if (requestedTitles == null) all else {
            val dependencies = featureInventoryDependencyClosure(requestedTitles, all.associate { it.title to (it.parents + it.excludes) })
            all.filter { it.title in dependencies }
        }
        return selected.filter { it.read(context) }.mapTo(mutableSetOf()) { it.title }
    }

    /** First entry per title wins, and the main catalog wins over the ColorOS 16 additions. */
    private val entriesByTitle: Map<Int, Entry> by lazy {
        val byTitle = HashMap<Int, Entry>()
        for (entry in entries) byTitle.putIfAbsent(entry.title, entry)
        for (entry in colorOs16AdditionalCatalogEntries) byTitle.putIfAbsent(entry.title, entry)
        byTitle
    }

    internal fun dependenciesActive(title: Int, configured: Set<Int>): Boolean {
        val entry = entriesByTitle[title] ?: return false
        return entry.excludes.none { it in configured } && entry.parents.all { isActive(it, configured) }
    }

    /** Parameters are read once with the inventory, never by invoking feature setters. */
    fun detail(context: Context, title: Int): String = when (title) {
        R.string.statusbar_margins_title -> StatusBarLayoutSettings.state(context).let { "${it.left} dp / ${it.right} dp" }
        R.string.statusbar_vertical_margins_title -> StatusBarLayoutSettings.state(context).let { "${it.top} dp / ${it.bottom} dp" }
        R.string.launcher_swipe_top_title -> "${LauncherGestureSettings.width(context)}%"
        R.string.launcher_custom_grid_title -> LauncherGridSettings.state(context).grid.let { "${it.columns} × ${it.rows}" }
        R.string.feature_recent_task_radius_title -> "${LspConfig.getRecentTaskRadiusDp(context)} dp"
        R.string.feature_aod_enhance_toggle_title -> {
            val default = context.getString(R.string.feature_slider_current_default)
            val dark = LspConfig.getAodInitDarkBrightness(context).let { if (it == FeatureSliderRules.SYSTEM_DEFAULT) default else it.toString() }
            val bright = LspConfig.getAodInitBrightBrightness(context).let { if (it == FeatureSliderRules.SYSTEM_DEFAULT) default else it.toString() }
            val multiplier = LspConfig.getAodRunningBrightnessMultiplier(context).let { if (it == FeatureSliderRules.SYSTEM_DEFAULT_MULTIPLIER) default else "${it}×" }
            listOf(
                context.getString(R.string.feature_aod_dark_brightness_label) + ": " + dark,
                context.getString(R.string.feature_aod_bright_brightness_label) + ": " + bright,
                context.getString(R.string.feature_aod_multiplier_label) + ": " + multiplier,
            ).joinToString(" · ")
        }
        R.string.feature_navigation_handle_length_title -> "${LspConfig.getNavigationHandleLengthDp(context)} dp · ${LspConfig.getNavigationHandleOpacity(context)}%"
        R.string.fluid_media_blacklist_title -> context.getString(R.string.fluid_media_selected_count, FluidCloudMediaSettings.packages(context).size)
        R.string.feature_launcher_taskbar_search_box_title -> context.getString(
            if (LspConfig.getLauncherSearchBarMode(context) == LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA)
                R.string.feature_launcher_search_bar_mode_china else R.string.feature_launcher_search_bar_mode_international)
        R.string.feature_monet_color_spec_title -> if (LspConfig.getSystemUiMonetColorSpecMode(context) == LspConfig.SYSTEMUI_MONET_COLOR_SPEC_2025) "SPEC_2025" else "SPEC_2021"
        else -> ""
    }

    internal fun isActive(title: Int, configured: Set<Int>): Boolean {
        return title in configured && dependenciesActive(title, configured)
    }

    fun group(page: FeaturePageMode): FeaturePageMode = when {
        page.name.startsWith("Camera") -> FeaturePageMode.Camera
        page.name.startsWith("Gallery") -> FeaturePageMode.Gallery
        page.name.startsWith("Desktop") -> FeaturePageMode.Desktop
        page.name.startsWith("SystemUi") || page == FeaturePageMode.NotificationRemoval -> FeaturePageMode.SystemUi
        page.name.startsWith("Settings") -> FeaturePageMode.Settings
        page == FeaturePageMode.Installer || page == FeaturePageMode.CorePatch -> FeaturePageMode.PackageInstaller
        else -> page
    }
}
