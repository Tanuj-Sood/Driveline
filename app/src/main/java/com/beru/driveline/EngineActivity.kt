package com.beru.driveline

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Engine screen: Gauges / Check Engine / Warnings. OBD values or "--". */
class EngineActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var rpmGauge: SpeedGaugeView
    private lateinit var shiftStrip: LinearLayout
    private val cards = mutableMapOf<String, TextView>()
    private val bars = mutableMapOf<String, View>()
    private val maxes = mutableMapOf<String, Float>()
    private lateinit var tabBody: LinearLayout
    private lateinit var gaugesBody: View
    private lateinit var dtcBody: LinearLayout
    private lateinit var warnBody: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Float, colour: Int, bold: Boolean = false) =
        TextView(this).apply { text = t; textSize = size; setTextColor(colour)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this) } catch (_: Throwable) { }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(14), dp(20), dp(14)) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(Button(this).apply { text = "‹"; textSize = 26f
            minHeight = dp(56); minWidth = dp(56)
            setOnClickListener { finish() } })
        header.addView(label("ENGINE", 26f, Theme.TEXT_PRIMARY, true).apply {
            letterSpacing = 0.15f; setPadding(dp(10), 0, 0, 0) })
        root.addView(header)
        shiftStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8)) }
        repeat(12) {
            shiftStrip.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(14)).apply {
                    marginStart = dp(4); marginEnd = dp(4) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE; cornerRadius = dp(4).toFloat()
                    setColor(Theme.SURFACE_CONTROL) } })
        }
        root.addView(shiftStrip)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        gaugesBody = buildGauges()
        dtcBody = buildDtc()
        warnBody = buildWarnings()
        listOf("Gauges" to gaugesBody, "Check Engine" to dtcBody,
            "Warnings" to warnBody).forEach { (name, body) ->
            tabs.addView(Button(this).apply {
                text = name; textSize = 17f; minHeight = dp(60)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { showTab(body) } })
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tabRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f) })
        tabs.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(999).toFloat()
            setColor(Theme.SURFACE_RAISED); setStroke(dp(1), Theme.STROKE) }
        tabs.setPadding(dp(6), dp(6), dp(6), dp(6))
        tabRow.addView(tabs)
        tabRow.addView(label("LIVE FROM YOUR CAR", 13f, Theme.TEXT_SECONDARY, true).apply {
            letterSpacing = 0.12f
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.END })
        root.addView(tabRow); root.addView(tabBody)
        showTab(gaugesBody)
        setContentView(root)
    }

    private fun showTab(body: View) {
        tabBody.removeAllViews(); tabBody.addView(body,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun card(grid: GridLayout, key: String, title: String,
                     unit: String, max: Float) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat()
                setColor(Theme.SURFACE_RAISED); setStroke(dp(1), Theme.STROKE) }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = GridLayout.LayoutParams().apply {
                width = 0; height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(6), dp(6), dp(6), dp(6)) } }
        col.addView(label(title, 14f, Theme.TEXT_SECONDARY, true))
        val value = label("-- $unit", 26f, Theme.TEXT_PRIMARY, true)
        cards[key] = value; maxes[key] = max
        col.addView(value)
        val track = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(4).toFloat()
                setColor(Theme.SURFACE_CONTROL) } }
        val bar = View(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(0, dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(4).toFloat()
                setColor(Prefs.accent(this@EngineActivity)) } }
        bars[key] = bar; track.addView(bar); col.addView(track)
        col.addView(label("max " + max.toInt() + " " + unit, 12f, Theme.TEXT_SECONDARY))
        grid.addView(col)
    }

    private fun buildGauges(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val gaugeCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f) }
        rpmGauge = SpeedGaugeView(this).apply {
            accent = Theme.GAUGE_BLUE
            layoutParams = LinearLayout.LayoutParams(dp(300), dp(260)) }
        gaugeCol.addView(rpmGauge)
        gaugeCol.addView(label("RPM x1000", 14f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER })
        col.addView(gaugeCol)
        val gridCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f) }
        val grid = GridLayout(this).apply { columnCount = 3 }
        card(grid, "coolant", "Coolant", "°C", 130f)
        card(grid, "battery", "Battery", "V", 16f)
        card(grid, "afr", "Air-fuel", "ratio", 20f)
        card(grid, "strim", "Fuel trim S", "%", 25f)
        card(grid, "ltrim", "Fuel trim L", "%", 25f)
        card(grid, "timing", "Timing", "°", 50f)
        card(grid, "boost", "Boost", "kPa", 250f)
        card(grid, "load", "Engine load", "%", 100f)
        card(grid, "throttle", "Throttle", "%", 100f)
        card(grid, "intake", "Intake temp", "°C", 80f)
        card(grid, "airflow", "Airflow", "g/s", 200f)
        card(grid, "fuel", "Fuel level", "%", 100f)
        gridCol.addView(grid)
        gridCol.addView(label("Connect an ELM327 adapter in Settings → OBD. " +
            "Values show -- until the adapter answers; nothing is faked.",
            14f, Theme.TEXT_SECONDARY).apply { setPadding(dp(8), dp(10), dp(8), dp(16)) })
        col.addView(gridCol)
        scroll.addView(col)
        return scroll
    }

    private fun buildDtc(): LinearLayout {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(16), dp(8), dp(16)) }
        val list = label("No codes read yet.", 20f, Theme.TEXT_PRIMARY)
        col.addView(list)
        col.addView(Button(this).apply { text = "Read fault codes"; minHeight = dp(64)
            setOnClickListener {
                if (!Obd.connected) {
                    list.text = "OBD adapter not connected (Settings → OBD)."
                    return@setOnClickListener }
                list.text = "Reading…"
                Obd.readDtcs { codes -> handler.post {
                    list.text = if (codes.isEmpty()) "No fault codes stored. ✓"
                        else codes.joinToString("\n") } } } })
        col.addView(Button(this).apply { text = "Clear fault codes"; minHeight = dp(64)
            setOnClickListener {
                AlertDialog.Builder(this@EngineActivity)
                    .setTitle("Clear fault codes?")
                    .setMessage("This erases stored codes and turns off the " +
                        "check-engine light. Fix the cause first.")
                    .setPositiveButton("Clear") { _, _ ->
                        Obd.clearDtcs { ok -> handler.post {
                            Toast.makeText(this@EngineActivity,
                                if (ok) "Codes cleared" else "Could not clear (adapter?)",
                                Toast.LENGTH_LONG).show() } } }
                    .setNegativeButton("Cancel", null).show() } })
        return col
    }

    private fun buildWarnings(): LinearLayout {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(16), dp(8), dp(16)) }
        val text = label("", 20f, Theme.TEXT_PRIMARY)
        text.tag = "warnText"
        col.addView(text)
        return col
    }

    private fun setCard(key: String, value: Float?, unit: String, fmt: String = "%.0f") {
        val tv = cards[key] ?: return
        tv.text = if (value == null) "-- $unit" else fmt.format(value) + " " + unit
        val bar = bars[key] ?: return
        val frac = if (value == null) 0f
            else (value / (maxes[key] ?: 1f)).coerceIn(0f, 1f)
        bar.post {
            val parent = bar.parent as? View ?: return@post
            bar.layoutParams = android.widget.FrameLayout.LayoutParams(
                (parent.width * frac).toInt(), dp(8)) }
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                val rpm = Obd.rpm
                rpmGauge.speedKmh = (rpm ?: 0f) / 1000f * 30f // dial scaled x1000
                val lit = if (rpm == null) 0
                    else ((rpm - 3000) / 350).toInt().coerceIn(0, 12)
                for (i in 0 until shiftStrip.childCount) {
                    val v = shiftStrip.getChildAt(i)
                    (v.background as GradientDrawable).setColor(
                        if (i < lit) when { i < 6 -> 0xFF35D07F.toInt()
                            i < 9 -> 0xFFFFB454.toInt(); else -> 0xFFFF3B30.toInt() }
                        else Theme.SURFACE_CONTROL)
                }
                setCard("coolant", Obd.coolantC, "°C")
                setCard("battery", Obd.voltage, "V", "%.1f")
                setCard("afr", null, "ratio")
                setCard("strim", Obd.shortTrimPct, "%", "%.1f")
                setCard("ltrim", Obd.longTrimPct, "%", "%.1f")
                setCard("timing", Obd.timingDeg, "°", "%.1f")
                setCard("boost", null, "kPa")
                setCard("load", Obd.loadPct, "%")
                setCard("throttle", Obd.throttlePct, "%")
                setCard("intake", Obd.intakeC, "°C")
                setCard("airflow", Obd.airflowGs, "g/s", "%.1f")
                setCard("fuel", Obd.fuelPct, "%")
                val warn = warnBody.findViewWithTag<TextView>("warnText")
                val warnings = mutableListOf<String>()
                if (!Obd.connected) warnings.add("• OBD adapter not connected.")
                Obd.coolantC?.let { if (it > 105) warnings.add("• Coolant hot: ${it.toInt()}°C") }
                Obd.voltage?.let { if (it < 12.0) warnings.add("• Battery low: ${"%.1f".format(it)}V") }
                if (Obd.dtcs.isNotEmpty())
                    warnings.add("• ${Obd.dtcs.size} fault code(s) stored — see Check Engine.")
                warn?.text = if (warnings.isEmpty()) "All clear. ✓"
                    else warnings.joinToString("\n\n")
            } catch (_: Throwable) { }
            handler.postDelayed(this, 500)
        }
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }
}
