package com.beru.driveline

import android.content.Context
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Over-speed + speed-camera alerts, headlight reminder, door beep.
 * Honest data only: road limit / cameras come from OpenStreetMap
 * (Overpass) when online; offline we use the user's set limit.
 * No invented camera positions, ever.
 */
object Alerts {
    @Volatile var roadLimitKmh: Int? = null; private set
    @Volatile var cameraNearM: Int? = null; private set
    @Volatile var dataSource: String = "user limit"; private set
    private var lastQueryAt = 0L
    private var lastQueryLat = 0.0; private var lastQueryLon = 0.0
    private var lastChimeAt = 0L
    private var lastCameraChimeAt = 0L
    var headlightShownThisDrive = false

    fun effectiveLimit(context: Context): Int {
        val user = Prefs.speedLimit(context)
        if (user > 0) return user
        return roadLimitKmh ?: 80
    }

    /** Returns banner text when an alert should show, else null. */
    fun onSpeed(context: Context, kmh: Float): String? {
        if (!Prefs.overspeedOn(context)) return null
        val limit = effectiveLimit(context)
        val cam = cameraNearM
        if (Prefs.cameraAlerts(context) && cam != null && cam <= 400) {
            if (System.currentTimeMillis() - lastCameraChimeAt > 30_000) {
                lastCameraChimeAt = System.currentTimeMillis(); chime(2)
            }
            return "Speed camera ${cam}m ahead (OpenStreetMap) · limit $limit km/h"
        }
        if (kmh > limit + 3) {
            if (System.currentTimeMillis() - lastChimeAt > 15_000) {
                lastChimeAt = System.currentTimeMillis(); chime(1)
            }
            val src = if (Prefs.speedLimit(context) > 0) "your limit"
                else if (roadLimitKmh != null) "road limit (OpenStreetMap)"
                else "default limit — set yours in Settings"
            return "Over speed: ${kmh.toInt()} km/h · $src $limit km/h"
        }
        return null
    }

    /** Headlight reminder: first time past 10 km/h after dark. */
    fun headlightDue(context: Context, kmh: Float): Boolean {
        if (!Prefs.headlightReminder(context) || headlightShownThisDrive)
            return false
        if (kmh < 10f) return false
        val hour = java.util.Calendar.getInstance().apply {
            timeInMillis = TimeFix.nowMs() }.get(java.util.Calendar.HOUR_OF_DAY)
        if (hour >= 18 || hour < 6) { headlightShownThisDrive = true; return true }
        return false
    }

    fun doorBeep(context: Context) {
        if (Prefs.doorBeep(context)) chime(3)
    }

    private fun chime(times: Int) {
        Thread {
            try {
                val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
                repeat(times) {
                    tg.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
                    Thread.sleep(260)
                }
                tg.release()
            } catch (_: Throwable) { }
        }.start()
    }

    /** Throttled Overpass lookup for maxspeed + speed cameras near fix. */
    fun maybeQueryRoadData(context: Context, loc: Location) {
        val now = System.currentTimeMillis()
        if (now - lastQueryAt < 45_000) return
        val moved = FloatArray(1)
        Location.distanceBetween(lastQueryLat, lastQueryLon,
            loc.latitude, loc.longitude, moved)
        if (lastQueryAt > 0 && moved[0] < 300f) return
        if (!OfflineMaps.hasInternet(context)) return
        lastQueryAt = now; lastQueryLat = loc.latitude; lastQueryLon = loc.longitude
        Thread {
            try {
                val q = "[out:json][timeout:10];(" +
                    "way(around:120,${loc.latitude},${loc.longitude})[maxspeed];" +
                    "node(around:800,${loc.latitude},${loc.longitude})" +
                    "[highway=speed_camera];);out tags center 20;"
                val conn = URL("https://overpass-api.de/api/interpreter?data=" +
                    URLEncoder.encode(q, "UTF-8"))
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 12000
                conn.setRequestProperty("User-Agent", "Driveline/0.5 (Android head-unit launcher)")
                if (conn.responseCode != 200) return@Thread
                val body = conn.inputStream.bufferedReader().readText()
                val ms = Regex("\"maxspeed\"\\s*:\\s*\"(\\d+)").find(body)
                    ?.groupValues?.get(1)?.toIntOrNull()
                if (ms != null && ms in 10..200) {
                    roadLimitKmh = ms; dataSource = "OpenStreetMap"
                }
                // Nearest camera node centre, if any returned.
                val centres = Regex("\"lat\"\\s*:\\s*([\\d.]+),\\s*\"lon\"\\s*:\\s*([\\d.]+)")
                    .findAll(body).mapNotNull {
                        val la = it.groupValues[1].toDoubleOrNull()
                        val lo = it.groupValues[2].toDoubleOrNull()
                        if (la != null && lo != null) la to lo else null }.toList()
                cameraNearM = if (body.contains("speed_camera") && centres.isNotEmpty()) {
                    centres.minOf { (la, lo) ->
                        val d = FloatArray(1)
                        Location.distanceBetween(loc.latitude, loc.longitude, la, lo, d)
                        d[0].toInt() }
                } else null
            } catch (_: Throwable) { }
        }.start()
    }
}

/**
 * Vehicle status: fuel from OBD PID 012F, gear estimated from speed
 * (labelled estimate), doors only when the unit actually reports them
 * via a known CAN broadcast. Unknown stays unknown — never faked.
 */
object VehicleStatus {
    @Volatile var doorState: String? = null; private set  // "open"/"closed"
    @Volatile var lastDoorSignalAt = 0L; private set
    @Volatile var lastBroadcastAction: String? = null; private set

    /** Candidate CAN-box broadcast actions seen on aftermarket units. */
    val DOOR_ACTIONS = listOf(
        "com.android.canbus.DOOR", "com.canbus.DOOR_STATE",
        "android.intent.action.CAR_DOOR", "com.microntek.canbus",
        "com.hiworld.canbus", "com.raise.canbus",
        "com.syu.canbus", "com.fyt.canbus")

    fun onBroadcast(action: String?, extras: android.os.Bundle?) {
        if (action == null) return
        lastBroadcastAction = action
        val text = buildString {
            append(action.lowercase())
            extras?.keySet()?.forEach { k ->
                append(' '); append(k.lowercase()); append('=')
                append(extras.get(k).toString().lowercase()) }
        }
        when {
            "door" in text && ("open" in text || "=1" in text || "true" in text) -> {
                doorState = "open"; lastDoorSignalAt = System.currentTimeMillis() }
            "door" in text && ("closed" in text || "close" in text || "=0" in text) -> {
                doorState = "closed"; lastDoorSignalAt = System.currentTimeMillis() }
        }
    }

    fun fuelText(): String = Obd.fuelPct?.let { "Fuel ${it.toInt()}%" } ?: "Fuel --"
    fun gearText(kmh: Float): String =
        if (kmh > 3f) "Gear D (est.)" else "Gear P (est.)"
    fun doorsText(): String = when (doorState) {
        "open" -> "Door open"; "closed" -> "Doors closed"
        else -> "Doors --" }
    fun summary(kmh: Float): String =
        "${fuelText()} · ${gearText(kmh)} · ${doorsText()}"
}
