package com.beru.driveline

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** GPS diagnostics: satellites, fix, accuracy, providers, restart. */
class GpsDiagActivity : Activity() {
    private lateinit var body: TextView
    private var lm: LocationManager? = null
    private var satsUsed = -1; private var satsSeen = -1
    private var lastFix: Location? = null
    private val listener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            lastFix = loc; TimeFix.onGpsTime(loc.time); render() }
        @Deprecated("old") override fun onStatusChanged(p: String?, s: Int,
                                                       e: Bundle?) { }
        override fun onProviderEnabled(p: String) { render() }
        override fun onProviderDisabled(p: String) { render() }
    }
    private var gnssCallback: GnssStatus.Callback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.apply(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(Ui.dp(this@GpsDiagActivity, 28), Ui.dp(this@GpsDiagActivity, 24),
                Ui.dp(this@GpsDiagActivity, 28), Ui.dp(this@GpsDiagActivity, 24)) }
        col.addView(TextView(this).apply {
            text = "GPS diagnostics"; textSize = 30f
            setTextColor(Theme.TEXT_PRIMARY); typeface = Typeface.DEFAULT_BOLD })
        body = TextView(this).apply {
            textSize = 17f; setTextColor(Theme.TEXT_PRIMARY)
            setLineSpacing(0f, 1.35f)
            background = Ui.glass(this@GpsDiagActivity)
            setPadding(Ui.dp(this@GpsDiagActivity, 20), Ui.dp(this@GpsDiagActivity, 18),
                Ui.dp(this@GpsDiagActivity, 20), Ui.dp(this@GpsDiagActivity, 18))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@GpsDiagActivity, 16) } }
        col.addView(body)
        fun btn(t: String, action: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 17f
            setTextColor(Theme.TEXT_PRIMARY); background = Ui.glass(this@GpsDiagActivity, 18)
            minHeight = Ui.dp(this@GpsDiagActivity, 64); Ui.pressable(this)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this@GpsDiagActivity, 64)).apply {
                topMargin = Ui.dp(this@GpsDiagActivity, 12) }
            setOnClickListener { try { action() } catch (_: Throwable) { } } }
        col.addView(btn("Restart GPS (re-request fixes)") { startGps(restart = true) })
        col.addView(btn("Back") { finish() })
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Theme.SURFACE); addView(col) })
        startGps(restart = false); render()
    }

    private fun hasPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun startGps(restart: Boolean) {
        try {
            if (!hasPermission()) {
                requestPermissions(arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION), 91); return }
            val manager = getSystemService(Context.LOCATION_SERVICE)
                as LocationManager
            lm = manager
            if (restart) try { manager.removeUpdates(listener) } catch (_: Throwable) { }
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                1000L, 0f, listener)
            try { manager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, 5000L, 0f, listener) }
            catch (_: Throwable) { }
            if (Build.VERSION.SDK_INT >= 24 && gnssCallback == null) {
                gnssCallback = object : GnssStatus.Callback() {
                    override fun onSatelliteStatusChanged(status: GnssStatus) {
                        satsSeen = status.satelliteCount
                        satsUsed = (0 until status.satelliteCount)
                            .count { status.usedInFix(it) }
                        runOnUiThread { render() }
                    }
                }
                manager.registerGnssStatusCallback(gnssCallback!!, null)
            }
            lastFix = try {
                manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            } catch (_: Throwable) { null }
        } catch (_: Throwable) { }
        render()
    }

    private fun render() {
        if (!::body.isInitialized) return
        val manager = lm
        val gpsOn = try { manager?.isProviderEnabled(
            LocationManager.GPS_PROVIDER) } catch (_: Throwable) { null }
        val netOn = try { manager?.isProviderEnabled(
            LocationManager.NETWORK_PROVIDER) } catch (_: Throwable) { null }
        val fmt = SimpleDateFormat("EEE d MMM, h:mm:ss a", Locale.getDefault())
        body.text = buildString {
            append("Location permission: ")
            append(if (hasPermission()) "granted" else "NOT granted — tap Restart GPS")
            append("\nGPS provider: "); append(gpsOn ?: "unknown")
            append("\nNetwork provider: "); append(netOn ?: "unknown")
            append("\nSatellites: ")
            append(if (satsSeen < 0) "waiting…" else "$satsUsed used / $satsSeen seen")
            val fix = lastFix
            if (fix == null) append("\nFix: none yet")
            else {
                append("\nFix: ${"%.5f".format(fix.latitude)}, ${"%.5f".format(fix.longitude)}")
                append("\nAccuracy: ±${fix.accuracy.toInt()} m")
                append("\nSpeed: ${if (fix.hasSpeed()) (fix.speed * 3.6f).toInt() else 0} km/h")
                append("\nFix time: ${fmt.format(Date(fix.time))}")
            }
            append("\nClock source: ${TimeFix.source}")
            append("\nShown time: ${fmt.format(TimeFix.now())}")
            append("\n\nNo fix outdoors? Check the GPS antenna behind the " +
                "screen is connected and has a clear view of the sky. " +
                "Under a roof, no fix is normal.")
        }
    }

    override fun onDestroy() {
        try { lm?.removeUpdates(listener) } catch (_: Throwable) { }
        try { if (Build.VERSION.SDK_INT >= 24) gnssCallback?.let {
            lm?.unregisterGnssStatusCallback(it) } } catch (_: Throwable) { }
        super.onDestroy()
    }
}
