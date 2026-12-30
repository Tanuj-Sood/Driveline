package com.beru.driveline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Original drawn car silhouettes (4 body styles) in the chosen paint colour,
 *  or the user's own car photo when set. No bundled car artwork. */
class CarHeroView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var accent: Int = Prefs.ACCENTS[0]
        set(v) { field = v; invalidate() }
    var style: Int = 0
        set(v) { field = v; invalidate() }
    var photo: Bitmap? = null
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFF2A3342.toInt()
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f || h == 0f) return
        photo?.let { bmp ->
            val scale = minOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * scale; val dh = bmp.height * scale
            canvas.drawBitmap(bmp, null,
                RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), bmpPaint)
            return
        }
        val base = h * 0.80f
        canvas.drawLine(w * 0.04f, base, w * 0.96f, base, ground)
        // Roofline height/shape per body style: sedan, hatch, SUV, sports
        val roofY = when (style) { 1 -> 0.22f; 2 -> 0.12f; 3 -> 0.34f; else -> 0.20f }
        val rearX = when (style) { 1 -> 0.20f; 2 -> 0.14f; 3 -> 0.30f; else -> 0.34f }
        val frontX = when (style) { 2 -> 0.82f; 3 -> 0.72f; else -> 0.68f }
        paint.color = accent
        val body = Path().apply {
            moveTo(w * 0.06f, base)
            lineTo(w * 0.10f, h * 0.54f)
            quadTo(w * 0.12f, h * 0.46f, w * 0.22f, h * 0.44f)
            lineTo(w * rearX, h * roofY)
            quadTo(w * (rearX + 0.05f), h * (roofY - 0.04f), w * (rearX + 0.14f), h * (roofY - 0.04f))
            lineTo(w * frontX, h * (roofY - 0.02f))
            quadTo(w * (frontX + 0.08f), h * roofY, w * 0.86f, h * 0.44f)
            lineTo(w * 0.93f, h * 0.52f)
            quadTo(w * 0.96f, h * 0.58f, w * 0.95f, base)
            close()
        }
        canvas.drawPath(body, paint)
        paint.color = 0xFF0E1116.toInt()
        val r = h * 0.11f
        canvas.drawCircle(w * 0.25f, base, r, paint)
        canvas.drawCircle(w * 0.76f, base, r, paint)
        paint.color = accent
        canvas.drawCircle(w * 0.25f, base, r * 0.45f, paint)
        canvas.drawCircle(w * 0.76f, base, r * 0.45f, paint)
    }
}
