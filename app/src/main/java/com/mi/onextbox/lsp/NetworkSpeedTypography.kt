package com.mi.onextbox.lsp

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import java.lang.ref.WeakReference
import kotlin.math.abs

internal class NetworkSpeedTypography(
    root: FrameLayout,
    number: TextView,
    unit: TextView,
    private val singleLine: Boolean,
    private val followWeight: Boolean,
    private val customSizeDp: Int?,
    clock: TextView? = null,
) {
    private val rootRef = WeakReference(root)
    private val numberRef = WeakReference(number)
    private val unitRef = WeakReference(unit)
    private var clockRef = WeakReference<TextView>(clock)
    private var appliedClockFace: Typeface? = null
    private var appliedVariation: String? = null
    private var appliedBold: Boolean? = null
    private val numberSize = number.textSize
    private val unitSize = unit.textSize
    private val numberFace = number.typeface
    private val unitFace = unit.typeface
    private val numberVariation = number.fontVariationSettings
    private val unitVariation = unit.fontVariationSettings
    private val numberBold = number.paint.isFakeBoldText
    private val unitBold = unit.paint.isFakeBoldText
    private val scaleX = number.textScaleX
    private val numberY = number.translationY
    private val unitY = unit.translationY
    private var shifted = false
    private val measuringPaint = Paint()
    private val glyph = Rect()
    private var treeRef = WeakReference<ViewTreeObserver>(null)
    private var listener: ViewTreeObserver.OnPreDrawListener? = null

    fun start() {
        update()
        val tree = rootRef.get()?.viewTreeObserver ?: return
        val weak = WeakReference(this)
        val observer = ViewTreeObserver.OnPreDrawListener {
            val current = weak.get()
            var ready = true
            if (current?.listener != null && !HotReloadLifecycle.isRetiring) runCatching { current.update(preDraw = true) }
                .onSuccess { changed ->
                    ready = !changed
                    if (ready && !current.followWeight && !current.singleLine) current.stopObserving()
                }
                .onFailure {
                    current.restore()
                    HookLog.w("ONextBox-NetworkSpeed", "Native typography retained after a display update failure", it)
                }
            ready
        }
        tree.addOnPreDrawListener(observer)
        treeRef = WeakReference(tree)
        listener = observer
    }

    private fun update(preDraw: Boolean = false): Boolean {
        val root = rootRef.get() ?: return false
        val number = numberRef.get() ?: return false
        val unit = unitRef.get() ?: return false
        if (root.visibility != View.VISIBLE) return false
        var changed = false
        if (followWeight) {
            val host = root.rootView
            val clock = clockRef.get()?.takeIf { it.rootView === host }
                ?: host.findViewById<TextView>(root.resources.getIdentifier("clock", "id", "com.android.systemui"))
                    ?.also { clockRef = WeakReference(it) }
            if (clock != null) {
                val face = clock.typeface
                val variation = clock.fontVariationSettings
                val bold = clock.paint.isFakeBoldText
                // Applying variation axes can produce a new Typeface instance. Comparing
                // that instance with the clock every frame would keep canceling pre-draw.
                if (appliedClockFace !== face || appliedVariation != variation || appliedBold != bold) {
                    fun sync(text: TextView) {
                        if (text.typeface !== face) { text.typeface = face; changed = true }
                        if (text.fontVariationSettings != variation) {
                            text.fontVariationSettings = variation
                            changed = true
                        }
                        if (text.paint.isFakeBoldText != bold) {
                            text.paint.isFakeBoldText = bold
                            text.requestLayout()
                            text.invalidate()
                            changed = true
                        }
                    }
                    sync(number)
                    sync(unit)
                    appliedClockFace = face
                    appliedVariation = variation
                    appliedBold = bold
                }
            }
        }
        val requested = customSizeDp?.let {
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, it.coerceIn(2, 14).toFloat(), number.resources.displayMetrics)
        }
        if (singleLine) {
            if (requested == null) return changed
            measuringPaint.set(number.paint)
            measuringPaint.textSize = 100f
            measuringPaint.textScaleX = scaleX
            val content = number.text.toString().ifEmpty { "0123456789" }
            measuringPaint.getTextBounds(content, 0, content.length, glyph)
            val fitted = NetworkSpeedRules.fittedGlyphSize(requested, glyph.height(), 100f, root.height.toFloat())
            measuringPaint.textSize = fitted
            val available = availableWidth(root)?.minus(number.compoundPaddingLeft + number.compoundPaddingRight)
            val size = if (available != null) {
                var candidate = NetworkSpeedRules.fitSingleLine(fitted, scaleX, measuringPaint.measureText(content), available).first
                // Hinting rounds individual glyph advances. The scaled width can still
                // exceed the slot, especially for long rates next to other icons.
                if (candidate < fitted) {
                    measuringPaint.textSize = candidate
                    val width = measuringPaint.measureText(content)
                    if (width > available) candidate *= (available / width)
                }
                candidate
            } else fitted
            changed = setSize(number, size) || changed
        } else if (preDraw && number.height > 0 && unit.height > 0 && root.height > 0) {
            if (requested != null) {
                val unitRequested = requested * unitSize / numberSize.coerceAtLeast(1f)
                val scale = NetworkSpeedRules.stackedScale(
                    glyphHeight(number, requested), glyphHeight(unit, unitRequested),
                    (number.height - number.compoundPaddingTop - number.compoundPaddingBottom).toFloat(),
                    (unit.height - unit.compoundPaddingTop - unit.compoundPaddingBottom).toFloat(),
                    (root.height - root.paddingTop - root.paddingBottom).toFloat(),
                )
                changed = setSize(number, requested * scale) || changed
                changed = setSize(unit, unitRequested * scale) || changed
            }
            // Size or typeface changes invalidate the baseline until the next layout.
            if (!changed) alignRows(root, number, unit)
        }
        return changed
    }

    private fun availableWidth(root: View): Float? {
        val id = root.resources.getIdentifier("status_bar_end_side_container", "id", "com.android.systemui")
        val candidate = root.rootView.findViewById<ViewGroup>(id)
        var ancestor = root.parent
        while (ancestor is View && ancestor !== candidate) ancestor = ancestor.parent
        val limit = if (candidate != null && ancestor === candidate) candidate else root.parent as? ViewGroup ?: return null
        if (limit.width <= 0) return null
        var remaining = limit.width.toFloat()
        var child = root
        while (child !== limit) {
            val parent = child.parent as? ViewGroup ?: return null
            remaining -= parent.paddingLeft + parent.paddingRight
            (child.layoutParams as? ViewGroup.MarginLayoutParams)?.let { remaining -= it.leftMargin + it.rightMargin }
            if (parent is LinearLayout && parent.orientation == LinearLayout.HORIZONTAL) {
                for (index in 0 until parent.childCount) {
                    val sibling = parent.getChildAt(index)
                    if (sibling === child || sibling.visibility == View.GONE) continue
                    remaining -= sibling.measuredWidth
                    (sibling.layoutParams as? ViewGroup.MarginLayoutParams)?.let { remaining -= it.leftMargin + it.rightMargin }
                }
            }
            child = parent
        }
        remaining -= root.paddingLeft + root.paddingRight + root.resources.displayMetrics.density
        return remaining.coerceAtLeast(1f)
    }

    private fun glyphHeight(text: TextView, requested: Float): Float {
        measuringPaint.set(text.paint)
        measuringPaint.textSize = 100f
        val content = text.text.toString()
        measuringPaint.getTextBounds(content, 0, content.length, glyph)
        return glyph.height() * requested / 100f
    }

    private fun alignRows(root: FrameLayout, number: TextView, unit: TextView) {
        if (number.baseline < 0 || unit.baseline < 0 || number.text.isNullOrEmpty() || unit.text.isNullOrEmpty()) return
        val numberBase = number.top + number.baseline + numberY - root.paddingTop
        val unitBase = unit.top + unit.baseline + unitY - root.paddingTop
        number.paint.getTextBounds(number.text.toString(), 0, number.length(), glyph)
        val top = numberBase + glyph.top
        val bottom = numberBase + glyph.bottom
        unit.paint.getTextBounds(unit.text.toString(), 0, unit.length(), glyph)
        val (dyNumber, dyUnit) = NetworkSpeedRules.stackedOffsets(
            top, bottom, unitBase + glyph.top, unitBase + glyph.bottom,
            (root.height - root.paddingTop - root.paddingBottom).toFloat(),
        )
        if (shifted || dyNumber != 0f || dyUnit != 0f) {
            number.translationY = numberY + dyNumber
            unit.translationY = unitY + dyUnit
            shifted = dyNumber != 0f || dyUnit != 0f
        }
    }

    private fun setSize(text: TextView, size: Float): Boolean {
        val previous = text.textSize
        if (abs(previous - size) <= 0.1f) return false
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        return abs(previous - text.textSize) > 0.1f
    }

    private fun stopObserving() {
        val observer = listener ?: return
        val tree = treeRef.get()?.takeIf { it.isAlive } ?: rootRef.get()?.viewTreeObserver
        if (tree?.isAlive == true) tree.removeOnPreDrawListener(observer)
        listener = null
    }

    fun restore() {
        stopObserving()
        numberRef.get()?.let {
            if (shifted) it.translationY = numberY
            if (followWeight) {
                it.typeface = numberFace
                it.fontVariationSettings = numberVariation
                it.paint.isFakeBoldText = numberBold
            }
            if (customSizeDp != null) setSize(it, numberSize)
        }
        unitRef.get()?.let {
            if (shifted) it.translationY = unitY
            if (followWeight) {
                it.typeface = unitFace
                it.fontVariationSettings = unitVariation
                it.paint.isFakeBoldText = unitBold
            }
            if (customSizeDp != null) setSize(it, unitSize)
        }
        shifted = false
    }
}
