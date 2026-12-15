package com.mi.onextbox.lsp

import com.mi.onextbox.diagnostics.RuntimeDiagnostics
import com.mi.onextbox.lsp.compat.AdaptationRuntimePolicy
import com.mi.onextbox.lsp.compat.ModernHotReloadSession

/** SystemUI's entry point for both the initial process and a hot-reload replay. */
internal object SystemUiHookDispatcher {
    private const val PACKAGE = "com.android.systemui"

    fun install(profile: SystemAdaptationVersion, classLoader: ClassLoader, sourceDir: String, processName: String) {
        if (!AdaptationRuntimePolicy.allowsPackage(profile, PACKAGE)) return
        CouiDividerHooker.hook(PACKAGE, classLoader, sourceDir, systemUi = true)
        runCatching { SoftLightGlassHooker.hook(PACKAGE, processName, classLoader, sourceDir) }
            .onFailure { HookLog.w("ONextBox-SoftLight", "Material hooks unavailable in $PACKAGE", it) }
        ThemeNightResourcesHook.installForSystemUi(classLoader)
        InstallerRedirectHooker.hookApp()
        SystemUiRetiredOptimizations.retirePreviousHooks()
        DeviceSpaceInflationPreparation.install(classLoader)
        installColorOs17(classLoader)

        // An inactive scope still owns its preference listeners and can accept a new generation.
        ModernHotReloadSession.current?.acceptEmptyHookSet()
    }

    // Preserve the relative order of adapters that still use API 102 positional IDs.
    private fun installColorOs17(classLoader: ClassLoader) {
        RuntimeDiagnostics.measure("AospSystemUiHooker.hook") { AospSystemUiHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("NativeFiveGaUiHooker.hook") { NativeFiveGaUiHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("PictorialCustomizationHooker.hookSystemUi") { PictorialCustomizationHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("LargeNetworkTypeHooker.hook") { LargeNetworkTypeHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("DataSimSignalHooker.hook") { DataSimSignalHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("StatusBarLayoutHooker.hook") { StatusBarLayoutHooker.hook(classLoader) }
        SystemUiAppearanceHooker.hook(classLoader)
        PowerIndicatorHooker.hook(classLoader)
        RuntimeDiagnostics.measure("RotationSuggestionHooker.hook") { RotationSuggestionHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("CarrierNameHooker.hook") { CarrierNameHooker.hook(classLoader) }
        QsTileCornerHooker.hook(classLoader)
        QsSliderPercentageHooker.hook(classLoader)
        SideVolumePercentageHooker.hook(classLoader)
        SideVolumeAppearanceHooker.hook(classLoader)
        RuntimeDiagnostics.measure("SideKeySystemUiHooker.hook") { SideKeySystemUiHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("ImmersiveNavigationHooker.hook") { ImmersiveNavigationHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("AospBackPanelHooker.hook") { AospBackPanelHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("BackGestureHooker.hook") { BackGestureHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("AospVolumeHooker.hook") { AospVolumeHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("VolumeSafetyWarningHooker.hook") { VolumeSafetyWarningHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("NativeLiveUpdateHooker.hook") { NativeLiveUpdateHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("C16StackedSignalHooker.hook") { C16StackedSignalHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("AssistantHooker.hook") { AssistantHooker.hook(PACKAGE, classLoader) }
        RuntimeDiagnostics.measure("SystemUiHooker.hook") { SystemUiHooker.hook(PACKAGE, classLoader) }
        RuntimeDiagnostics.measure("DisconnectedBluetoothIconHooker.hook") { DisconnectedBluetoothIconHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("StatusBarScrollToTopHooker.hookSystemUi") { StatusBarScrollToTopHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("FluidCloudBatteryHooker.hook") { FluidCloudBatteryHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("FluidCloudMaterialHooker.hook") { FluidCloudMaterialHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("PermanentClockSecondsHooker.hookSystemUi") { PermanentClockSecondsHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("ClockPeriodHooker.hook") { ClockPeriodHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("ClockTabularDigitsHooker.hook") { ClockTabularDigitsHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("ClockSpacingHooker.hook") { ClockSpacingHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("SystemUiRedOneHooker.hook") { SystemUiRedOneHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("NotificationRemovalHooker.hookSystemUi") { NotificationRemovalHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("NotificationClearButtonHooker.hook") { NotificationClearButtonHooker.hook(classLoader) }
        HideNotificationClearHooker.hook(classLoader)
        RetainLockscreenNotificationsHooker.hook(classLoader)
        RuntimeDiagnostics.measure("SmallWindowHooker.hookSystemUi") { SmallWindowHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("NetworkSpeedHooker.hook") { NetworkSpeedHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("FaceTapUnlockHooker.hook") { FaceTapUnlockHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("FaceAuthCapsuleHooker.hook") { FaceAuthCapsuleHooker.hook(classLoader) }
        KeyguardGestureHandle.hook(classLoader)
        RuntimeDiagnostics.measure("KeyguardCaptureHooker.hookSystemUi") { KeyguardCaptureHooker.hookSystemUi(classLoader) }
        RuntimeDiagnostics.measure("PasswordDialHighlightHooker.hook") { PasswordDialHighlightHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("PinSwipeInputHooker.hook") { PinSwipeInputHooker.hook(classLoader) }
        SystemUiWindowVisibilityObservers.retireLegacyHooks()
        RuntimeDiagnostics.measure("PinShuffleInputHooker.hook") { PinShuffleInputHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("PasswordEmergencyHooker.hook") { PasswordEmergencyHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("FluidCloudMediaBlacklistHooker.hook") { FluidCloudMediaBlacklistHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("FluidCloudRecentsHooker.hook") { FluidCloudRecentsHooker.hook(classLoader) }
        RuntimeDiagnostics.measure("StatusBarKeepHooker.hook") { StatusBarKeepHooker.hook(classLoader) }
    }
}
