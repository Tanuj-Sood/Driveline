package com.beru.driveline

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh

/**
 * Offline map packs: pre-download OpenStreetMap tiles around a centre
 * (usually the car's GPS position) while the unit has internet, into the
 * same disk cache [OsmMapView] reads, so the widget and navigation keep
 * showing a real map + GPS dot with no connection at all.
 *
 * Tiles live in filesDir/osm-tiles (persistent, not cacheDir which the
 * system may purge on storage pressure). OsmMapView checks both.
 */
object OfflineMaps {
    const val MAX_PACK_BYTES = 120L * 1024 * 1024   // 120 MB storage cap
    const val MAX_TILES = 6000
    private const val UA = "Driveline/0.4 (Android head-unit launcher)"

    fun tileRoot(context: Context): File =
        File(context.filesDir, "osm-tiles")

    fun legacyTileRoot(context: Context): File =
        File(context.cacheDir, "osm-tiles")

    fun hasInternet(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.activeNetworkInfo?.isConnected == true
    } catch (_: Throwable) { false }

    /** Total bytes of downloaded/cached tiles (both roots). */
    fun storageBytes(context: Context): Long {
        var total = 0L
        for (root in listOf(tileRoot(context), legacyTileRoot(context))) {
            try {
                root.walkTopDown().forEach { if (it.isFile) total += it.length() }
            } catch (_: Throwable) { }
        }
        return total
    }

    fun tileCount(context: Context): Int {
        var n = 0
        for (root in listOf(tileRoot(context), legacyTileRoot(context))) {
            try { root.walkTopDown().forEach { if (it.isFile) n++ } }
            catch (_: Throwable) { }
        }
        return n
    }

    private fun tileX(lon: Double, z: Int): Int =
        floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()

    private fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return floor((1.0 - ln(Math.tan(r) + 1.0 / cos(r)) / PI) / 2.0 *
            (1 shl z)).toInt()
    }

    /** Tiles needed for [radiusKm] around centre at zooms 12..16. */
    fun plan(lat: Double, lon: Double, radiusKm: Double = 12.0):
        List<Triple<Int, Int, Int>> {
        val out = ArrayList<Triple<Int, Int, Int>>()
        val dLat = radiusKm / 111.0
        val dLon = radiusKm / (111.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.2))
        for (z in 12..16) {
            val x0 = tileX(lon - dLon, z); val x1 = tileX(lon + dLon, z)
            val y0 = tileY(lat + dLat, z); val y1 = tileY(lat - dLat, z)
            for (x in x0..x1) for (y in y0..y1) {
                if (y in 0 until (1 shl z)) out.add(Triple(z, x, y))
            }
            if (out.size > MAX_TILES) break
        }
        return out.take(MAX_TILES)
    }

    /**
     * Download a pack around [lat]/[lon]. Blocking — call off main thread.
     * [onProgress] receives (done, total, bytesSoFar). Returns summary text.
     * Already-cached tiles are skipped, so re-running tops up the pack.
     */
    fun downloadPack(context: Context, lat: Double, lon: Double,
                     radiusKm: Double = 12.0,
                     onProgress: (Int, Int, Long) -> Unit): String {
        if (!hasInternet(context))
            return "No internet — connect Wi-Fi/hotspot, then download the pack."
        val tiles = plan(lat, lon, radiusKm)
        var done = 0; var fetched = 0; var bytes = storageBytes(context)
        for ((z, x, y) in tiles) {
            val file = File(File(File(tileRoot(context), "$z"), "$x"), "$y.png")
            val legacy = File(File(File(legacyTileRoot(context), "$z"), "$x"), "$y.png")
            if (!file.isFile && !legacy.isFile) {
                if (bytes >= MAX_PACK_BYTES) {
                    onProgress(done, tiles.size, bytes)
                    return "Storage cap reached (120 MB). Pack has $done areas saved."
                }
                val n = fetchTile(file, z, x, y)
                if (n > 0) { fetched++; bytes += n }
            }
            done++
            if (done % 25 == 0 || done == tiles.size)
                onProgress(done, tiles.size, bytes)
        }
        Prefs.saveMapPack(context, lat, lon, System.currentTimeMillis())
        return "Offline pack ready: $fetched new tiles, " +
            "${tiles.size} total around you (${bytes / (1024 * 1024)} MB)."
    }

    private fun fetchTile(file: File, z: Int, x: Int, y: Int): Long {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("https://tile.openstreetmap.org/$z/$x/$y.png")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", UA)
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return 0
            val data = conn.inputStream.readBytes()
            if (data.isEmpty()) return 0
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use { it.write(data) }
            if (!tmp.renameTo(file)) tmp.delete()
            data.size.toLong()
        } catch (_: Throwable) { 0 } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    fun clearPack(context: Context) {
        try { tileRoot(context).deleteRecursively() } catch (_: Throwable) { }
        Prefs.clearMapPack(context)
    }
}

/** Saved places for offline search: Home, Work and favourites. */
object SavedPlaces {
    data class Place(val name: String, val lat: Double, val lon: Double)

    fun all(context: Context): List<Place> = Prefs.savedPlaces(context)
        .mapNotNull { line ->
            val p = line.split("|")
            if (p.size == 3) Place(p[0], p[1].toDoubleOrNull() ?: return@mapNotNull null,
                p[2].toDoubleOrNull() ?: return@mapNotNull null) else null
        }

    fun save(context: Context, place: Place) {
        val list = all(context).filter { !it.name.equals(place.name, true) } + place
        Prefs.saveSavedPlaces(context, list.map { "${it.name}|${it.lat}|${it.lon}" })
    }

    fun search(context: Context, query: String): List<Place> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all(context)
        return all(context).filter { it.name.lowercase().contains(q) }
    }
}

/**
 * Head units often boot with a wrong system date (flat RTC battery).
 * GPS fixes carry true UTC time; when it disagrees with the system clock
 * by more than a day we display GPS-corrected time everywhere.
 */
object TimeFix {
    @Volatile private var offsetMs: Long = 0
    @Volatile var usingGpsTime: Boolean = false
        private set

    fun onGpsTime(gpsTimeMs: Long) {
        if (gpsTimeMs <= 0) return
        val diff = gpsTimeMs - System.currentTimeMillis()
        if (kotlin.math.abs(diff) > 24L * 3600 * 1000) {
            offsetMs = diff; usingGpsTime = true
        } else if (usingGpsTime && kotlin.math.abs(diff) < 60_000) {
            offsetMs = 0; usingGpsTime = false
        }
    }

    fun nowMs(): Long = System.currentTimeMillis() + offsetMs
    fun now(): java.util.Date = java.util.Date(nowMs())
}
