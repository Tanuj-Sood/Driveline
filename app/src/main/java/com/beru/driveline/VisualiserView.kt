package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Animated equaliser-style bars shown in the full-screen player when no
 *  album artwork is available. Pure canvas, cheap on old head units. */
class VisualiserView(context: Context) : View(context) {
    var accent: Int = 0xFF4CC2FF.toInt()
    var playing: Boolean = false
        set(value) { field = value; invalidate() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bars = 24
        val gap = width * 0.012f
        val bw = (width - gap * (bars + 1)) / bars
        val mid = height / 2f
        val t = SystemClock.uptimeMillis() / 280.0
        glow.color = accent; glow.alpha = 36
        canvas.drawCircle(width / 2f, mid, minOf(width, height) * 0.42f, glow)
        // Flowing sine ribbons (pink/blue) behind the bars.
        for ((colour, phase, amp) in listOf(
            Triple(0xFFFF5A9E.toInt(), 0.0, 0.30),
            Triple(0xFF4CC2FF.toInt(), 1.7, 0.24),
            Triple(0xFFB79CFF.toInt(), 3.4, 0.18))) {
            val path = android.graphics.Path()
            val ribbon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = height * 0.035f
                strokeCap = Paint.Cap.ROUND; color = colour; alpha = 170 }
            val speed = if (playing) t else 0.0
            for (x in 0..width step 8) {
                val y = mid + (sin(x * 0.012 + speed * 2.2 + phase) *
                    height * amp * (if (playing) 1.0 else 0.35)).toFloat()
                if (x == 0) path.moveTo(0f, y) else path.lineTo(x.toFloat(), y)
            }
            canvas.drawPath(path, ribbon)
        }
        bar.color = accent
        for (i in 0 until bars) {
            val wave = if (playing)
                0.25 + 0.75 * kotlin.math.abs(sin(t + i * 0.55) *
                    sin(t * 0.7 + i * 0.23))
            else 0.12
            val h = (height * 0.72f * wave).toFloat()
            val x = gap + i * (bw + gap)
            rect.set(x, mid - h / 2, x + bw, mid + h / 2)
            canvas.drawRoundRect(rect, bw / 2, bw / 2, bar)
        }
        if (playing) postInvalidateDelayed(50)
    }
}
