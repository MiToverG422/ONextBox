package com.mi.onextbox.lsp

import android.os.Build

/** Read-only device detection, shared by the app and injected processes. */
internal object SystemAdaptationDetector {
    private val detected by lazy {
        SystemAdaptationDetection.detect(
            LspPreferenceStore::readSystemPropertyValue,
            runCatching { Build.DISPLAY }.getOrNull(),
        )
    }
    val supported: Boolean get() = detected == SystemAdaptationVersion.ColorOs17

    fun current(): SystemAdaptationVersion = detected ?: SystemAdaptationVersion.Unsupported
}
