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
            conn = Net.open("https://tile.openstreetmap.org/$z/$x/$y.png", UA)
            conn.connectTimeout = 8000; conn.readTimeout = 10000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                DiagLog.log("maps", "tile $z/$x/$y HTTP ${conn.responseCode}")
                return 0
            }
            val data = conn.inputStream.readBytes()
            if (data.isEmpty()) return 0
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use { it.write(data) }
            if (!tmp.renameTo(file)) tmp.delete()
            data.size.toLong()
        } catch (e: Throwable) {
            DiagLog.log("maps", "tile $z/$x/$y failed: " +
                "${e.javaClass.simpleName} ${e.message ?: ""}")
            0
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }


    // ---- Country packs (one at a time) ----
    data class Country(val name: String, val minLat: Double, val maxLat: Double,
                       val minLon: Double, val maxLon: Double)
    val COUNTRIES = listOf(
        Country("Pakistan", 23.5, 37.1, 60.9, 77.9),
        Country("India", 6.7, 35.7, 68.1, 97.4),
        Country("Saudi Arabia", 16.3, 32.2, 34.5, 55.7),
        Country("UAE", 22.6, 26.1, 51.5, 56.4))
    /** Zooms 7..12 keep a whole country storable; street detail comes
     *  from the around-car pack / live tiles. Cap protects small units. */
    const val COUNTRY_MAX_TILES = 22000
    const val COUNTRY_MAX_BYTES = 320L * 1024 * 1024
    private const val AVG_TILE_BYTES = 16L * 1024

    fun countryPlan(country: Country): List<Triple<Int, Int, Int>> {
        val out = ArrayList<Triple<Int, Int, Int>>()
        for (z in 7..12) {
            val x0 = tileX(country.minLon, z); val x1 = tileX(country.maxLon, z)
            val y0 = tileY(country.maxLat, z); val y1 = tileY(country.minLat, z)
            for (x in x0..x1) for (y in y0..y1)
                if (y in 0 until (1 shl z)) out.add(Triple(z, x, y))
            if (out.size > COUNTRY_MAX_TILES) break
        }
        return out.take(COUNTRY_MAX_TILES)
    }
    fun countryEstimateMb(country: Country): Long =
        countryPlan(country).size * AVG_TILE_BYTES / (1024 * 1024)

    /** Download a whole-country pack, replacing any previous country.
     *  Blocking; progress (done,total,bytes). 4 parallel fetchers. */
    fun downloadCountry(context: Context, country: Country,
                        onProgress: (Int, Int, Long) -> Unit): String {
        if (!hasInternet(context))
            return "No internet — connect Wi-Fi/hotspot, then download."
        val tiles = countryPlan(country)
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val bytes = java.util.concurrent.atomic.AtomicLong(0)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val latch = java.util.concurrent.CountDownLatch(tiles.size)
        for ((z, x, y) in tiles) pool.execute {
            try {
                if (bytes.get() < COUNTRY_MAX_BYTES) {
                    val file = File(File(File(tileRoot(context), "$z"), "$x"), "$y.png")
                    if (file.isFile) bytes.addAndGet(file.length())
                    else bytes.addAndGet(fetchTile(file, z, x, y))
                }
            } catch (_: Throwable) { } finally {
                val d = done.incrementAndGet()
                if (d % 100 == 0 || d == tiles.size)
                    onProgress(d, tiles.size, bytes.get())
                latch.countDown()
            }
        }
        latch.await(); pool.shutdown()
        Prefs.saveCountryPack(context, country.name)
        return "${country.name} offline map ready: ${tiles.size} tiles, " +
            "${bytes.get() / (1024 * 1024)} MB. Street-level detail: also " +
            "download the around-car pack. Search/routing offline use " +
            "saved places only."
    }
    fun clearCountry(context: Context) {
        clearPack(context); Prefs.saveCountryPack(context, null)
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
    @Volatile var source: String = "system"; private set
    private var manualLoaded = false

    /** Load a manual correction saved earlier (no GPS/network case). */
    fun init(context: Context) {
        if (manualLoaded) return; manualLoaded = true
        val manual = Prefs.manualTimeOffset(context)
        if (manual != 0L && kotlin.math.abs(manual) > 24L * 3600 * 1000) {
            offsetMs = manual; source = "manual"
        }
        if (systemDateImplausible()) fetchNetworkTime(context)
    }

    /** Head units with flat RTC often boot in a past year. */
    fun systemDateImplausible(): Boolean {
        val year = java.util.Calendar.getInstance()
            .get(java.util.Calendar.YEAR)
        return year < 2025 || year > 2035
    }

    /** HTTP Date header as a clock source when online (no GPS fix). */
    fun fetchNetworkTime(context: Context) {
        if (!OfflineMaps.hasInternet(context)) return
        Thread {
            try {
                val conn = Net.open("https://tile.openstreetmap.org/0/0/0.png")
                conn.connectTimeout = 6000; conn.readTimeout = 6000
                conn.requestMethod = "HEAD"
                conn.setRequestProperty("User-Agent", "Driveline/0.5")
                val date = conn.getHeaderFieldDate("Date", 0L)
                if (date > 0) onExternalTime(date, "network")
                conn.disconnect()
            } catch (_: Throwable) { }
        }.start()
    }

    fun onExternalTime(trueMs: Long, from: String) {
        if (trueMs <= 0) return
        val diff = trueMs - System.currentTimeMillis()
        if (kotlin.math.abs(diff) > 24L * 3600 * 1000) {
            offsetMs = diff; source = from
            if (from == "GPS") usingGpsTime = true
        }
    }

    fun onGpsTime(gpsTimeMs: Long) {
        if (gpsTimeMs <= 0) return
        val diff = gpsTimeMs - System.currentTimeMillis()
        if (kotlin.math.abs(diff) > 24L * 3600 * 1000) {
            offsetMs = diff; usingGpsTime = true; source = "GPS"
        } else if (usingGpsTime && kotlin.math.abs(diff) < 60_000) {
            offsetMs = 0; usingGpsTime = false; source = "system"
        }
    }

    fun nowMs(): Long = System.currentTimeMillis() + offsetMs
    fun now(): java.util.Date = java.util.Date(nowMs())
}
