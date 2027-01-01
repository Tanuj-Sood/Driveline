package com.beru.driveline

import android.content.Context
import android.graphics.Color

object Prefs {
    private const val FILE = "driveline"
    val ACCENTS = intArrayOf(
        Color.parseColor("#FFFFFF"), Color.parseColor("#FF3B30"),
        Color.parseColor("#FFB454"), Color.parseColor("#7EE08A"),
        Color.parseColor("#B79CFF"), Color.parseColor("#2E9BFF")
    )
    /** Car paint palette (separate from UI accent). Black first: tester request. */
    val PAINTS: List<Pair<String, Int>> = listOf(
        "Black" to Color.parseColor("#23262C"),
        "White" to Color.parseColor("#EEF1F4"),
        "Silver" to Color.parseColor("#AEB6BF"),
        "Grey" to Color.parseColor("#565D66"),
        "Red" to Color.parseColor("#8F1016"),
        "Blue" to Color.parseColor("#0F3E8C"),
        "Green" to Color.parseColor("#0E5230"),
        "Orange" to Color.parseColor("#C85A10")
    )
    val CAR_STYLES = arrayOf("Sedan", "Hatchback", "SUV", "Sports")

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun name(c: Context) = p(c).getString("name", "Beru") ?: "Beru"
    fun accent(c: Context): Int {
        val stored = p(c).getInt("accent", ACCENTS[0])
        // Old default was bright blue (tester: blue cards) -> neutral white.
        return if (stored == Color.parseColor("#4CC2FF")) ACCENTS[0] else stored
    }
    fun chime(c: Context) = p(c).getBoolean("chime", true)
    fun voice(c: Context) = p(c).getBoolean("voice", true)
    /** 12-hour clock with AM/PM by default (tester request); off = 24-hour. */
    fun clock12(c: Context) = p(c).getBoolean("clock12", true)
    fun saveClock12(c: Context, v: Boolean) = p(c).edit().putBoolean("clock12", v).apply()
    fun greeting(c: Context) = p(c).getString("greeting", "Welcome back, {name}") ?: "Welcome back, {name}"
    fun logoText(c: Context) = p(c).getString("logo", "DRIVELINE") ?: "DRIVELINE"
    fun carStyle(c: Context) = p(c).getInt("carStyle", 0).coerceIn(0, CAR_STYLES.lastIndex)
    /** Paint colour; defaults to silver (matching the studio render).
     *  Older builds defaulted to the bright-blue UI accent — that made the
     *  car look wrong, so a stored accent-blue paint is treated as unset. */
    fun paint(c: Context): Int {
        val stored = p(c).getInt("paint", PAINTS[2].second)
        return if (stored == Color.parseColor("#4CC2FF")) PAINTS[2].second else stored
    }
    fun savePaint(c: Context, colour: Int) = p(c).edit().putInt("paint", colour).apply()
    fun paintName(colour: Int): String =
        PAINTS.firstOrNull { it.second == colour }?.first ?: "Custom"
    fun carModelId(c: Context) = p(c).getString("carModel", null)
    fun carPhoto(c: Context) = p(c).getString("carPhoto", null)
    fun city(c: Context) = p(c).getString("city", "") ?: ""
    fun carPlayPackage(c: Context) = p(c).getString("carPlayPkg", null)
    fun androidAutoPackage(c: Context) = p(c).getString("androidAutoPkg", null)
    fun saveCarPlayPackage(c: Context, pkg: String?) =
        p(c).edit().putString("carPlayPkg", pkg).apply()
    fun saveAndroidAutoPackage(c: Context, pkg: String?) =
        p(c).edit().putString("androidAutoPkg", pkg).apply()
    /** Bottom pill choices, comma-separated keys. */
    val PILL_OPTIONS = listOf("drive", "date", "weather", "speed",
        "rpm", "coolant", "battery", "fuel", "gear", "doors")
    fun pills(c: Context): List<String> =
        (p(c).getString("pills", "drive,date,weather") ?: "drive,date,weather")
            .split(",").filter { it in PILL_OPTIONS }.ifEmpty { listOf("drive", "date", "weather") }
    fun savePills(c: Context, pills: List<String>) =
        p(c).edit().putString("pills", pills.joinToString(",")).apply()
    fun obdMode(c: Context) = p(c).getString("obdMode", "off") ?: "off"
    fun saveObdMode(c: Context, m: String) = p(c).edit().putString("obdMode", m).apply()
    fun obdHost(c: Context) = p(c).getString("obdHost", "192.168.0.10") ?: "192.168.0.10"
    fun obdPort(c: Context) = p(c).getInt("obdPort", 35000)
    fun saveObdWifi(c: Context, host: String, port: Int) =
        p(c).edit().putString("obdHost", host).putInt("obdPort", port).apply()
    fun lastLat(c: Context) = p(c).getFloat("lastLat", 0f)
    fun lastLon(c: Context) = p(c).getFloat("lastLon", 0f)
    fun saveLastLocation(c: Context, lat: Double, lon: Double) =
        p(c).edit().putFloat("lastLat", lat.toFloat()).putFloat("lastLon", lon.toFloat()).apply()
    fun eqPreset(c: Context) = p(c).getString("eqPreset", "Flat") ?: "Flat"
    fun eqBands(c: Context): String = p(c).getString("eqBands", "") ?: ""
    fun eqBass(c: Context) = p(c).getInt("eqBass", 0)
    fun eqVirt(c: Context) = p(c).getInt("eqVirt", 0)
    fun saveEq(c: Context, preset: String, bands: String, bass: Int, virt: Int) =
        p(c).edit().putString("eqPreset", preset).putString("eqBands", bands)
            .putInt("eqBass", bass).putInt("eqVirt", virt).apply()
    fun setupDone(c: Context) = p(c).getBoolean("setupDone", false)
    fun savedPlaces(c: Context): List<String> =
        (p(c).getString("savedPlaces", "") ?: "").split("\n").filter { it.isNotBlank() }
    fun saveSavedPlaces(c: Context, places: List<String>) =
        p(c).edit().putString("savedPlaces", places.joinToString("\n")).apply()
    fun mapPackAt(c: Context) = p(c).getLong("mapPackAt", 0L)
    fun saveMapPack(c: Context, lat: Double, lon: Double, at: Long) =
        p(c).edit().putFloat("mapPackLat", lat.toFloat())
            .putFloat("mapPackLon", lon.toFloat()).putLong("mapPackAt", at).apply()
    fun clearMapPack(c: Context) = p(c).edit().remove("mapPackAt").apply()

