package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** Original speed gauge dial (GPS km/h; 0 when unavailable). Pure canvas. */
class SpeedGaugeView(context: Context) : android.view.View(context) {
    var speedKmh: Float = 0f
        set(v) { field = v.coerceIn(0f, 240f); invalidate() }
    var accent: Int = 0xFFFF3B30.toInt()
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Theme.TEXT_SECONDARY
    }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = accent
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Theme.TEXT_PRIMARY; textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Theme.TEXT_SECONDARY; textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height * 0.58f
        val r = minOf(width, height) * 0.42f
        if (r <= 0f) return
        rect.set(cx - r, cy - r, cx + r, cy + r)
        arc.strokeWidth = r * 0.14f; arc.color = Theme.SURFACE_CONTROL
        canvas.drawArc(rect, 150f, 240f, false, arc)
        arc.color = accent
        canvas.drawArc(rect, 150f, 240f * (speedKmh / 240f), false, arc)
        tick.strokeWidth = r * 0.03f
        for (i in 0..12) {
            val a = Math.toRadians((150f + i * 20f).toDouble())
            canvas.drawLine(
                cx + (r * 0.78f * cos(a)).toFloat(), cy + (r * 0.78f * sin(a)).toFloat(),
                cx + (r * 0.88f * cos(a)).toFloat(), cy + (r * 0.88f * sin(a)).toFloat(), tick)
        }
        val na = Math.toRadians((150f + 240f * (speedKmh / 240f)).toDouble())
        needle.color = accent; needle.strokeWidth = r * 0.05f
        canvas.drawLine(cx, cy,
            cx + (r * 0.72f * cos(na)).toFloat(), cy + (r * 0.72f * sin(na)).toFloat(), needle)
        text.textSize = r * 0.52f
        canvas.drawText(speedKmh.toInt().toString(), cx, cy + r * 0.42f, text)
        unit.textSize = r * 0.22f
        canvas.drawText("km/h", cx, cy + r * 0.68f, unit)
    }
}
