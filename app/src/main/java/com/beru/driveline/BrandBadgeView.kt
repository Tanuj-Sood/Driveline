package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Prominent original chrome brand emblem: metallic rounded-rect badge with
 * the brand initial large plus the full brand wordmark beneath it, drawn in
 * chrome-gradient lettering. Typographic only — no manufacturer artwork.
 * Used on startup, home (above the model title) and the car picker.
 * Sized by its layout bounds; give it a wide box (e.g. 220x120dp).
 */
class BrandBadgeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var brand: String = ""
        set(v) { field = v; invalidate() }
    /** Kept for compatibility; the emblem is always chrome now. */
    var chrome: Boolean = true
    var accent: Int = Prefs.ACCENTS[0]
        set(v) { field = v; invalidate() }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f || h == 0f || brand.isBlank()) return
        val cx = w / 2
        // Emblem box occupies the top ~68%, wordmark below it.
        val boxH = h * 0.66f
        val boxW = minOf(w * 0.92f, boxH * 1.45f)
        val rect = RectF(cx - boxW / 2, h * 0.03f, cx + boxW / 2, h * 0.03f + boxH)
        val corner = boxH * 0.24f
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(0xFF33373E.toInt(), 0xFF0B0C0E.toInt(), 0xFF22252B.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, corner, corner, fill)
        fill.shader = null
        ring.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFF8E959E.toInt(),
                0xFFF2F5F8.toInt(), 0xFF596069.toInt()),
            null, Shader.TileMode.CLAMP)
        ring.strokeWidth = maxOf(3f, boxH * 0.045f)
        canvas.drawRoundRect(rect, corner, corner, ring)
        // Inner hairline for a machined-metal edge.
        ring.strokeWidth = maxOf(1.5f, boxH * 0.014f)
        val inset = boxH * 0.07f
        canvas.drawRoundRect(
            RectF(rect.left + inset, rect.top + inset,
                rect.right - inset, rect.bottom - inset),
            corner * 0.8f, corner * 0.8f, ring)
        ring.shader = null
        // Brand initial, large chrome lettering.
        textPaint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFA7AFB9.toInt(), 0xFFF4F7FA.toInt()),
            null, Shader.TileMode.CLAMP)
        textPaint.textSize = boxH * 0.78f
        val initial = brand.trim().take(1).uppercase()
        val cy = rect.centerY()
        canvas.drawText(initial, cx,
            cy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        // Full wordmark under the emblem, letter-spaced chrome.
        val name = brand.uppercase()
        var size = h * 0.20f
        textPaint.textSize = size
        val spaced = name.toCharArray().joinToString(" ")
        val measured = textPaint.measureText(spaced)
        if (measured > w * 0.96f) {
            size *= (w * 0.96f) / measured
            textPaint.textSize = size
        }
        val wy = h * 0.86f
        canvas.drawText(spaced, cx,
            wy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.shader = null
    }
}
