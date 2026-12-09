package com.mi.onextbox.lsp

/** C16 16.99.12 / QS 16.001.002 adapters, independently isolated by feature group. */
internal object ColorOs16SystemUiFeatureHooks {
    private const val TAG = "ONextBox-C16SystemUI"

    fun hook(loader: ClassLoader) {
        install("large-network") { LargeNetworkTypeHooker.hookColorOs16(loader) }
        install("data-sim") { DataSimSignalHooker.hook(loader) }
        install("statusbar-layout") { StatusBarLayoutHooker.hookColorOs16(loader) }
        PowerIndicatorHooker.hook(loader)
        install("clock-period") { ClockPeriodHooker.hook(loader) }
        install("clock-tabular-digits") { ClockTabularDigitsHooker.hook(loader) }
        install("clock-spacing") { ClockSpacingHooker.hook(loader) }
        install("network-speed") { NetworkSpeedHooker.hook(loader) }
        install("carrier-name") { CarrierNameHooker.hook(loader) }
        QsTileCornerHooker.hook(loader)
        QsSliderPercentageHooker.hook(loader)
        SideVolumePercentageHooker.hookColorOs16(loader)
        SideVolumeAppearanceHooker.hook(loader)
        install("volume-safety") { VolumeSafetyWarningHooker.hook(loader) }
        install("native-volume") { ColorOs16AospVolumeHooker.hook(loader) }
        install("navigation") { ImmersiveNavigationHooker.hookSystemUi(loader) }
        install("keyguard-gesture-handle") { KeyguardGestureHandle.hook(loader) }
        install("assistant-power") { AssistantHooker.hook("com.android.systemui", loader) }
        install("presentation") { SystemUiHooker.hookColorOs16(loader) }
        install("fluid-battery") { FluidCloudBatteryHooker.hook(loader) }
        install("fluid-media") { FluidCloudMediaBlacklistHooker.hook(loader) }
        install("notification-removal") { NotificationRemovalHooker.hookSystemUi(loader) }
        install("small-window") { SmallWindowHooker.hookSystemUi(loader) }
        install("face-tap") { FaceTapUnlockHooker.hook(loader) }
        install("recorder-tile") { KeyguardCaptureHooker.hookSystemUi(loader) }
    }

    fun hookOxygen15(loader: ClassLoader) {
        install("fluid-battery") { FluidCloudBatteryHooker.hookOxygen15(loader) }
        install("small-window") { SmallWindowHooker.hookOxygen15SystemUi(loader) }
        install("face-capsule") { FaceAuthCapsuleHooker.hook(loader, oxygen15 = true) }
        install("face-tap") { FaceTapUnlockHooker.hook(loader, oxygen15 = true) }
        install("retain-lockscreen-notifications") { RetainLockscreenNotificationsHooker.hook(loader, oxygen15 = true) }
        install("slider-percentage") { QsSliderPercentageHooker.hook(loader) }
        install("volume-safety") { VolumeSafetyWarningHooker.hook(loader, oxygen15 = true) }
        install("notification-removal") { NotificationRemovalHooker.hookOxygen15(loader) }
        install("back-gesture-area") { BackGestureHooker.hookOxygen15Area(loader) }
        install("clock-seconds") { PermanentClockSecondsHooker.hookOxygen15(loader) }
        install("clock-seconds-lock") { PermanentClockSecondsHooker.hookOxygen15SecondsLock(loader) }
        install("notification-clear-size") { NotificationClearButtonHooker.hook(loader) }
        install("appearance") { SystemUiAppearanceHooker.hook(loader) }
        install("quick-settings") { SystemUiControlCenterHooks.hook(loader, oxygen15 = true) }
        install("tile-corners") { Oxygen15TileCorners.hook(loader) }
        install("status-layout") { StatusBarLayoutHooker.hookOxygen15(loader) }
        install("navigation") { ImmersiveNavigationHooker.hookSystemUi(loader, oxygen15 = true) }
        install("lockscreen-handle") { KeyguardGestureHandle.hook(loader, oxygen15 = true) }
        install("large-network") { LargeNetworkTypeHooker.hookOxygen15(loader) }
        install("data-sim") { DataSimSignalHooker.hook(loader, stackedPipeline = false) }
        install("signal-indicators") { ColorOs16SignalPresentationHooks.hookOxygen15(loader) }
        install("clock-period") { ClockPeriodHooker.hook(loader) }
        install("clock-tabular-digits") { ClockTabularDigitsHooker.hook(loader) }
        install("clock-spacing") { ClockSpacingHooker.hook(loader) }
        install("network-speed") { NetworkSpeedHooker.hook(loader, oxygen15 = true) }
        install("power-indicator") { PowerIndicatorHooker.hook(loader) }
        install("carrier-name") { CarrierNameHooker.hook(loader) }
        install("bluetooth") { DisconnectedBluetoothIconHooker.hook(loader) }
        install("clear-notifications") { HideNotificationClearHooker.hook(loader) }
        install("rotation") { RotationSuggestionHooker.hook(loader) }
        install("volume-percentage") { SideVolumePercentageHooker.hookColorOs16(loader) }
        install("volume-wide") { SideVolumeAppearanceHooker.hook(loader) }
    }

    fun hookScreenshot(loader: ClassLoader) {
        install("aod-screenshot") { AodScreenshotHooker.hookColorOs16(loader) }
        install("exclude-floating") { HideScreenshotFloatingHooker.hookColorOs16(loader) }
    }

    fun hookRecorder(loader: ClassLoader) {
        install("screen-off-recording") { KeyguardCaptureHooker.hookColorOs16Recorder(loader) }
    }

    private fun install(group: String, action: () -> Unit) {
        runCatching { com.mi.onextbox.diagnostics.RuntimeDiagnostics.measure("ColorOs16SystemUI.$group") { action() } }
            .onFailure { HookLog.w(TAG, "$group unavailable; stock handling retained", it) }
    }
}
