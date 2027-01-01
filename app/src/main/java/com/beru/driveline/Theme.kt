package com.beru.driveline

import android.content.Context
import android.graphics.Color

/** Seven own palettes. Vars (not consts) so a theme applies app-wide
 *  after [apply]; defaults are Classic. No heavy blur: glass is a
 *  translucent gradient + hairline stroke + elevation shadow. */
object Theme {
    data class Palette(val name: String, val bg: Int, val raised: Int,
        val control: Int, val stroke: Int, val strokeStrong: Int,
        val accent: Int, val accent2: Int, val text: Int, val sub: Int,
        val dots: Boolean = false)

    val PALETTES = listOf(
        Palette("Classic", c("#000000"), c("#16181D"), c("#23252B"), c("#2C2E35"), c("#3D4048"), c("#FFFFFF"), c("#2E9BFF"), c("#FFFFFF"), c("#9A9A9E")),
        Palette("Neon", c("#02060A"), c("#0A1622"), c("#10263A"), c("#1D4E6B"), c("#2E9BFF"), c("#22E6FF"), c("#FF2E9B"), c("#EAFBFF"), c("#7FB6CC")),
        Palette("Glow", c("#070505"), c("#1C1410"), c("#2A1D14"), c("#4A3220"), c("#8A5A2B"), c("#FFB454"), c("#FF6A3D"), c("#FFF6EC"), c("#C4A488")),
        Palette("Calm", c("#060A09"), c("#101A17"), c("#182620"), c("#24382F"), c("#35544A"), c("#7EE0B8"), c("#4CC2FF"), c("#EDF7F2"), c("#93B3A6")),
        Palette("Dots", c("#050507"), c("#141419"), c("#1E1E26"), c("#2E2E3A"), c("#45455A"), c("#FFD60A"), c("#FF3B30"), c("#FFFFFF"), c("#A8A8B8"), dots = true),
        Palette("Pro", c("#0A0C10"), c("#171B22"), c("#212732"), c("#2F3745"), c("#46536A"), c("#2E9BFF"), c("#7EE08A"), c("#F2F6FC"), c("#93A3B8")),
        Palette("Purple", c("#0B0614"), c("#1A1030"), c("#261847"), c("#3A2666"), c("#5B3FA8"), c("#B79CFF"), c("#FF7AD9"), c("#F6F0FF"), c("#B3A3D9"))
    )
    private fun c(s: String) = Color.parseColor(s)

    var current: Palette = PALETTES[0]; private set
    var TEXT_PRIMARY = current.text
    var TEXT_SECONDARY = current.sub
    var SURFACE = current.bg
    var SURFACE_RAISED = current.raised
    var SURFACE_CONTROL = current.control
    var STROKE = current.stroke
    var STROKE_STRONG = current.strokeStrong
    var GAUGE_BLUE = current.accent2
    var ACCENT = current.accent
    var ACCENT2 = current.accent2
    const val PLAY_RED = 0xFFFF3B30.toInt()
    const val WARN = 0xFFFFB454.toInt()
    const val DANGER = 0xFFFF453A.toInt()
    const val OK = 0xFF30D158.toInt()

    fun apply(context: Context) {
        val name = Prefs.themeName(context)
        current = PALETTES.firstOrNull { it.name == name } ?: PALETTES[0]
        TEXT_PRIMARY = current.text; TEXT_SECONDARY = current.sub
        SURFACE = current.bg; SURFACE_RAISED = current.raised
        SURFACE_CONTROL = current.control; STROKE = current.stroke
        STROKE_STRONG = current.strokeStrong; GAUGE_BLUE = current.accent2
        ACCENT = current.accent; ACCENT2 = current.accent2
    }
    /** Translucent version of a colour for glass fills. */
    fun alpha(colour: Int, a: Int) = Color.argb(a, Color.red(colour),
        Color.green(colour), Color.blue(colour))
}
