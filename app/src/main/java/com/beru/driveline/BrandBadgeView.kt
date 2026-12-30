package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Original typographic brand badge: brand name in clean lettering inside a
 * simple roundel ring. Text only — no manufacturer logo artwork.
 */
class BrandBadgeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var brand: String = ""
        set(v) { field = v; invalidate() }
    var chrome: Boolean = false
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
        color = Theme.TEXT_PRIMARY
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f || h == 0f || brand.isBlank()) return
        val cx = w / 2; val cy = h / 2
        val r = minOf(w, h) / 2 - 4f
        if (chrome) {
            // Original chrome emblem: rounded-rect outline, metallic
            // gradient stroke, brand initial in chrome lettering.
            val rect = RectF(cx - r * 1.25f, cy - r * 0.82f, cx + r * 1.25f, cy + r * 0.82f)
            fill.shader = android.graphics.LinearGradient(0f, rect.top, 0f, rect.bottom,
                intArrayOf(0xFF2A2F36.toInt(), 0xFF0B0D10.toInt(), 0xFF1C2129.toInt()),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, r * 0.28f, r * 0.28f, fill)
            fill.shader = null
            ring.shader = android.graphics.LinearGradient(rect.left, rect.top,
                rect.right, rect.bottom,
                intArrayOf(0xFFF8FAFC.toInt(), 0xFF8A939E.toInt(),
                    0xFFE8EDF2.toInt(), 0xFF5B646E.toInt()),
                null, android.graphics.Shader.TileMode.CLAMP)
            ring.strokeWidth = r * 0.06f
            canvas.drawRoundRect(rect, r * 0.28f, r * 0.28f, ring)
            ring.shader = null
            textPaint.shader = android.graphics.LinearGradient(0f, cy - r * 0.5f,
                0f, cy + r * 0.5f,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFF9AA5B1.toInt(), 0xFFE8EDF2.toInt()),
                null, android.graphics.Shader.TileMode.CLAMP)
            textPaint.textSize = r * 0.95f
            val initial = brand.trim().take(1).uppercase()
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(initial, cx, baseline, textPaint)
            textPaint.shader = null
            return
        }
        // Roundel: dark disc, accent ring, thin inner ring.
        fill.color = 0xE6101620.toInt()
        canvas.drawCircle(cx, cy, r, fill)
        ring.color = accent; ring.strokeWidth = r * 0.07f
        canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2, ring)
        ring.color = Theme.STROKE_STRONG; ring.strokeWidth = r * 0.025f
        canvas.drawCircle(cx, cy, r * 0.84f, ring)
        // Brand name, fitted to the disc width.
        val name = brand.uppercase()
        var size = r * 0.42f
        textPaint.textSize = size
        val maxWidth = r * 1.5f
        val measured = textPaint.measureText(name)
        if (measured > maxWidth) {
            size *= maxWidth / measured
            textPaint.textSize = size
        }
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(name, cx, baseline, textPaint)
        // Small accent ticks top and bottom of the ring.
        fill.color = accent
        canvas.drawCircle(cx, cy - r, r * 0.05f, fill)
        canvas.drawCircle(cx, cy + r, r * 0.05f, fill)
    }
}
