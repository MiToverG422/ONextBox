package com.mi.onextbox.ui.common

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.*
import com.mi.onextbox.lsp.SystemAdaptationVersion

internal enum class FeatureCatalogVersion(val major: Int, val adaptation: SystemAdaptationVersion?) {
    C17(17, SystemAdaptationVersion.ColorOs17),
    C16(16, SystemAdaptationVersion.ColorOs16),
    OxygenOs15(15, SystemAdaptationVersion.OxygenOs15);

    val label: String get() = adaptation?.label ?: "OxygenOS 15"

    companion object {
        fun resolve(saved: Int, detected: Int?): FeatureCatalogVersion =
            entries.find { it.major == saved } ?: entries.find { it.major == detected } ?: C17
    }
}

internal object FeatureCatalogPreference {
    const val KEY = "feature_catalog_coloros_version"
    fun preferences(context: Context) = context.getSharedPreferences("onextbox_prefs", Context.MODE_PRIVATE)
    private val detected by lazy {
        com.mi.onextbox.lsp.SystemAdaptationDetection.detectMajor(
            com.mi.onextbox.lsp.LspPreferenceStore::readSystemPropertyValue, Build.DISPLAY)
    }
    fun current(context: Context) = read(preferences(context))
    fun read(prefs: SharedPreferences) = FeatureCatalogVersion.resolve(prefs.getInt(KEY, 0), detected)
}

internal val LocalFeatureCatalog = compositionLocalOf { FeatureCatalogVersion.C17 }

@Composable
internal fun observeFeatureCatalog(prefs: SharedPreferences): FeatureCatalogVersion {
    var version by remember(prefs) { mutableStateOf(FeatureCatalogPreference.read(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == FeatureCatalogPreference.KEY) version = FeatureCatalogPreference.read(prefs)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        version = FeatureCatalogPreference.read(prefs)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return version
}

@Composable
internal fun rememberSystemAdaptationVersion() = LocalFeatureCatalog.current.adaptation
