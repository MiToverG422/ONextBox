package com.mi.onextbox.lsp.compat

import com.mi.onextbox.lsp.DisplayEnhancementThermalSettings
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
        version == SystemAdaptationVersion.ColorOs17 || version == SystemAdaptationVersion.ColorOs16 && "system" in ColorOs16Capabilities.packages

    fun allowsPackage(version: SystemAdaptationVersion, packageName: String): Boolean =
        when (version) {
            SystemAdaptationVersion.ColorOs17 -> true
            SystemAdaptationVersion.ColorOs16 -> packageName in ColorOs16Capabilities.packages
            SystemAdaptationVersion.OxygenOs15 -> packageName in setOf("com.oplus.battery", "com.android.settings",
                SoftwareUpdateSettings.PACKAGE_NAME, SoftwareUpdateSettings.SYSTEM_FILES_PACKAGE_NAME)
        }

    fun allowsFeatureBoolean(version: SystemAdaptationVersion, key: String): Boolean =
        allowsFeatureValue(version, key)

    fun allowsFeatureValue(version: SystemAdaptationVersion, key: String): Boolean =
        when (version) {
            SystemAdaptationVersion.ColorOs17 -> true
            SystemAdaptationVersion.ColorOs16 -> key in ColorOs16Capabilities.featureKeys
            SystemAdaptationVersion.OxygenOs15 -> key in oxygen15Keys
        }

    private val oxygen15Keys = SettingsHomeEntrySettings.keys + SoftwareUpdateSettings.oxygen15Features.map { it.key } +
        setOf(LspConfig.KEY_SETTINGS_APP_INFO_CARD, OtaArtwork.KEY, OtaArtwork.HIDE) + oxygen15RealmeFeatures.map { it.key } +
        setOf(SettingsHomeCleanupSettings.ACCOUNT, SettingsHomeCleanupSettings.UPDATE) +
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
