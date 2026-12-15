package com.mi.onextbox.lsp.compat

import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.lsp.SystemAdaptationDetector

internal object AdaptationRuntimePolicy {
    // Never publish or execute retired feature flags, even when importing an older backup.
    val retiredKeys = setOf(
        "native_notification_bubbles", "extreme_refresh_165_enabled", "assistant_gesture_circle_enabled",
        "settings_oneplus_direct_account", "ota_vpn_system_files", "mobile_network_hide_smart_cloud_acceleration",
    )
    val retiredPackages = setOf(
        "com.android.providers.downloads", "com.oplus.mediacontroller", "com.oplus.phonemanager",
        "com.oplus.securepay", "net.oneplus.weather",
    )

    fun allowsHook(owner: SystemAdaptationVersion, selected: SystemAdaptationVersion): Boolean =
        owner == SystemAdaptationVersion.ColorOs17 && owner == selected

    fun allowsSystemServer(version: SystemAdaptationVersion) = version == SystemAdaptationVersion.ColorOs17

    fun allowsPackage(version: SystemAdaptationVersion, packageName: String): Boolean =
        version == SystemAdaptationVersion.ColorOs17 && packageName !in retiredPackages

    fun allowsFeatureBoolean(version: SystemAdaptationVersion, key: String) = allowsFeatureValue(version, key)

    fun allowsFeatureValue(version: SystemAdaptationVersion, key: String): Boolean =
        version == SystemAdaptationVersion.ColorOs17 && key !in retiredKeys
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

internal object AdaptationHookGate : AdaptationProfileGate({ !SafeModeRuntime.blocked }, SystemAdaptationDetector::current)
