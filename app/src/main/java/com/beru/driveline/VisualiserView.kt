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
