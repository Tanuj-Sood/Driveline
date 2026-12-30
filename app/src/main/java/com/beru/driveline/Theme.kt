package com.beru.driveline

/** Single text/surface palette for the whole app (tester: font colours were
 *  inconsistent). Roles: PRIMARY = headings/values, SECONDARY = meta/hints,
 *  accent (Prefs.accent) = interactive highlights only. */
object Theme {
    const val TEXT_PRIMARY = 0xFFF2F5F9.toInt()
    const val TEXT_SECONDARY = 0xFF9AA7B8.toInt()
    const val SURFACE = 0xFF0E1116.toInt()
    const val SURFACE_RAISED = 0xFF171C24.toInt()
    const val SURFACE_CONTROL = 0xFF232D3D.toInt()
    const val STROKE = 0xFF273142.toInt()
    const val STROKE_STRONG = 0xFF3A4659.toInt()
}
