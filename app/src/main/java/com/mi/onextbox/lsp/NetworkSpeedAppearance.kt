package com.mi.onextbox.lsp

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference

internal class NetworkSpeedAppearance(
    root: FrameLayout,
    number: TextView,
    unit: TextView,
) {
    private val rootRef = WeakReference(root)
    private val numberRef = WeakReference(number)
    private val unitRef = WeakReference(unit)
    private val width = root.layoutParams.width
    private val numberParams = FrameLayout.LayoutParams(number.layoutParams as FrameLayout.LayoutParams)
    private val gravity = number.gravity
    private val numberText = number.text.toString()
    private val unitText = unit.text.toString()
    private var typography: NetworkSpeedTypography? = null
    private var compact = false
    private var changedUnit = false

    fun apply(hidePerSecond: Boolean, hideUnits: Boolean, singleLine: Boolean,
              followFontWeight: Boolean = false, fontSizeDp: Int? = null) {
        val root = rootRef.get() ?: return
        val number = numberRef.get() ?: return
        val unit = unitRef.get() ?: return
        val text = NetworkSpeedRules.text(numberText, unitText, hidePerSecond, hideUnits, singleLine)
        compact = text.singleLine
        changedUnit = unitText != text.unit
        if (changedUnit) unit.text = text.unit
        if (compact) {
            number.text = text.number
            root.layoutParams = root.layoutParams.apply { width = ViewGroup.LayoutParams.WRAP_CONTENT }
            number.layoutParams = FrameLayout.LayoutParams(numberParams).apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.MATCH_PARENT
                topMargin = 0
                bottomMargin = 0
                gravity = Gravity.CENTER
            }
            number.gravity = Gravity.CENTER
        }
        if (!compact || followFontWeight || fontSizeDp != null) {
            val style = NetworkSpeedTypography(root, number, unit, compact, followFontWeight, fontSizeDp)
            typography = style
            style.start()
        }
    }

    fun restore() {
        typography?.restore()
        typography = null
        val root = rootRef.get() ?: return
        val number = numberRef.get() ?: return
        val unit = unitRef.get() ?: return
        if (compact) {
            root.layoutParams = root.layoutParams.apply { width = this@NetworkSpeedAppearance.width }
            number.layoutParams = FrameLayout.LayoutParams(numberParams)
            number.gravity = gravity
            number.text = numberText
        }
        if (changedUnit) unit.text = unitText
    }
}
