package com.beru.driveline

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Sport screen: dual gauges + GPS/OBD 0-60/80/100 timer, best times. */
class SportActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var speedGauge: SpeedGaugeView
    private lateinit var rpmGauge: SpeedGaugeView
    private lateinit var resultText: TextView
    private var gpsSpeed: Float? = null
    private var armed = false
    private var startAt = 0L
    private val splits = mutableMapOf<Int, Long>()
    private val targets = listOf(60, 80, 100)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Float, colour: Int, bold: Boolean = false) =
        TextView(this).apply { text = t; textSize = size; setTextColor(colour)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD }

    private val listener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            if (loc.hasSpeed()) gpsSpeed = loc.speed * 3.6f
        }
        @Deprecated("old") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) { }
        override fun onProviderEnabled(p: String) { }
        override fun onProviderDisabled(p: String) { gpsSpeed = null }
    }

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
        header.addView(label("SPORT", 26f, Theme.TEXT_PRIMARY, true).apply {
            letterSpacing = 0.15f; setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        header.addView(label("SPEED  ·  TIMER", 15f, Theme.TEXT_PRIMARY, true).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(999).toFloat()
                setColor(Theme.SURFACE_RAISED); setStroke(dp(1), Theme.STROKE) }
            setPadding(dp(22), dp(12), dp(22), dp(12)) })
        header.addView(label("SPEED FROM YOUR CAR", 12f, Theme.TEXT_SECONDARY, true).apply {
            letterSpacing = 0.1f; setPadding(dp(16), 0, 0, 0) })
        root.addView(header)
        val gauges = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val speedCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        speedGauge = SpeedGaugeView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(280), dp(200)) }
        speedCol.addView(speedGauge)
        speedCol.addView(label("SPEED km/h", 14f, Theme.TEXT_SECONDARY, true))
        val rpmCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        rpmGauge = SpeedGaugeView(this).apply {
            accent = 0xFFFF3B30.toInt()
            layoutParams = LinearLayout.LayoutParams(dp(280), dp(200)) }
        rpmCol.addView(rpmGauge)
        rpmCol.addView(label("RPM x1000 (OBD)", 14f, Theme.TEXT_SECONDARY, true))
        val centreCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        centreCol.addView(label("0–60    0–80    0–100", 16f,
            Theme.TEXT_SECONDARY, true).apply { gravity = Gravity.CENTER })
        resultText = label(bestText(), 20f, Theme.TEXT_PRIMARY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(14)) }
        centreCol.addView(resultText)
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        btns.addView(Button(this).apply {
            text = "Arm timer"; textSize = 17f; minHeight = dp(64); minWidth = dp(150)
            setOnClickListener { arm() } })
        btns.addView(Button(this).apply {
            text = "Go again"; textSize = 17f; minHeight = dp(64); minWidth = dp(150)
            setOnClickListener { arm() } })
        centreCol.addView(btns)
        gauges.addView(speedCol); gauges.addView(centreCol); gauges.addView(rpmCol)
        root.addView(gauges)
        root.addView(label("Timer uses GPS speed (OBD speed when connected). " +
            "Use only where safe and legal — never on public roads in traffic.",
            14f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
        setContentView(root)
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 61)
        } catch (_: Throwable) { }
    }

    private fun arm() {
        armed = true; startAt = 0L; splits.clear()
        resultText.text = "Armed — launch when ready. Timer starts as you move."
    }

    private fun bestText(): String {
        val p = getSharedPreferences("driveline", Context.MODE_PRIVATE)
        fun best(t: Int): String {
            val v = p.getLong("best$t", 0L)
            return if (v == 0L) "--" else "%.2fs".format(v / 1000f)
        }
        return "Best  0–60: ${best(60)}   0–80: ${best(80)}   0–100: ${best(100)}"
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                val speed = Obd.speedKmh ?: gpsSpeed ?: 0f
                speedGauge.speedKmh = speed
                rpmGauge.speedKmh = (Obd.rpm ?: 0f) / 1000f * 30f
                if (armed) {
                    if (startAt == 0L && speed > 3f) startAt = System.currentTimeMillis()
                    if (startAt != 0L) {
                        val elapsed = System.currentTimeMillis() - startAt
                        targets.forEach { t ->
                            if (speed >= t && !splits.containsKey(t)) {
                                splits[t] = elapsed
                                val p = getSharedPreferences("driveline",
                                    Context.MODE_PRIVATE)
                                val prev = p.getLong("best$t", 0L)
                                if (prev == 0L || elapsed < prev)
                                    p.edit().putLong("best$t", elapsed).apply()
                            }
                        }
                        resultText.text = targets.joinToString("    ") { t ->
                            "0–$t: " + (splits[t]?.let { "%.2fs".format(it / 1000f) }
                                ?: "%.2fs".format(elapsed / 1000f)) }
                        if (splits.size == targets.size) {
                            armed = false
                            resultText.text = resultText.text.toString() +
                                "\n" + bestText()
                        }
                    }
                }
            } catch (_: Throwable) { }
            handler.postDelayed(this, 200)
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED) {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 200L, 0f, listener)
            }
        } catch (_: Throwable) { }
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause(); handler.removeCallbacks(tick)
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .removeUpdates(listener) } catch (_: Throwable) { }
    }
}
