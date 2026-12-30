package com.beru.driveline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Original drawn per-model car silhouette in the chosen paint colour,
 *  or the user's own car photo when set. No bundled car artwork. */
class CarHeroView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var accent: Int = Prefs.ACCENTS[0]
        set(v) { field = v; invalidate() }
    var model: CarModel = CarLibrary.MODELS[7]
        set(v) { field = v; invalidate() }
    // Legacy body-style setter kept for compatibility.
    var style: Int = 0
        set(v) { field = v; invalidate() }
    var photo: Bitmap? = null
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var renderCache: Pair<String, Bitmap?>? = null

    private fun loadRender(): Bitmap? {
        renderCache?.let { if (it.first == model.id) return it.second }
        val bmp = try {
            val encoded = context.assets.open("cars/" + model.id + ".b64")
                .bufferedReader().use { it.readText() }
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) { null }
        renderCache = model.id to bmp
        return bmp
    }

    /** Paint tint: colourise the silver base render toward the accent while
     *  keeping luminance (studio shading/reflections preserved). */
    private fun tintPaint(): Paint {
        val r = Color.red(accent) / 255f
        val g = Color.green(accent) / 255f
        val b = Color.blue(accent) / 255f
        // Blend toward white so dark accents still read as glossy paint.
        val tr = 0.35f + 0.65f * r; val tg = 0.35f + 0.65f * g; val tb = 0.35f + 0.65f * b
        val matrix = ColorMatrix(floatArrayOf(
            tr, 0f, 0f, 0f, 0f,
            0f, tg, 0f, 0f, 0f,
            0f, 0f, tb, 0f, 0f,
            0f, 0f, 0f, 1f, 0f))
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
    }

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
        loadRender()?.let { bmp ->
            val scale = minOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * scale; val dh = bmp.height * scale
            canvas.drawBitmap(bmp, null,
                RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), tintPaint())
            return
        }
        val m = model
        val base = h * m.baseY
        stroke.color = 0xFF2A3342.toInt()
        canvas.drawLine(w * 0.04f, base, w * 0.96f, base, stroke)

        val shoulderY = when (m.body) {
            "suv", "mpv", "pickup" -> 0.46f
            "kei" -> 0.48f
            else -> 0.44f
        }
        val rearTopX = when (m.body) {
            "hatch", "kei" -> 0.10f
            "suv", "mpv" -> 0.08f
            "pickup" -> 0.06f
            else -> 0.14f
        }
        val noseX = 0.95f
        // Body silhouette
        paint.color = accent
        val body = Path().apply {
            moveTo(w * 0.05f, base)
            lineTo(w * (rearTopX - 0.02f), h * (shoulderY + 0.08f))
            quadTo(w * rearTopX, h * shoulderY, w * (rearTopX + 0.08f), h * (shoulderY - 0.02f))
            if (m.body == "pickup") {
                // Cab then open bed line
                lineTo(w * m.cabinRear, h * m.roofY)
                quadTo(w * (m.cabinRear + 0.04f), h * (m.roofY - 0.03f),
                    w * (m.cabinRear + 0.10f), h * (m.roofY - 0.03f))
                lineTo(w * m.cabinFront, h * (m.roofY - 0.01f))
                quadTo(w * (m.cabinFront + 0.06f), h * m.roofY, w * 0.80f, h * shoulderY)
            } else {
                lineTo(w * m.cabinRear, h * m.roofY)
                quadTo(w * (m.cabinRear + 0.05f), h * (m.roofY - 0.04f),
                    w * (m.cabinRear + 0.14f), h * (m.roofY - 0.04f))
                lineTo(w * m.cabinFront, h * (m.roofY - 0.02f))
                quadTo(w * (m.cabinFront + 0.09f), h * m.roofY, w * 0.86f, h * shoulderY)
            }
            lineTo(w * 0.93f, h * (shoulderY + 0.07f))
            quadTo(w * noseX, h * (shoulderY + 0.13f), w * 0.94f, base)
            close()
        }
        canvas.drawPath(body, paint)

        // Glasshouse
        paint.color = 0xFF16202E.toInt()
        val glassTop = h * (m.roofY + 0.035f)
        val glassBottom = h * (shoulderY - 0.03f)
        val glass = Path().apply {
            moveTo(w * (m.cabinRear + 0.035f), glassBottom)
            lineTo(w * (m.cabinRear + 0.075f), glassTop)
            lineTo(w * (m.cabinFront - 0.02f), glassTop + h * 0.01f)
            lineTo(w * (m.cabinFront + 0.045f), glassBottom)
            close()
        }
        canvas.drawPath(glass, paint)
        // B-pillar
        stroke.color = accent; stroke.strokeWidth = w * 0.012f
        val pillarX = w * ((m.cabinRear + m.cabinFront) / 2f + 0.02f)
        canvas.drawLine(pillarX, glassTop, pillarX, glassBottom, stroke)

        // Shading band + door cut lines
        paint.color = Color.argb(46, 0, 0, 0)
        canvas.drawRect(w * 0.07f, h * (shoulderY + 0.16f), w * 0.93f, base, paint)
        stroke.color = Color.argb(90, 0, 0, 0); stroke.strokeWidth = 2.5f
        val door1 = w * (m.cabinRear + 0.10f); val door2 = w * (m.cabinFront + 0.02f)
        canvas.drawLine(door1, h * (shoulderY + 0.02f), door1, base - h * 0.04f, stroke)
        canvas.drawLine(door2, h * (shoulderY + 0.02f), door2, base - h * 0.04f, stroke)
        if (m.body == "pickup") {
            val bedX = w * 0.30f
            canvas.drawLine(bedX, h * shoulderY, bedX, base - h * 0.04f, stroke)
        }
        // Handles
        stroke.color = Color.argb(140, 255, 255, 255); stroke.strokeWidth = 3f
        canvas.drawLine(door1 + w * 0.015f, h * (shoulderY + 0.06f),
            door1 + w * 0.055f, h * (shoulderY + 0.06f), stroke)
        canvas.drawLine(door2 - w * 0.055f, h * (shoulderY + 0.06f),
            door2 - w * 0.015f, h * (shoulderY + 0.06f), stroke)
        // Headlight + taillight
        paint.color = 0xFFFFE9A8.toInt()
        canvas.drawOval(RectF(w * 0.875f, h * (shoulderY + 0.05f),
            w * 0.935f, h * (shoulderY + 0.11f)), paint)
        paint.color = 0xFFFF5A5A.toInt()
        canvas.drawOval(RectF(w * 0.055f, h * (shoulderY + 0.05f),
            w * 0.105f, h * (shoulderY + 0.11f)), paint)

        // Wheels with arches
        val r = h * when (m.body) { "suv", "pickup" -> 0.13f; "kei" -> 0.095f; else -> 0.11f }
        val rearWheelX = w * (1f - m.frontWheelX + 0.02f)
        val frontWheelX = w * m.frontWheelX
        paint.color = 0xFF0E1116.toInt()
        canvas.drawCircle(rearWheelX, base, r * 1.18f, paint)
        canvas.drawCircle(frontWheelX, base, r * 1.18f, paint)
        paint.color = 0xFF1B222E.toInt()
        canvas.drawCircle(rearWheelX, base, r, paint)
        canvas.drawCircle(frontWheelX, base, r, paint)
        paint.color = 0xFFC7D2DE.toInt()
        canvas.drawCircle(rearWheelX, base, r * 0.48f, paint)
        canvas.drawCircle(frontWheelX, base, r * 0.48f, paint)
        paint.color = accent
        canvas.drawCircle(rearWheelX, base, r * 0.18f, paint)
        canvas.drawCircle(frontWheelX, base, r * 0.18f, paint)
    }
}
