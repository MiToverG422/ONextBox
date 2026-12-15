package com.mi.onextbox.lsp

internal object SystemAdaptationDetection {
    val romProperties = listOf(
        "ro.build.version.oplusrom.display",
        "ro.build.version.oplusrom",
    )
    val displayProperties = listOf("ro.build.display.id.show", "ro.build.display.id")
    private val romVersion = Regex("^(?:(?:ColorOS|OxygenOS)\\s*|V)?(\\d+)(?:\\.|$)", RegexOption.IGNORE_CASE)
    private val firmwareVersion = Regex("^[A-Za-z0-9]+_(\\d+)\\.\\d+\\.")

    fun detect(property: (String) -> String?, buildDisplay: String? = null): SystemAdaptationVersion? {
        fun read(key: String) = runCatching { property(key)?.trim() }.getOrNull()
        val confidential = listOf("ro.version.confidential", "persist.version.confidential")
            .any { read(it).equals("true", ignoreCase = true) }
        val keys = if (confidential) romProperties + "ro.build.version.oplusrom.confidential" else romProperties
        val values = keys.mapNotNull(::read)
        if (values.any { it.startsWith("OxygenOS", ignoreCase = true) }) return null
        // Prefer the explicit OS name. Some builds publish only the internal V17.x version.
        val major = values.firstNotNullOfOrNull { romVersion.find(it)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { version -> version >= 10 } }
            ?: (displayProperties.map(::read) + buildDisplay).firstNotNullOfOrNull {
                firmwareVersion.find(it.orEmpty().trim())?.groupValues?.get(1)?.toIntOrNull()
            }
        return SystemAdaptationVersion.ColorOs17.takeIf { major == 17 }
    }
}