    fun save(c: Context, name: String, accent: Int, chime: Boolean, voice: Boolean,
             greeting: String, logo: String, carStyle: Int, city: String) {
        p(c).edit().putString("name", name.ifBlank { "Beru" }).putInt("accent", accent)
            .putBoolean("chime", chime).putBoolean("voice", voice)
            .putString("greeting", greeting.ifBlank { "Welcome back, {name}" })
            .putString("logo", logo.ifBlank { "DRIVELINE" })
            .putInt("carStyle", carStyle).putString("city", city.trim()).apply()
    }
    fun saveCarModel(c: Context, id: String) =
        p(c).edit().putString("carModel", id).apply()
    fun saveCarPhoto(c: Context, uri: String?) =
        p(c).edit().putString("carPhoto", uri).apply()
    fun markSetupDone(c: Context) = p(c).edit().putBoolean("setupDone", true).apply()

    // ---- v0.5.0 ----
    fun themeName(c: Context) = p(c).getString("theme", "Classic") ?: "Classic"
    fun saveTheme(c: Context, t: String) = p(c).edit().putString("theme", t).apply()
    fun overspeedOn(c: Context) = p(c).getBoolean("overspeedOn", true)
    fun saveOverspeedOn(c: Context, v: Boolean) = p(c).edit().putBoolean("overspeedOn", v).apply()
    /** User-set limit km/h; 0 = use road limit where known, else 80. */
    fun speedLimit(c: Context) = p(c).getInt("speedLimit", 0)
    fun saveSpeedLimit(c: Context, v: Int) = p(c).edit().putInt("speedLimit", v).apply()
    fun cameraAlerts(c: Context) = p(c).getBoolean("cameraAlerts", true)
    fun saveCameraAlerts(c: Context, v: Boolean) = p(c).edit().putBoolean("cameraAlerts", v).apply()
    fun headlightReminder(c: Context) = p(c).getBoolean("headlightReminder", true)
    fun saveHeadlightReminder(c: Context, v: Boolean) = p(c).edit().putBoolean("headlightReminder", v).apply()
    fun doorBeep(c: Context) = p(c).getBoolean("doorBeep", true)
    fun saveDoorBeep(c: Context, v: Boolean) = p(c).edit().putBoolean("doorBeep", v).apply()
    /** Open the unit's Bluetooth music screen when a phone connects for
     *  music (vendor AVRCP apps only start playing once opened). Default on. */
    fun btAutoOpen(c: Context) = p(c).getBoolean("btAutoOpen", true)
    fun saveBtAutoOpen(c: Context, v: Boolean) = p(c).edit().putBoolean("btAutoOpen", v).apply()
    fun updateAuto(c: Context) = p(c).getBoolean("updateAuto", true)
    fun saveUpdateAuto(c: Context, v: Boolean) = p(c).edit().putBoolean("updateAuto", v).apply()
    fun fontScale(c: Context) = p(c).getFloat("fontScale", 1f)
    fun saveFontScale(c: Context, v: Float) = p(c).edit().putFloat("fontScale", v).apply()
    /** In-app brightness 0..100; -1 = follow system. */
    fun brightness(c: Context) = p(c).getInt("brightness", -1)
    fun saveBrightness(c: Context, v: Int) = p(c).edit().putInt("brightness", v).apply()
    fun countryPack(c: Context) = p(c).getString("countryPack", null)
    fun saveCountryPack(c: Context, v: String?) = p(c).edit().putString("countryPack", v).apply()
    /** Learned door-signal broadcast action, if the unit ever sent one. */
    fun doorSignal(c: Context) = p(c).getString("doorSignal", null)
    fun saveDoorSignal(c: Context, v: String?) = p(c).edit().putString("doorSignal", v).apply()
    /** Manual date correction offset ms, set when GPS/network unavailable. */
    fun manualTimeOffset(c: Context) = p(c).getLong("manualTimeOffset", 0L)
    fun saveManualTimeOffset(c: Context, v: Long) = p(c).edit().putLong("manualTimeOffset", v).apply()

    /** Clean display name: first word, letters only, capitalised.
     *  Guards against garbled stored names reaching welcome/TTS. */
    fun cleanName(c: Context): String {
        val raw = name(c).trim()
        val first = raw.split(Regex("\\s+")).firstOrNull()
            ?.filter { it.isLetter() || it == '-' || it == '\'' } ?: ""
        if (first.length < 2) return "Driver"
        return first.lowercase().replaceFirstChar { it.uppercase() }
    }
    fun greetingText(c: Context): String {
        val t = greeting(c).trim().ifBlank { "Welcome back, {name}" }
        val withName = if (t.contains("{name}")) t.replace("{name}", cleanName(c))
            else "$t, ${cleanName(c)}"
        return withName.replace(Regex("\\s+"), " ").trim()
    }
}
