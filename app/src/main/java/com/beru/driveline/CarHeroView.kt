package com.beru.driveline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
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
    /** Car paint colour (separate from UI accent). */
    var paintColor: Int = Prefs.PAINTS[2].second
        set(v) { if (field != v) { field = v; tintedCache = null; invalidate() } }
    /** Light-sweep position 0..1 during the drive-in animation; -1 = off. */
    var sweep: Float = -1f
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
        } catch (_: Throwable) { null }
        renderCache = model.id to bmp
        return bmp
    }

    private var tintedCache: Pair<String, Bitmap?>? = null
    private var tintingKey: String? = null

    /**
     * Paint the silver studio render in [paintColor]. Per-pixel, cached:
     * bright low-saturation pixels (the silver body) are remapped through the
     * paint colour with luminance shading plus a white highlight term, so even
     * black paint stays glossy. Dark/saturated pixels (glass, tyres, lights,
     * studio background) are preserved. Runs off the UI thread.
     */
    private fun tintedRender(base: Bitmap): Bitmap? {
        val key = model.id + ":" + paintColor
        tintedCache?.let { if (it.first == key) return it.second }
        if (tintingKey == key) return null
        tintingKey = key
        thread {
            val out = try { applyPaint(downscale(base), paintColor) }
                catch (_: Throwable) { null }
            Handler(Looper.getMainLooper()).post {
                if (tintingKey == key) {
                    tintedCache = key to out; tintingKey = null; invalidate()
                }
            }
        }
        return null
    }

    /** Cap tint work at 640px wide: per-pixel loop must stay cheap on Go units. */
    private fun downscale(b: Bitmap): Bitmap {
        if (b.width <= 640) return b
        val h = (b.height * 640f / b.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(b, 640, h, true)
    }

    private fun applyPaint(base: Bitmap, paint: Int): Bitmap {
        val w = base.width; val h = base.height
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        val pr = Color.red(paint) / 255f
        val pg = Color.green(paint) / 255f
        val pb = Color.blue(paint) / 255f
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            val sat = if (mx == 0f) 0f else (mx - mn) / mx
            // Body panels are neutral + mid-bright. Tighter mask than v0.3
            // (which tinted glass reflections, floor and chrome): saturation
            // ceiling lowered, luminance floor raised, and the mask fades
            // toward the bottom so wheels/floor reflection stay natural.
            val yFrac = (i / w).toFloat() / h
            val floorFade = if (yFrac < 0.68f) 1f
                else max(0.18f, 1f - (yFrac - 0.68f) / 0.32f * 0.82f)
            val mask = clamp01((lum - 0.28f) / 0.15f) *
                clamp01((0.24f - sat) / 0.13f) * floorFade
            if (mask <= 0.001f) continue
            // Shading normalised around the render's mid-panel luminance so
            // the chosen paint reads at its true hue, panels keep depth.
            val shade = (lum / 0.62f).toDouble().pow(0.85).toFloat()
                .coerceIn(0.22f, 1.28f)
            val hlBase = max(0f, (lum - 0.82f) / 0.18f)
            val hl = hlBase * hlBase * 0.5f
            // Glossy black: lift the base to charcoal, keep strong
            // luminance modelling + a bright rim/highlight term so panels,
            // shoulder line and reflections read against the dark backdrop
            // instead of vanishing into it.
            val paintLum = 0.299f * pr + 0.587f * pg + 0.114f * pb
            val dark = paintLum < 0.10f
            val rim = if (dark) max(0f, (lum - 0.55f) / 0.45f).let { it * it * 0.55f } else 0f
            val lift = if (dark) 0.10f + 0.22f * clamp01((lum - 0.28f) / 0.6f) else 0f
            val hl2 = if (dark) hl * 1.6f else hl
            val nr = min(1f, pr * shade * (1f - hl2) + hl2 + lift + rim)
            val ng = min(1f, pg * shade * (1f - hl2) + hl2 + lift + rim)
            val nb = min(1f, pb * shade * (1f - hl2) + hl2 + lift * 1.08f + rim)
            pixels[i] = Color.rgb(
                (255 * (r * (1 - mask) + nr * mask)).toInt(),
                (255 * (g * (1 - mask) + ng * mask)).toInt(),
                (255 * (b * (1 - mask) + nb * mask)).toInt())
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun clamp01(v: Float) = max(0f, min(1f, v))

    /** Diagonal light band sweeping across the car during drive-in. */
    private fun drawSweep(canvas: Canvas, rect: RectF) {
        if (sweep < 0f || sweep > 1f) return
        val band = rect.width() * 0.28f
        val x = rect.left - band + sweep * (rect.width() + band * 2)
        val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(x, rect.top, x + band, rect.bottom,
                intArrayOf(0x00000000, 0x38FFFFFF, 0x00000000),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.clipRect(rect)
        canvas.drawRect(rect, sweepPaint)
        canvas.restore()
    }


    /** Subtle radial studio light + floor glow so the car (especially in
     *  black paint) separates from the black home background. */
    private fun drawStudioBackdrop(canvas: Canvas, w: Float, h: Float) {
        try {
            val cx = w / 2f; val cy = h * 0.46f
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx, cy, max(w, h) * 0.62f,
                    intArrayOf(0xFF2B3038.toInt(), 0xFF14161A.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.scale(1f, 0.72f, cx, cy)
            canvas.drawCircle(cx, cy, max(w, h) * 0.62f, glow); canvas.restore()
            val floor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx, h * 0.86f, w * 0.48f,
                    intArrayOf(0x3D9FB4CC, 0x00000000), null, Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.scale(1f, 0.16f, cx, h * 0.86f)
            canvas.drawCircle(cx, h * 0.86f, w * 0.48f, floor); canvas.restore()
            // Ground logo light: theme-tinted emblem glow projected on
            // the floor under the car (drawn, flattened ellipse + initial).
            val ground = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx, h * 0.90f, w * 0.30f,
                    intArrayOf(Theme.alpha(Theme.ACCENT, 90), 0x00000000),
                    null, Shader.TileMode.CLAMP) }
            canvas.save(); canvas.scale(1f, 0.14f, cx, h * 0.90f)
            canvas.drawCircle(cx, h * 0.90f, w * 0.30f, ground); canvas.restore()
            val initial = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Theme.alpha(Theme.ACCENT, 120)
                textAlign = Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                textSize = h * 0.16f }
            canvas.save(); canvas.scale(1.6f, 0.32f, cx, h * 0.92f)
            canvas.drawText(model.brand.take(1).uppercase(), cx,
                h * 0.92f + h * 0.05f, initial)
            canvas.restore()
            if (Theme.current.dots) {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Theme.alpha(Theme.ACCENT, 46) }
                var dx = w * 0.06f
                while (dx < w * 0.95f) {
                    var dy = h * 0.08f
                    while (dy < h * 0.92f) {
                        canvas.drawCircle(dx, dy, 2.2f, dot); dy += h * 0.11f }
                    dx += w * 0.07f }
            }
        } catch (_: Throwable) { }
    }

    /** Draw render with feathered edges (DST_IN radial mask) so the studio
     *  picture blends into the backdrop — no hard rectangular border. */
    private fun drawFeathered(canvas: Canvas, bmp: Bitmap, rect: RectF) {
        try {
            val layer = canvas.saveLayer(rect, null)
            canvas.drawBitmap(bmp, null, rect, bmpPaint)
            val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = RadialGradient(rect.centerX(), rect.centerY(),
                    max(rect.width(), rect.height()) * 0.58f,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.scale(1f, rect.height() / max(1f, rect.width()),
                rect.centerX(), rect.centerY())
            canvas.drawCircle(rect.centerX(), rect.centerY(),
                max(rect.width(), rect.height()) * 0.58f, mask)
            canvas.restore()
            canvas.restoreToCount(layer)
        } catch (_: Throwable) {
            canvas.drawBitmap(bmp, null, rect, bmpPaint)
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
        drawStudioBackdrop(canvas, w, h)
        loadRender()?.let { base ->
            val bmp = tintedRender(base) ?: base
            val scale = minOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * scale; val dh = bmp.height * scale
            val rect = RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
            drawFeathered(canvas, bmp, rect)
            // Floor reflection: flipped, faded copy below the car.
            try {
                val refl = RectF(rect.left, rect.bottom - dh * 0.02f,
                    rect.right, rect.bottom + dh * 0.30f)
                canvas.save()
                canvas.clipRect(refl)
                val fade = Paint(bmpPaint).apply { alpha = 52 }
                canvas.scale(1f, -1f, 0f, rect.bottom - dh * 0.02f)
                canvas.drawBitmap(bmp, null, rect, fade)
                canvas.restore()
            } catch (_: Throwable) { }
            drawSweep(canvas, rect)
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
        paint.color = paintColor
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
