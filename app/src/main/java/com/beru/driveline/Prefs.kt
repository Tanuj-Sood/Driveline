package com.beru.driveline

import android.content.Context
import android.graphics.Color

object Prefs {
    private const val FILE = "driveline"
    val ACCENTS = intArrayOf(
        Color.parseColor("#4CC2FF"), Color.parseColor("#FFB454"),
        Color.parseColor("#7EE08A"), Color.parseColor("#FF7A90"),
        Color.parseColor("#B79CFF"), Color.parseColor("#F2F5F9")
    )
    val CAR_STYLES = arrayOf("Sedan", "Hatchback", "SUV", "Sports")

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun name(c: Context) = p(c).getString("name", "Beru") ?: "Beru"
    fun accent(c: Context) = p(c).getInt("accent", ACCENTS[0])
    fun chime(c: Context) = p(c).getBoolean("chime", true)
    fun voice(c: Context) = p(c).getBoolean("voice", true)
    fun greeting(c: Context) = p(c).getString("greeting", "Welcome back, {name}") ?: "Welcome back, {name}"
    fun logoText(c: Context) = p(c).getString("logo", "DRIVELINE") ?: "DRIVELINE"
    fun carStyle(c: Context) = p(c).getInt("carStyle", 0).coerceIn(0, CAR_STYLES.lastIndex)
    fun carModelId(c: Context) = p(c).getString("carModel", null)
    fun carPhoto(c: Context) = p(c).getString("carPhoto", null)
    fun city(c: Context) = p(c).getString("city", "") ?: ""
    fun setupDone(c: Context) = p(c).getBoolean("setupDone", false)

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
    fun greetingText(c: Context) = greeting(c).replace("{name}", name(c))
}
