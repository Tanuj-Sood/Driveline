package com.beru.driveline

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A geographic coordinate, degrees. */
data class GeoPoint(val lat: Double, val lon: Double)

/** One turn-by-turn step of a route. */
data class NavStep(
    val instruction: String,
    val distanceM: Double,
    val location: GeoPoint
)

/** A place returned by destination search. */
data class Place(val name: String, val point: GeoPoint)

/**
 * Process-wide navigation state, shared between the map widget on the home
 * screen and the full-screen navigation activity. All mutation happens on
 * the main thread (network results are posted back before they land here);
 * listeners are invoked on whichever thread calls [notify], so callers
 * should call it from the main thread.
 */
object NavState {
    var destName: String? = null
    var dest: GeoPoint? = null
    var routePoints: List<GeoPoint> = emptyList()
    var steps: List<NavStep> = emptyList()
    var distanceM: Double = 0.0
    var durationS: Double = 0.0
    var instruction: String = ""

    val listeners: MutableSet<() -> Unit> = mutableSetOf()

    // The JVM name differs because java.lang.Object.notify() is final;
    // from Kotlin this is still called as NavState.notify().
    @JvmName("notifyListeners")
    fun notify() {
        // Iterate over a copy so a listener may unregister itself safely.
        for (listener in listeners.toList()) {
            try {
                listener()
            } catch (e: Exception) {
                // A broken listener must not break navigation updates.
            }
        }
    }

    fun clear() {
        destName = null
        dest = null
        routePoints = emptyList()
        steps = emptyList()
        distanceM = 0.0
        durationS = 0.0
        instruction = ""
        notify()
    }
}

/**
 * Destination search (Nominatim) and driving routes (OSRM), both keyless
 * OpenStreetMap-based services. Every call runs on a background thread and
 * delivers its callback on the main thread. Failures are reported through
 * the callback, never thrown.
 */
object NavEngine {

    private const val USER_AGENT = "Driveline/0.4 (Android head-unit launcher)"
    private const val CONNECT_TIMEOUT_MS = 10000
    private const val READ_TIMEOUT_MS = 15000

    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Search for places matching [query]. The callback receives up to six
     * results on the main thread; an empty list means no match or an error
     * (offline included).
     */
    fun search(query: String, callback: (List<Place>) -> Unit) {
        val q = query.trim()
        if (q.isEmpty()) {
            callback(emptyList())
            return
        }
        executor.execute {
            var places: List<Place> = emptyList()
            try {
                val encoded = URLEncoder.encode(q, "UTF-8")
                val body = httpGet(
                    "https://nominatim.openstreetmap.org/search" +
                        "?format=jsonv2&limit=6&q=$encoded"
                )
                if (body != null) places = parsePlaces(body)
            } catch (e: Exception) {
                places = emptyList()
            }
            mainHandler.post { callback(places) }
        }
    }

    /**
     * Fetch a driving route from [from] to [to]. On success [NavState] is
     * updated (route polyline, steps, distance, duration, first instruction)
     * and its listeners notified, then the callback runs with (true, "").
     * On failure the callback runs with (false, message) and [NavState] is
     * left untouched. Destination name/point are the caller's to set.
     */
    fun route(from: GeoPoint, to: GeoPoint, callback: (Boolean, String) -> Unit) {
        executor.execute {
            var ok = false
            var message = ""
            var parsed: ParsedRoute? = null
            try {
                val coords = String.format(
                    Locale.US, "%.6f,%.6f;%.6f,%.6f",
                    from.lon, from.lat, to.lon, to.lat
                )
                val body = httpGet(
                    "https://router.project-osrm.org/route/v1/driving/$coords" +
                        "?overview=full&geometries=geojson&steps=true"
                )
                if (body == null) {
                    message = "Route service unreachable. Check internet."
                } else {
                    parsed = parseRoute(body)
                    if (parsed == null) message = "No driving route found."
                }
            } catch (e: Exception) {
                message = "Route failed: ${e.message ?: "network error"}"
            }
            val result = parsed
            mainHandler.post {
                if (result != null) {
                    NavState.routePoints = result.points
                    NavState.steps = result.steps
                    NavState.distanceM = result.distanceM
                    NavState.durationS = result.durationS
                    NavState.instruction =
                        result.steps.firstOrNull()?.instruction ?: "Head to destination"
                    NavState.notify()
                    ok = true
                    message = ""
                }
                callback(ok, message)
            }
        }
    }

    /** Great-circle distance between two points, metres. */
    fun distanceBetweenM(a: GeoPoint, b: GeoPoint): Double {
        val earthR = 6371000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earthR * atan2(sqrt(h), sqrt(1 - h))
    }

