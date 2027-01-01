package com.beru.driveline

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update check against GitHub Releases of Tanuj-Sood/Driveline.
 * Manual from Settings, or auto on Wi-Fi at startup (toggle). Download
 * + system install prompt only — never silent install.
 */
object UpdateCheck {
    const val CURRENT = "0.5.0"
    private const val API =
        "https://api.github.com/repos/Tanuj-Sood/Driveline/releases/latest"

    data class Release(val version: String, val apkUrl: String?,
                       val notes: String, val pageUrl: String)

    fun isWifi(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.activeNetworkInfo?.type == ConnectivityManager.TYPE_WIFI
    } catch (_: Throwable) { false }

    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v")
            .split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }; val y = pb.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Blocking network; call off main thread. */
    fun fetchLatest(): Release? = try {
        val conn = URL(API).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "Driveline/$CURRENT")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode != 200) null else {
            val body = conn.inputStream.bufferedReader().readText()
            val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)
                ?.groupValues?.get(1) ?: ""
            val apk = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"")
                .find(body)?.groupValues?.get(1)
            val page = Regex("\"html_url\"\\s*:\\s*\"([^\"]+/releases/tag/[^\"]+)\"")
                .find(body)?.groupValues?.get(1) ?: ""
            val notes = Regex("\"body\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .find(body)?.groupValues?.get(1)
                ?.replace("\\r\\n", "\n")?.replace("\\n", "\n")
                ?.replace("\\\"", "\"") ?: ""
            Release(tag.removePrefix("v"), apk, notes.take(600), page)
        }
    } catch (_: Throwable) { null }

    fun check(activity: Activity, silentIfCurrent: Boolean) {
        Thread {
            val rel = fetchLatest()
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                when {
                    rel == null -> if (!silentIfCurrent) Toast.makeText(activity,
                        "Update check failed — no internet or GitHub unreachable",
                        Toast.LENGTH_LONG).show()
                    newer(rel.version, CURRENT) -> offer(activity, rel)
                    !silentIfCurrent -> Toast.makeText(activity,
                        "Driveline $CURRENT is up to date", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun offer(activity: Activity, rel: Release) {
        AlertDialog.Builder(activity)
            .setTitle("Driveline ${rel.version} available")
            .setMessage("You have $CURRENT.\n\n${rel.notes}")
            .setPositiveButton("Download & install") { _, _ ->
                if (rel.apkUrl != null) download(activity, rel)
                else openPage(activity, rel) }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun openPage(activity: Activity, rel: Release) {
        try { activity.startActivity(Intent(Intent.ACTION_VIEW,
            Uri.parse(rel.pageUrl))) } catch (_: Throwable) { }
    }

    private fun download(activity: Activity, rel: Release) {
        Toast.makeText(activity, "Downloading Driveline ${rel.version}…",
            Toast.LENGTH_LONG).show()
        Thread {
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val file = File(dir, "Driveline-v${rel.version}.apk")
                val conn = URL(rel.apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000; conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "Driveline/$CURRENT")
                conn.instanceFollowRedirects = true
                if (conn.responseCode != 200) throw Exception("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    FileOutputStream(file).use { input.copyTo(it) } }
                activity.runOnUiThread { install(activity, file) }
            } catch (e: Throwable) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Download failed: ${e.message}",
                        Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun install(activity: Activity, file: File) {
        try {
            if (Build.VERSION.SDK_INT >= 26 &&
                !activity.packageManager.canRequestPackageInstalls()) {
                Toast.makeText(activity,
                    "Allow Driveline to install updates, then check again",
                    Toast.LENGTH_LONG).show()
                activity.startActivity(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.packageName)))
                return
            }
            val uri = Uri.parse("content://" + activity.packageName +
                ".fileprovider/" + file.name)
            activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK) })
        } catch (e: Throwable) {
            Toast.makeText(activity, "Install failed: ${e.message}",
                Toast.LENGTH_LONG).show()
        }
    }
}
