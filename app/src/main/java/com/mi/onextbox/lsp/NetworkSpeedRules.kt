package com.mi.onextbox.lsp

internal object NetworkSpeedRules {
    data class Text(val number: String, val unit: String, val singleLine: Boolean)

    fun hideLowSpeed(bytesPerSecond: Long, enabled: Boolean, thresholdKbps: Int): Boolean =
        enabled && bytesPerSecond >= 0 && bytesPerSecond < thresholdKbps.coerceIn(
            NetworkSpeedSettings.MIN_THRESHOLD_KBPS, NetworkSpeedSettings.MAX_THRESHOLD_KBPS,
        ).toLong() * 1024L

    fun refreshDelay(original: Long, custom: Boolean, intervalMs: Int = 1000): Long =
        if (custom && original > 0L) intervalMs.coerceIn(500, 10000).toLong() else original

    fun fittedGlyphSize(requested: Float, measuredAtReferenceSize: Int, referenceSize: Float, available: Float): Float {
        if (measuredAtReferenceSize <= 0 || available <= 0f || !requested.isFinite() || requested <= 0f) return requested
        return requested.coerceAtMost(available * referenceSize / measuredAtReferenceSize)
    }

    // The native views both fill the parent, with opposite margins. Their heights
    // overlap, so the two actual glyph runs must also fit a shared height budget.
    fun stackedScale(
        numberHeight: Float, unitHeight: Float, numberSlot: Float, unitSlot: Float, available: Float,
    ): Float {
        if (numberHeight <= 0f || unitHeight <= 0f || numberSlot <= 0f || unitSlot <= 0f || available <= 1f) return 1f
        return minOf(1f, numberSlot / numberHeight, unitSlot / unitHeight, (available - 1f) / (numberHeight + unitHeight))
    }

    fun stackedOffsets(
        numberTop: Float, numberBottom: Float, unitTop: Float, unitBottom: Float, height: Float,
    ): Pair<Float, Float> {
        val overlap = numberBottom + 1f - unitTop
        if (height <= 0f || overlap <= 0f || numberTop >= numberBottom || unitTop >= unitBottom) return 0f to 0f
        val above = numberTop.coerceAtLeast(0f)
        val below = (height - unitBottom).coerceAtLeast(0f)
        val up = maxOf(overlap / 2f, overlap - below).coerceAtMost(above)
        return -up to (overlap - up).coerceAtMost(below)
    }

    fun fitSingleLine(size: Float, scaleX: Float, textWidth: Float, available: Float): Pair<Float, Float> {
        if (textWidth <= 0f || available <= 0f || !textWidth.isFinite() || !available.isFinite()) return size to scaleX
        val ratio = (available / textWidth).coerceAtMost(1f)
        return (size * ratio) to scaleX
    }

    fun text(number: String, unit: String, hidePerSecond: Boolean, hideUnits: Boolean, singleLine: Boolean): Text {
        val slash = unit.lastIndexOf('/')
        val measure = if (slash >= 0) unit.substring(0, slash) else unit
        val rate = if (slash >= 0) unit.substring(slash) else ""
        val suffix = (if (hideUnits) "" else measure.trim()) + (if (hidePerSecond) "" else rate.trim())
        val compact = singleLine || suffix.isEmpty()
        val display = if (compact && suffix.isNotEmpty()) {
            number + (if (suffix.startsWith('/')) "" else " ") + suffix
        } else number
        return Text(display, if (compact) "" else suffix, compact)
    }
}