    /**
     * Shortest distance from [p] to the polyline [points], metres, using a
     * local equirectangular projection (accurate enough at road scale).
     * Returns [Double.MAX_VALUE] for an empty polyline.
     */
    fun distanceToRouteM(p: GeoPoint, points: List<GeoPoint>): Double {
        if (points.isEmpty()) return Double.MAX_VALUE
        if (points.size == 1) return distanceBetweenM(p, points[0])
        val latRad = Math.toRadians(p.lat)
        val metresPerDegLat = 111320.0
        val metresPerDegLon = 111320.0 * cos(latRad)
        fun x(q: GeoPoint) = (q.lon - p.lon) * metresPerDegLon
        fun y(q: GeoPoint) = (q.lat - p.lat) * metresPerDegLat
        var best = Double.MAX_VALUE
        for (i in 0 until points.size - 1) {
            val ax = x(points[i]); val ay = y(points[i])
            val bx = x(points[i + 1]); val by = y(points[i + 1])
            val dx = bx - ax; val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq == 0.0) 0.0
            else (((0 - ax) * dx + (0 - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
            val cx = ax + t * dx; val cy = ay + t * dy
            val d = sqrt(cx * cx + cy * cy)
            if (d < best) best = d
        }
        return best
    }

    // ------------------------------------------------------------------ HTTP

    /** GET [urlString] as text, or null on any failure. Blocking; call off-main. */
    private fun httpGet(urlString: String): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(urlString).openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val reader = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8"))
            val sb = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) sb.append(line)
            reader.close()
            return sb.toString()
        } catch (e: Exception) {
            return null
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // Nothing useful to do.
            }
        }
    }

    // --------------------------------------------------------------- Parsing

    private fun parsePlaces(body: String): List<Place> {
        val out = mutableListOf<Place>()
        try {
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = item.optString("display_name").trim()
                val lat = item.optString("lat").toDoubleOrNull() ?: continue
                val lon = item.optString("lon").toDoubleOrNull() ?: continue
                if (name.isNotEmpty()) out.add(Place(name, GeoPoint(lat, lon)))
            }
        } catch (e: Exception) {
            return emptyList()
        }
        return out
    }

    private class ParsedRoute(
        val points: List<GeoPoint>,
        val steps: List<NavStep>,
        val distanceM: Double,
        val durationS: Double
    )

    private fun parseRoute(body: String): ParsedRoute? {
        try {
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") return null
            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null
            val route = routes.optJSONObject(0) ?: return null

            val distance = route.optDouble("distance", 0.0)
            val duration = route.optDouble("duration", 0.0)

            val points = mutableListOf<GeoPoint>()
            val coords = route.optJSONObject("geometry")?.optJSONArray("coordinates")
            if (coords != null) {
                for (i in 0 until coords.length()) {
                    val pair = coords.optJSONArray(i) ?: continue
                    if (pair.length() < 2) continue
                    // GeoJSON order is [lon, lat].
                    points.add(GeoPoint(pair.optDouble(1), pair.optDouble(0)))
                }
            }
            if (points.isEmpty()) return null

            val steps = mutableListOf<NavStep>()
            val legs = route.optJSONArray("legs")
            if (legs != null) {
                for (li in 0 until legs.length()) {
                    val legSteps = legs.optJSONObject(li)?.optJSONArray("steps") ?: continue
                    for (si in 0 until legSteps.length()) {
                        val step = legSteps.optJSONObject(si) ?: continue
                        val maneuver = step.optJSONObject("maneuver")
                        val locArr = maneuver?.optJSONArray("location")
                        val location = if (locArr != null && locArr.length() >= 2) {
                            GeoPoint(locArr.optDouble(1), locArr.optDouble(0))
                        } else {
                            points.last()
                        }
                        steps.add(
                            NavStep(
                                instruction = instructionFor(step, maneuver),
                                distanceM = step.optDouble("distance", 0.0),
                                location = location
                            )
                        )
                    }
                }
            }
            return ParsedRoute(points, steps, distance, duration)
        } catch (e: Exception) {
            return null
        }
    }

    /** Turn an OSRM maneuver + road name into a plain instruction. */
    private fun instructionFor(step: JSONObject, maneuver: JSONObject?): String {
        val type = maneuver?.optString("type") ?: ""
        val modifier = maneuver?.optString("modifier") ?: ""
        val name = step.optString("name").trim()
        val ref = step.optString("ref").trim()
        val road = when {
            name.isNotEmpty() && ref.isNotEmpty() -> "$name ($ref)"
            name.isNotEmpty() -> name
            ref.isNotEmpty() -> ref
            else -> ""
        }
        val onto = if (road.isNotEmpty()) " onto $road" else ""
        val on = if (road.isNotEmpty()) " on $road" else ""
        return when (type) {
            "depart" -> {
                val dir = compass(maneuver?.optDouble("bearing_after", -1.0) ?: -1.0)
                when {
                    dir.isNotEmpty() && road.isNotEmpty() -> "Head $dir on $road"
                    road.isNotEmpty() -> "Head out on $road"
                    dir.isNotEmpty() -> "Head $dir"
                    else -> "Head out"
                }
            }
            "arrive" -> "Arrive at destination"
            "turn" -> "Turn ${modifier.ifEmpty { "ahead" }}$onto"
            "new name" -> "Continue$on"
            "continue" -> "Continue ${modifier.ifEmpty { "straight" }}$on"
            "merge" -> "Merge ${modifier.ifEmpty { "ahead" }}$onto"
            "on ramp" -> "Take the ramp ${modifier.ifEmpty { "ahead" }}$onto"
            "off ramp" -> "Take the exit ${modifier.ifEmpty { "ahead" }}$onto"
            "fork" -> "Keep ${modifier.ifEmpty { "straight" }}$onto"
            "end of road" -> "Turn ${modifier.ifEmpty { "ahead" }}$onto"
            "roundabout", "rotary", "roundabout turn" -> {
                val exit = maneuver?.optInt("exit", 0) ?: 0
                if (exit > 0) "At the roundabout, take exit $exit$onto"
                else "Enter the roundabout$onto"
            }
            "exit roundabout", "exit rotary" -> "Exit the roundabout$onto"
            else -> if (modifier.isNotEmpty()) {
                "Turn $modifier$onto"
            } else {
                "Continue$on"
            }
        }
    }

    private fun compass(bearing: Double): String {
        if (bearing < 0) return ""
        val dirs = arrayOf(
            "north", "north-east", "east", "south-east",
            "south", "south-west", "west", "north-west"
        )
        val idx = (((bearing % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8
        return dirs[idx]
    }
}
