package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
    /** Shine sweep position 0..1 across the emblem; -1 = off (startup). */
    var shine: Float = -1f
        set(v) { field = v; invalidate() }
    /** Glow/pulse strength 0..1 around the emblem (startup blink). */
    var glow: Float = 0f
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
        // Brand initial: for "H" brands a drawn tapered-vertical H (wide
        // tops narrowing to the crossbar, proper emblem proportions);
        // other brands get large chrome lettering. Original vector work.
        textPaint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFA7AFB9.toInt(), 0xFFF4F7FA.toInt()),
            null, Shader.TileMode.CLAMP)
        val initial = brand.trim().take(1).uppercase()
        val cy = rect.centerY()
        if (glow > 0.01f) {
            val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = boxH * 0.10f
                color = android.graphics.Color.argb(
                    (glow * 140).toInt().coerceIn(0, 255), 200, 220, 255)
            }
            canvas.drawRoundRect(rect, corner, corner, gp)
        }
        if (initial == "H") {
            val chrome = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFF9AA3AE.toInt(),
                        0xFFF4F7FA.toInt(), 0xFF6E767F.toInt()),
                    null, Shader.TileMode.CLAMP)
            }
            val hw = boxW * 0.30f; val hh = boxH * 0.62f
            val top = cy - hh / 2; val bot = cy + hh / 2
            val legTop = hw * 0.34f; val legBot = hw * 0.26f
            fun leg(x0: Float, flip: Boolean) {
                val s = if (flip) -1f else 1f
                val path = Path().apply {
                    moveTo(x0, top)
                    lineTo(x0 + s * legTop, top)
                    lineTo(x0 + s * legBot, cy - hh * 0.07f)
                    lineTo(x0 + s * legBot, cy + hh * 0.07f)
                    lineTo(x0 + s * legTop, bot)
                    lineTo(x0, bot)
                    lineTo(x0 + s * legBot * 0.55f, cy + hh * 0.07f)
                    lineTo(x0 + s * legBot * 0.55f, cy - hh * 0.07f)
                    close()
                }
                canvas.drawPath(path, chrome)
            }
            leg(cx - hw / 2, false); leg(cx + hw / 2, true)
            canvas.drawRect(cx - hw / 2 + legBot * 0.4f, cy - hh * 0.055f,
                cx + hw / 2 - legBot * 0.4f, cy + hh * 0.055f, chrome)
        } else {
            textPaint.textSize = boxH * 0.78f
            canvas.drawText(initial, cx,
                cy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
        if (shine in 0f..1f) {
            val band = boxW * 0.35f
            val sx = rect.left - band + shine * (boxW + band * 2)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(sx, rect.top, sx + band, rect.bottom,
                    intArrayOf(0x00000000, 0x66FFFFFF, 0x00000000),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.clipRect(rect)
            canvas.drawRect(rect, sp); canvas.restore()
        }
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
