package com.mi.onextbox.lsp

internal object TrafficManagementRules {
    const val PACKAGE_NAME = "com.oplus.trafficmonitor"
    const val ROAMING_ACTION = "oplus.intent.acton.RoamingState"
    const val ROAMING_FEATURE = "com.oplus.trafficmonitor.customize_roaming_reduction"
    const val LIMIT_FEATURE = "com.oplus.trafficmonitor.customize_traffic_limit"
    val hiddenFeatures = setOf(
        "oplus.simsettings.restrict_hide",
        "com.oplus.trafficmonitor.disable_close_restrict_background",
    )

    fun overrideList(key: Any?) = key is String && key in hiddenFeatures
    fun overrideLimit(key: Any?) = key == LIMIT_FEATURE

    val hiddenPackages = setOf("com.nearme.deamon", "com.redteamobile.roaming.deamon")

    // Network policies apply to the entire UID. Exclude system, isolated and SDK sandbox UIDs.
    fun isApplicationUid(uid: Int): Boolean = uid >= 0 && uid % 100_000 in 10_000..19_999

    fun roamingMode(saved: Int?, backgroundRestricted: Boolean): Int =
        saved?.takeIf { it in 0..2 } ?: if (backgroundRestricted) 1 else 0

    fun isRoamingChoiceAdapter(adapterClass: String, items: List<String?>, labels: List<String>): Boolean =
        adapterClass.startsWith("androidx.appcompat.app.AlertController\$") &&
            labels.size == 3 && labels.all { it.isNotBlank() } && labels.distinct().size == 3 && items == labels
}
