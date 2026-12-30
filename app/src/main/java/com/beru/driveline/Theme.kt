package com.beru.driveline

/** Single palette: pure black background, dark charcoal cards, white text.
 *  Blue is reserved for gauge/route accents only; red for play. */
object Theme {
    const val TEXT_PRIMARY = 0xFFFFFFFF.toInt()
    const val TEXT_SECONDARY = 0xFF9A9A9E.toInt()
    const val SURFACE = 0xFF000000.toInt()
    const val SURFACE_RAISED = 0xFF16181D.toInt()
    const val SURFACE_CONTROL = 0xFF23252B.toInt()
    const val STROKE = 0xFF2C2E35.toInt()
    const val STROKE_STRONG = 0xFF3D4048.toInt()
    const val GAUGE_BLUE = 0xFF2E9BFF.toInt()
    const val PLAY_RED = 0xFFFF3B30.toInt()
}
