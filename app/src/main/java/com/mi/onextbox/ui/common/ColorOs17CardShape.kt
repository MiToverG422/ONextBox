package com.mi.onextbox.ui.common

import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

internal data class ColorOs17CardShape(
    private val topRadius: Dp,
    private val bottomRadius: Dp,
    private val preferenceGroup: Boolean,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val top = with(density) { topRadius.toPx() }.coerceAtLeast(0f)
        val bottom = with(density) { bottomRadius.toPx() }.coerceAtLeast(0f)
        if (size.width <= 0f || size.height <= 0f || (top == 0f && bottom == 0f)) {
            return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        }

        nativeCardPath?.let { (constructor, addSmoothRoundRect) ->
            val path = Path()
            val bounds = RectF(0f, 0f, size.width, size.height)
            val radii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            val rounded = runCatching {
                val adapter = constructor.newInstance(path, 1)
                val weight = if (preferenceGroup) 2.5f else 3f
                addSmoothRoundRect.invoke(adapter, bounds, radii, Path.Direction.CCW, weight)
                !path.isEmpty
            }.getOrDefault(false)
            if (rounded) return Outline.Generic(path.asComposePath())
        }

        val path = Path()
        val w = size.width
        val h = size.height
        path.moveTo(w / 2, 0f)
        path.cardCorner(w, 0f, -1, 0, 0, 1, w, h, top)
        path.cardCorner(w, h, 0, -1, -1, 0, h, w, bottom)
        path.cardCorner(0f, h, 1, 0, 0, -1, w, h, bottom)
        path.cardCorner(0f, 0f, 0, 1, 1, 0, h, w, top)
        path.close()
        return Outline.Generic(path.asComposePath())
    }
}

// COUI's compatibility contour, expressed in the incoming and outgoing axes of each corner.
private fun Path.cardCorner(
    x: Float, y: Float, ux: Int, uy: Int, vx: Int, vy: Int,
    incoming: Float, outgoing: Float, radius: Float,
) {
    if (radius == 0f) {
        lineTo(x, y)
        return
    }
    val ratio = radius / (minOf(incoming, outgoing) / 2)
    val unit = radius / 100
    val extent = unit * 128.19f * (1 - 0.13877845f * ((ratio - .5f) / .4f).coerceIn(0f, 1f))
    val handle = 83.62f * (1 + .042454004f * ((ratio - .6f) / .3f).coerceIn(0f, 1f))
    fun px(u: Float, v: Float) = x + ux * (unit * u) + vx * (unit * v)
    fun py(u: Float, v: Float) = y + uy * (unit * u) + vy * (unit * v)
    val start = minOf(incoming / 2, extent)
    val end = minOf(outgoing / 2, extent)
    lineTo(x + ux * start, y + uy * start)
    cubicTo(px(handle, 0f), py(handle, 0f), px(67.45f, 4.64f), py(67.45f, 4.64f),
        px(51.16f, 13.36f), py(51.16f, 13.36f))
    cubicTo(px(34.86f, 22.07f), py(34.86f, 22.07f), px(22.07f, 34.86f), py(22.07f, 34.86f),
        px(13.36f, 51.16f), py(13.36f, 51.16f))
    cubicTo(px(4.64f, 67.45f), py(4.64f, 67.45f), px(0f, handle), py(0f, handle),
        x + vx * end, y + vy * end)
}

private val legacyCardPath by lazy {
    runCatching {
        val type = Class.forName("com.oplus.util.OplusRoundRectUtil")
        type.getMethod("getInstance").invoke(null) to
            type.getMethod("getPath", RectF::class.java, Float::class.javaPrimitiveType)
    }.getOrNull()
}

internal fun addLegacySmoothRoundRect(path: Path, bounds: RectF, radius: Float): Boolean {
    val (util, method) = legacyCardPath ?: return false
    return runCatching {
        // The legacy helper reuses its own Path. Copy before releasing its lock.
        synchronized(util) {
            val rounded = method.invoke(util, bounds, radius) as Path
            if (rounded.isEmpty) false else { path.addPath(rounded); true }
        }
    }.getOrDefault(false)
}

internal val supportsWeightedCardCorners: Boolean get() = nativeCardPath != null

private val nativeCardPath by lazy {
    runCatching {
        val adapter = Class.forName("com.oplus.graphics.OplusPathAdapter")
        adapter.getConstructor(Path::class.java, Int::class.javaPrimitiveType) to adapter.getMethod(
            "addSmoothRoundRect",
            RectF::class.java,
            FloatArray::class.java,
            Path.Direction::class.java,
            Float::class.javaPrimitiveType,
        )
    }.getOrNull()
}
