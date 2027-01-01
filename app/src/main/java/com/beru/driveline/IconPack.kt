package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Driveline's own drawn icon pack: one stroke weight, round caps,
 *  themed colour, consistent optical size. No copied artwork. */
class IconView(context: Context, var kind: Kind) : View(context) {
    enum class Kind { NAV, MUSIC, PHONE, APPS, DISPLAY, VOICE, SETTINGS,
        ENGINE, SPORT, EQ, PIN, BLUETOOTH, UPDATE, GPS, CAR, DOOR, FUEL,
        LIGHT, PLAY, PAUSE, NEXT, PREV, CLOSE, WARN, CAMERA }

    var tint: Int = Theme.TEXT_PRIMARY
        set(v) { field = v; invalidate() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val u = minOf(w, h) / 24f
        stroke.color = tint; fill.color = tint
        // Thicker stroke stays crisp at low-density head-unit resolutions.
        stroke.strokeWidth = 2.3f * u
        fun x(v: Float) = w / 2 + (v - 12) * u
        fun y(v: Float) = h / 2 + (v - 12) * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            canvas.drawLine(x(x1), y(y1), x(x2), y(y2), stroke)
        fun circle(cx: Float, cy: Float, r: Float, filled: Boolean = false) =
            canvas.drawCircle(x(cx), y(cy), r * u, if (filled) fill else stroke)
        fun path(pts: List<Pair<Float, Float>>, close: Boolean = false,
                 filled: Boolean = false) {
            val p = Path()
            pts.forEachIndexed { i, (px, py) ->
                if (i == 0) p.moveTo(x(px), y(py)) else p.lineTo(x(px), y(py)) }
            if (close) p.close()
            canvas.drawPath(p, if (filled) fill else stroke)
        }
        fun arc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) =
            canvas.drawArc(RectF(x(cx - r), y(cy - r), x(cx + r), y(cy + r)),
                start, sweep, false, stroke)
        when (kind) {
            Kind.NAV -> { // navigation arrow in a ring
                circle(12f, 12f, 9.5f)
                path(listOf(16.5f to 7.5f, 13.8f to 16.5f, 11.6f to 12.4f,
                    7.5f to 10.2f), close = true, filled = true) }
            Kind.MUSIC -> {
                line(9f, 18f, 9f, 6f); line(18f, 16f, 18f, 4.5f)
                line(9f, 6f, 18f, 4.5f)
                circle(6.6f, 18f, 2.6f, true); circle(15.6f, 16f, 2.6f, true) }
            Kind.PHONE -> path(listOf(6f to 3.5f, 9f to 3.5f, 10.5f to 8f,
                8.6f to 10f, 10f to 13f, 13f to 15.4f, 15f to 13.6f,
                19.5f to 15f, 19.5f to 19f, 16.5f to 20f, 8f to 16f,
                4.5f to 8f), close = true)
            Kind.APPS -> for (r in 0..2) for (c in 0..2)
                circle(5.5f + c * 6.5f, 5.5f + r * 6.5f, 1.7f, true)
            Kind.DISPLAY -> { // sun / brightness
                circle(12f, 12f, 4f)
                for (i in 0 until 8) { val a = i * Math.PI / 4
                    line(12f + 6.2f * cos(a).toFloat(), 12f + 6.2f * sin(a).toFloat(),
                         12f + 8.6f * cos(a).toFloat(), 12f + 8.6f * sin(a).toFloat()) } }
            Kind.VOICE -> { // mic
                canvas.drawRoundRect(RectF(x(9.5f), y(3f), x(14.5f), y(13f)),
                    2.5f * u, 2.5f * u, stroke)
                arc(12f, 12f, 6f, 0f, 180f); line(12f, 18f, 12f, 21f)
                line(8.5f, 21f, 15.5f, 21f) }
            Kind.SETTINGS -> { // gear
                circle(12f, 12f, 3.2f)
                for (i in 0 until 8) { val a = i * Math.PI / 4
                    line(12f + 5.6f * cos(a).toFloat(), 12f + 5.6f * sin(a).toFloat(),
                         12f + 8.4f * cos(a).toFloat(), 12f + 8.4f * sin(a).toFloat()) } }
            Kind.ENGINE -> path(listOf(4f to 10f, 7f to 10f, 7f to 7f, 12f to 7f,
                12f to 10f, 17f to 10f, 20f to 13f, 20f to 18f, 6f to 18f,
                6f to 13f, 4f to 13f), close = true)
            Kind.SPORT -> { arc(12f, 14f, 8.5f, 180f, 180f)
                line(12f, 14f, 16.5f, 8.5f); circle(12f, 14f, 1.4f, true)
                line(3.5f, 19f, 20.5f, 19f) }
            Kind.EQ -> { for ((i, top) in listOf(8f, 4f, 11f).withIndex()) {
                    val cx = 6f + i * 6f; line(cx, 4f, cx, 20f)
                    circle(cx, top + 4f, 2.2f, true) } }
            Kind.PIN -> { path(listOf(12f to 21f, 6f to 13f, 6f to 9f))
                arc(12f, 9.5f, 6f, 140f, 260f); circle(12f, 9.5f, 2.4f, true) }
            Kind.BLUETOOTH -> path(listOf(8f to 6f, 16f to 12f, 12f to 16f,
                12f to 4f, 16f to 8f, 8f to 18f))
            Kind.UPDATE -> { line(12f, 4f, 12f, 15f)
                path(listOf(7f to 10.5f, 12f to 15.5f, 17f to 10.5f))
                line(4.5f, 20f, 19.5f, 20f) }
            Kind.GPS -> { circle(12f, 12f, 2f, true); circle(12f, 12f, 6f)
                line(12f, 2.5f, 12f, 6f); line(12f, 18f, 12f, 21.5f)
                line(2.5f, 12f, 6f, 12f); line(18f, 12f, 21.5f, 12f) }
            Kind.CAR -> { path(listOf(4f to 16f, 5.5f to 10f, 9f to 6.5f,
                    15f to 6.5f, 18.5f to 10f, 20f to 16f))
                line(4f, 16f, 20f, 16f)
                circle(7.5f, 17.5f, 1.8f, true); circle(16.5f, 17.5f, 1.8f, true) }
            Kind.DOOR -> { canvas.drawRect(RectF(x(6f), y(3.5f), x(16f),
                    y(20.5f)), stroke); circle(13.8f, 12f, 1.1f, true) }
            Kind.FUEL -> { canvas.drawRect(RectF(x(5f), y(4f), x(14f),
                    y(20f)), stroke)
                line(7.5f, 7f, 11.5f, 7f); line(7.5f, 10.5f, 11.5f, 10.5f)
                path(listOf(14f to 9f, 18f to 12f, 18f to 18f)) }
            Kind.LIGHT -> { circle(12f, 10f, 5.5f)
                line(9.5f, 19f, 14.5f, 19f); line(10.5f, 21.5f, 13.5f, 21.5f) }
            Kind.PLAY -> path(listOf(8f to 5f, 19f to 12f, 8f to 19f),
                close = true, filled = true)
            Kind.PAUSE -> { line(8.5f, 5f, 8.5f, 19f); line(15.5f, 5f, 15.5f, 19f) }
            Kind.NEXT -> { path(listOf(6f to 5f, 15f to 12f, 6f to 19f),
                    close = true, filled = true); line(18f, 5f, 18f, 19f) }
            Kind.PREV -> { path(listOf(18f to 5f, 9f to 12f, 18f to 19f),
                    close = true, filled = true); line(6f, 5f, 6f, 19f) }
            Kind.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            Kind.WARN -> { path(listOf(12f to 4f, 21f to 19f, 3f to 19f),
                    close = true); line(12f, 10f, 12f, 14.5f)
                circle(12f, 16.8f, 1.1f, true) }
            Kind.CAMERA -> { canvas.drawRoundRect(RectF(x(3.5f), y(7.5f),
                    x(20.5f), y(18.5f)), 2f * u, 2f * u, stroke)
                circle(12f, 13f, 3.4f); line(8f, 7.5f, 10f, 5f)
                line(10f, 5f, 14f, 5f); line(14f, 5f, 16f, 7.5f) }
        }
    }
}
