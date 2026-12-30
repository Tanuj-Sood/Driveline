package com.beru.driveline

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/** Keyless weather via Open-Meteo (no API key). Manual city name from
 *  Settings; graceful offline fallback text. */
object Weather {
    fun fetch(city: String, callback: (String) -> Unit) {
        if (city.isBlank()) { callback("Set your city in Settings for weather"); return }
        thread {
            val result = try {
                val geo = JSONObject(URL(
                    "https://geocoding-api.open-meteo.com/v1/search?count=1&name=" +
                        URLEncoder.encode(city, "UTF-8")).readText())
                val first = geo.optJSONArray("results")?.optJSONObject(0)
                if (first == null) {
                    post(callback, "City not found: $city"); return@thread
                }
                val lat = first.getDouble("latitude"); val lon = first.getDouble("longitude")
                val wx = JSONObject(URL(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,weather_code").readText())
                val cur = wx.getJSONObject("current")
                val temp = cur.getDouble("temperature_2m")
                "${first.optString("name", city)}  ${temp.toInt()}°C  ${describe(cur.optInt("weather_code"))}"
            } catch (_: Exception) { "Weather unavailable offline" }
            post(callback, result)
        }
    }
    private fun post(cb: (String) -> Unit, s: String) {
        Handler(Looper.getMainLooper()).post { cb(s) }
    }
    private fun describe(code: Int) = when (code) {
        0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Overcast"
        45, 48 -> "Fog"; in 51..57 -> "Drizzle"; in 61..67 -> "Rain"
        in 71..77 -> "Snow"; in 80..82 -> "Showers"; in 95..99 -> "Thunderstorm"
        else -> ""
    }
}
