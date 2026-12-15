package com.mi.onextbox.lsp

import java.lang.reflect.Executable

/** Each option owns its lookups and callbacks. An empty plan never opens an APK. */
internal object InstallerHookPlan {
    private val installer = mapOf(InstallerCleanupSettings.NATIVE_UI to setOf("native"))
    private val detail = mapOf(
        InstallerCleanupSettings.APP_REMOVE_ADS to setOf("market-card", "recommend", "cancel", "risk-ad"),
        InstallerCleanupSettings.APP_BLOCK_NETWORK to setOf("network", "fast-prepare"),
        InstallerCleanupSettings.APP_SKIP_SCAN to setOf("scan-card", "route", "plain"),
        InstallerCleanupSettings.APP_HIDE_COLLECTION_NOTICE to setOf("collection-notice"),
    )

    fun forPackage(packageName: String): Map<String, Set<String>> = when (packageName) {
        InstallerCleanupSettings.PACKAGE_INSTALLER -> installer
        InstallerCleanupSettings.APP_DETAIL -> detail
        else -> emptyMap()
    }

    // DEX target arrays also contain callers selected for deoptimization. Only the
    // following slots had callbacks in the predecessor and can be retired.
    fun <T> previousBindings(group: String, methods: List<T>): List<T> = when (group) {
        "native" -> methods.filterIndexed { index, _ -> index == 0 || index == 3 }
        "network" -> methods
        "market-card", "plain", "cancel" -> methods.take(2)
        "recommend" -> methods.take(3)
        "risk-ad", "fast-prepare", "scan-card", "route", "collection-notice" -> methods.take(1)
        else -> emptyList()
    }

    fun legacyNativeTarget(target: Executable): Boolean = when (target.declaringClass.name) {
        "android.content.Intent" -> target.name == "setClass"
        "android.content.res.Resources", "android.content.res.TypedArray",
        "android.content.res.Resources\$Theme", "android.content.res.ResourcesImpl\$ThemeImpl" ->
            target.name in setOf("getColor", "getColorStateList", "getDrawable", "getDrawableForDensity",
                "getValue", "getValueForDensity", "resolveAttribute", "obtainAttributes",
                "obtainStyledAttributes", "resolveAttributes")
        else -> false
    }
}
