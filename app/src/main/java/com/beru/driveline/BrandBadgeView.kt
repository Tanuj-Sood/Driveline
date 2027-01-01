package com.beru.driveline

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Original hand-drawn chrome brand emblems, one recognisable shape per
 * brand in the library, plus the brand wordmark beneath. Every emblem is
 * vector paths drawn in code with a metallic chrome gradient — no
 * downloaded or copied logo files. Used on startup (large, with shine
 * sweep + glow blink), home, the car picker and setup.
 * Sized by its layout bounds; give it a wide box (e.g. 220x120dp).
 */
class BrandBadgeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var brand: String = ""
        set(v) { field = v; invalidate() }
    /** Kept for compatibility; emblems are always chrome. */
    var chrome: Boolean = true
    var accent: Int = Prefs.ACCENTS[0]
        set(v) { field = v; invalidate() }
    /** Shine sweep position 0..1 across the emblem; -1 = off (startup). */
    var shine: Float = -1f
        set(v) { field = v; invalidate() }
    /** Glow/pulse strength 0..1 around the emblem (startup blink). */
    var glow: Float = 0f
        set(v) { field = v; invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    /** Photoreal chrome: 9-stop diagonal metallic gradient — specular
     *  white crest, steel mid-tones, dark horizon line, bright lower
     *  reflection band, dark foot. Diagonal axis mimics studio light. */
    private fun chromeShader(r: RectF) = LinearGradient(
        r.left, r.top, r.right * 0.35f + r.left * 0.65f, r.bottom,
        intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFE8EEF4.toInt(), 0xFFB9C3CE.toInt(),
            0xFF79838E.toInt(), 0xFF4C545E.toInt(), 0xFFD7DEE6.toInt(),
            0xFFF7FAFC.toInt(), 0xFF8E98A3.toInt(), 0xFF3E454E.toInt()),
        floatArrayOf(0f, 0.14f, 0.30f, 0.44f, 0.52f, 0.62f, 0.72f,
            0.88f, 1f),
        Shader.TileMode.CLAMP)

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // shadow layers

    private fun chromeFill(r: RectF): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; shader = chromeShader(r)
        // Subtle drop shadow lifts chrome off the enamel.
        setShadowLayer(r.height() * 0.025f, 0f, r.height() * 0.018f,
            0xAA000000.toInt())
    }

    private fun chromeStroke(r: RectF, width: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; shader = chromeShader(r)
            strokeWidth = width
            setShadowLayer(r.height() * 0.02f, 0f, r.height() * 0.014f,
                0x99000000.toInt())
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

    /** Dark enamel backing so chrome shapes separate from the black UI. */
    private fun enamel(canvas: Canvas, path: Path, r: RectF) {
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(0xFF2A2E35.toInt(), 0xFF0A0B0D.toInt(), 0xFF1B1E24.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        fill.shader = null
        // Inner shadow: dark stroke just inside the enamel edge.
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r.height() * 0.05f
            color = 0x66000000
        }
        canvas.save(); canvas.clipPath(path)
        canvas.drawPath(path, inner); canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w == 0f || h == 0f || brand.isBlank()) return
        val cx = w / 2
        // Emblem occupies the top ~68%, wordmark below it.
        val boxH = h * 0.68f
        val boxW = min(w * 0.94f, boxH * 1.62f)
        val r = RectF(cx - boxW / 2, h * 0.02f, cx + boxW / 2, h * 0.02f + boxH)

        if (glow > 0.01f) {
            val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = boxH * 0.12f
                color = Color.argb(
                    (glow * 130).toInt().coerceIn(0, 255), 190, 215, 255)
            }
            canvas.drawOval(r, gp)
        }

        when (brand.trim().lowercase()) {
            "honda" -> drawHonda(canvas, r)
            "toyota" -> drawToyota(canvas, r)
            "suzuki" -> drawSuzuki(canvas, r)
            "hyundai" -> drawHyundai(canvas, r)
            "kia" -> drawKia(canvas, r)
            "mg" -> drawMg(canvas, r)
            "changan" -> drawChangan(canvas, r)
            else -> drawGeneric(canvas, r)
        }

        // Gloss reflection: soft white sheen across the top third.
        run {
            val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, r.top, 0f, r.top + boxH * 0.55f,
                    intArrayOf(0x38FFFFFF, 0x00FFFFFF), null,
                    Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.clipRect(r)
            canvas.drawOval(RectF(r.left - boxW * 0.1f, r.top - boxH * 0.45f,
                r.right + boxW * 0.1f, r.top + boxH * 0.42f), gloss)
            canvas.restore()
        }

        if (shine in 0f..1f) {
            val band = boxW * 0.35f
            val sx = r.left - band + shine * (boxW + band * 2)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(sx, r.top, sx + band, r.bottom,
                    intArrayOf(0x00000000, 0x66FFFFFF, 0x00000000),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.save(); canvas.clipRect(r)
            canvas.drawRect(r, sp); canvas.restore()
        }

        // Full wordmark under the emblem, letter-spaced chrome.
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.shader = chromeShader(RectF(0f, h * 0.72f, 0f, h))
        val name = brand.uppercase()
        var size = h * 0.20f
        textPaint.textSize = size
        val spaced = name.toCharArray().joinToString(" ")
        val measured = textPaint.measureText(spaced)
        if (measured > w * 0.96f) {
            size *= (w * 0.96f) / measured
            textPaint.textSize = size
        }
        val wy = h * 0.87f
        canvas.drawText(spaced, cx,
            wy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.shader = null
    }

    /** Honda: upright rounded-rectangle frame, tapered H whose legs are
     *  wide at the top, pinch at the crossbar and splay at the foot. */
    private fun drawHonda(canvas: Canvas, r: RectF) {
        val frameW = r.height() * 1.26f
        val f = RectF(r.centerX() - frameW / 2, r.top, r.centerX() + frameW / 2, r.bottom)
        val corner = f.height() * 0.15f
        enamel(canvas, Path().apply { addRoundRect(f, corner, corner, Path.Direction.CW) }, f)
        canvas.drawRoundRect(f, corner, corner, chromeStroke(f, f.height() * 0.055f))
        val inset = f.height() * 0.075f
        canvas.drawRoundRect(
            RectF(f.left + inset, f.top + inset, f.right - inset, f.bottom - inset),
            corner * 0.75f, corner * 0.75f, chromeStroke(f, f.height() * 0.018f))
        val cx = f.centerX(); val cy = f.centerY()
        val hw = f.width() * 0.58f; val hh = f.height() * 0.72f
        val top = cy - hh / 2; val bot = cy + hh / 2
        val chrome = chromeFill(f)
        // Each leg: outer edge straight, inner edge tapers in to the bar.
        fun leg(sign: Float) {
            // Real proportions: legs narrower at top, splaying outward
            // to a wider foot; inner edge tapers toward the crossbar.
            val outerTop = cx + sign * hw * 0.42f
            val outerBot = cx + sign * hw * 0.50f
            val innerTop = cx + sign * hw * 0.14f
            val innerMid = cx + sign * hw * 0.23f
            val innerBot = cx + sign * hw * 0.12f
            val path = Path().apply {
                moveTo(outerTop, top)
                lineTo(innerTop, top)
                lineTo(innerMid, cy - hh * 0.07f)
                lineTo(innerMid, cy + hh * 0.07f)
                lineTo(innerBot, bot)
                lineTo(outerBot, bot)
                close()
            }
            canvas.drawPath(path, chrome)
            // Bevel edge highlight along the outer leg edge.
            val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = f.height() * 0.012f
                color = 0xCCFFFFFF.toInt()
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(outerTop, top, outerBot, bot, bevel)
        }
        leg(-1f); leg(1f)
        canvas.drawRect(cx - hw * 0.26f, cy - hh * 0.06f,
            cx + hw * 0.26f, cy + hh * 0.06f, chrome)
    }

    /** Toyota: wide outer oval, vertical inner oval, horizontal oval
     *  across the top — three overlapping chrome ellipses. */
    private fun drawToyota(canvas: Canvas, r: RectF) {
        val w = r.height() * 1.5f
        val o = RectF(r.centerX() - w / 2, r.top + r.height() * 0.04f,
            r.centerX() + w / 2, r.bottom - r.height() * 0.04f)
        enamel(canvas, Path().apply { addOval(o, Path.Direction.CW) }, o)
        val lw = o.height() * 0.075f
        canvas.drawOval(o, chromeStroke(o, lw))
        val cx = o.centerX(); val cy = o.centerY()
        // Vertical inner oval (the steering-wheel column of the mark).
        val vW = o.width() * 0.30f
        canvas.drawOval(
            RectF(cx - vW / 2, o.top + lw * 0.4f, cx + vW / 2, o.bottom - lw * 0.4f),
            chromeStroke(o, lw * 0.92f))
        // Horizontal oval in the upper half, ends meeting the outer ring.
        val hH = o.height() * 0.42f
        canvas.drawOval(
            RectF(o.left + lw * 0.5f, cy - hH * 0.78f, o.right - lw * 0.5f, cy + hH * 0.22f),
            chromeStroke(o, lw * 0.92f))
    }

    /** Suzuki: angular stylised S — thick chrome stroke sweeping from a
     *  pointed top-right tip, through the waist, to a pointed bottom-left. */
    private fun drawSuzuki(canvas: Canvas, r: RectF) {
        val sH = r.height() * 0.94f; val sW = sH * 0.88f
        val cx = r.centerX(); val cy = r.centerY()
        val l = cx - sW / 2; val rt = cx + sW / 2
        val top = cy - sH / 2; val bot = cy + sH / 2
        val path = Path().apply {
            moveTo(rt, top + sH * 0.10f)
            lineTo(l + sW * 0.18f, top + sH * 0.10f)
            quadTo(l, top + sH * 0.10f, l + sW * 0.06f, cy - sH * 0.16f)
            quadTo(l + sW * 0.14f, cy - sH * 0.02f, cx, cy)
            quadTo(rt - sW * 0.14f, cy + sH * 0.02f, rt - sW * 0.06f, cy + sH * 0.16f)
            quadTo(rt, bot - sH * 0.10f, rt - sW * 0.18f, bot - sH * 0.10f)
            lineTo(l, bot - sH * 0.10f)
        }
        val paint = chromeStroke(r, sH * 0.20f).apply {
            strokeCap = Paint.Cap.BUTT
        }
        canvas.drawPath(path, paint)
        // Pointed tips at both ends of the S.
        val chrome = chromeFill(r)
        canvas.drawPath(Path().apply {
            moveTo(rt, top); lineTo(rt + sW * 0.02f, top + sH * 0.20f)
            lineTo(rt - sW * 0.16f, top + sH * 0.10f); close()
        }, chrome)
        canvas.drawPath(Path().apply {
            moveTo(l, bot); lineTo(l - sW * 0.02f, bot - sH * 0.20f)
            lineTo(l + sW * 0.16f, bot - sH * 0.10f); close()
        }, chrome)
    }

    /** Hyundai: slanted H (two leaning pillars, crossbar) inside an oval,
     *  whole mark sheared for the italic stance. */
    private fun drawHyundai(canvas: Canvas, r: RectF) {
        val w = r.height() * 1.52f
        val o = RectF(r.centerX() - w / 2, r.top + r.height() * 0.05f,
            r.centerX() + w / 2, r.bottom - r.height() * 0.05f)
        enamel(canvas, Path().apply { addOval(o, Path.Direction.CW) }, o)
        canvas.drawOval(o, chromeStroke(o, o.height() * 0.06f))
        val cx = o.centerX(); val cy = o.centerY()
        val hh = o.height() * 0.58f; val hw = o.width() * 0.34f
        val lean = hh * 0.20f; val legW = hw * 0.30f
        val chrome = chromeFill(o)
        fun pillar(sign: Float) {
            val x = cx + sign * hw / 2
            val path = Path().apply {
                moveTo(x - legW / 2 + lean, cy - hh / 2)
                lineTo(x + legW / 2 + lean, cy - hh / 2)
                lineTo(x + legW / 2 - lean, cy + hh / 2)
                lineTo(x - legW / 2 - lean, cy + hh / 2)
                close()
            }
            canvas.drawPath(path, chrome)
        }
        pillar(-1f); pillar(1f)
        // Crossbar follows the lean.
        val bar = Path().apply {
            moveTo(cx - hw / 2, cy + hh * 0.10f)
            lineTo(cx + hw / 2, cy - hh * 0.10f)
            lineTo(cx + hw / 2, cy + hh * 0.06f)
            lineTo(cx - hw / 2, cy + hh * 0.26f)
            close()
        }
        canvas.drawPath(bar, chrome)
    }

    /** Kia: wide oval ring with bold italic KIA lettering inside. */
    private fun drawKia(canvas: Canvas, r: RectF) {
        val w = r.height() * 1.58f
        val o = RectF(r.centerX() - w / 2, r.top + r.height() * 0.06f,
            r.centerX() + w / 2, r.bottom - r.height() * 0.06f)
        enamel(canvas, Path().apply { addOval(o, Path.Direction.CW) }, o)
        canvas.drawOval(o, chromeStroke(o, o.height() * 0.055f))
        textPaint.typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.ITALIC)
        textPaint.shader = chromeShader(o)
        var size = o.height() * 0.52f
        textPaint.textSize = size
        val label = "KIA"
        val measured = textPaint.measureText(label)
        if (measured > o.width() * 0.72f) {
            size *= (o.width() * 0.72f) / measured
            textPaint.textSize = size
        }
        canvas.save()
        canvas.skew(-0.12f, 0f)
        canvas.drawText(label, o.centerX() + o.centerY() * 0.12f,
            o.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        canvas.restore()
        textPaint.shader = null
    }

    /** MG: octagon frame (double ring) with serif MG letters inside. */
    private fun drawMg(canvas: Canvas, r: RectF) {
        val d = r.height() * 0.98f
        val o = RectF(r.centerX() - d / 2, r.centerY() - d / 2,
            r.centerX() + d / 2, r.centerY() + d / 2)
        fun octagon(rect: RectF): Path {
            val cut = rect.width() * 0.30f
            return Path().apply {
                moveTo(rect.left + cut, rect.top)
                lineTo(rect.right - cut, rect.top)
                lineTo(rect.right, rect.top + cut)
                lineTo(rect.right, rect.bottom - cut)
                lineTo(rect.right - cut, rect.bottom)
                lineTo(rect.left + cut, rect.bottom)
                lineTo(rect.left, rect.bottom - cut)
                lineTo(rect.left, rect.top + cut)
                close()
            }
        }
        enamel(canvas, octagon(o), o)
        canvas.drawPath(octagon(o), chromeStroke(o, d * 0.045f))
        val inset = d * 0.09f
        canvas.drawPath(
            octagon(RectF(o.left + inset, o.top + inset, o.right - inset, o.bottom - inset)),
            chromeStroke(o, d * 0.016f))
        textPaint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textPaint.shader = chromeShader(o)
        textPaint.textSize = d * 0.40f
        canvas.drawText("MG", o.centerX(),
            o.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.shader = null
    }

    /** Changan: central V chevron flanked by swept wing feathers. */
    private fun drawChangan(canvas: Canvas, r: RectF) {
        val w = r.height() * 1.6f; val cx = r.centerX(); val cy = r.centerY()
        val chrome = chromeFill(r)
        // Central V: two tapering arms meeting at a point below centre.
        val vW = w * 0.30f; val vTop = cy - r.height() * 0.34f
        val vBot = cy + r.height() * 0.38f; val arm = w * 0.055f
        fun vArm(sign: Float) {
            val path = Path().apply {
                moveTo(cx + sign * vW / 2, vTop)
                lineTo(cx + sign * (vW / 2 - arm), vTop)
                lineTo(cx, vBot - r.height() * 0.10f)
                lineTo(cx, vBot)
                close()
            }
            canvas.drawPath(path, chrome)
        }
        vArm(-1f); vArm(1f)
        // Wing feathers: three swept blades each side, longest on top.
        for (sign in floatArrayOf(-1f, 1f)) {
            for (i in 0..2) {
                val y = cy - r.height() * (0.26f - i * 0.20f)
                val len = w * (0.50f - i * 0.07f)
                val thick = r.height() * 0.075f
                val rootX = cx + sign * w * 0.10f
                val tipX = cx + sign * len
                val path = Path().apply {
                    moveTo(rootX, y)
                    quadTo(cx + sign * len * 0.62f, y - thick * 1.5f, tipX, y - thick * 0.4f)
                    quadTo(cx + sign * len * 0.60f, y + thick * 0.7f, rootX, y + thick)
                    close()
                }
                canvas.drawPath(path, chrome)
            }
        }
        // Small diamond stud above the V.
        val ds = r.height() * 0.07f; val dy = cy - r.height() * 0.42f
        canvas.drawPath(Path().apply {
            moveTo(cx, dy - ds); lineTo(cx + ds, dy); lineTo(cx, dy + ds)
            lineTo(cx - ds, dy); close()
        }, chrome)
    }

    /** Fallback for any future brand: chrome initial in a rounded frame. */
    private fun drawGeneric(canvas: Canvas, r: RectF) {
        val corner = r.height() * 0.24f
        enamel(canvas, Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) }, r)
        canvas.drawRoundRect(r, corner, corner, chromeStroke(r, r.height() * 0.045f))
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.shader = chromeShader(r)
        textPaint.textSize = r.height() * 0.72f
        canvas.drawText(brand.trim().take(1).uppercase(), r.centerX(),
            r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.shader = null
    }
}
