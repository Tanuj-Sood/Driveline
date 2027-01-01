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

/**
 * In-app update check against GitHub Releases of Tanuj-Sood/Driveline.
 * Manual from Settings, or auto on Wi-Fi at startup (toggle). Download
 * + system install prompt only — never silent install.
 *
 * Old head units often cannot reach api.github.com (TLS 1.2 not enabled
 * by default on API < 24 vendor stacks, stale CA store, captive DNS), so
 * the check tries several endpoints in order and reports the exact
 * failure instead of a bare "unreachable":
 *  1. api.github.com releases/latest
 *  2. raw.githubusercontent.com version.json in the repo
 *  3. github.com releases/latest redirect (tag from Location header)
 *  4. github.com releases atom feed
 */
object UpdateCheck {
    const val FALLBACK_CURRENT = "0.5.2"
    const val RELEASES_PAGE =
        "https://github.com/Tanuj-Sood/Driveline/releases"
    private const val API =
        "https://api.github.com/repos/Tanuj-Sood/Driveline/releases/latest"
    private const val RAW_VERSION =
        "https://raw.githubusercontent.com/Tanuj-Sood/Driveline/main/version.json"
    private const val LATEST_PAGE =
        "https://github.com/Tanuj-Sood/Driveline/releases/latest"
    private const val ATOM =
        "https://github.com/Tanuj-Sood/Driveline/releases.atom"

    /** Last check outcome, shown in the diagnosis report. */
    @Volatile var lastStatus: String = "not checked yet"
        private set

    fun current(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0)
            .versionName ?: FALLBACK_CURRENT
    } catch (_: Throwable) { FALLBACK_CURRENT }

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

    private fun apkUrlFor(version: String) =
        "https://github.com/Tanuj-Sood/Driveline/releases/download/" +
            "v$version/Driveline-v$version.apk"

    /** Parse api.github.com release JSON. Pure — unit-testable. */
    fun parseApi(body: String): Release? {
        val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)
            ?.groupValues?.get(1) ?: return null
        val version = tag.removePrefix("v")
        val apk = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"")
            .find(body)?.groupValues?.get(1) ?: apkUrlFor(version)
        val page = Regex("\"html_url\"\\s*:\\s*\"([^\"]+/releases/tag/[^\"]+)\"")
            .find(body)?.groupValues?.get(1) ?: "$RELEASES_PAGE/tag/v$version"
        val notes = Regex("\"body\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            .find(body)?.groupValues?.get(1)
            ?.replace("\\r\\n", "\n")?.replace("\\n", "\n")
            ?.replace("\\\"", "\"") ?: ""
        return Release(version, apk, notes.take(600), page)
    }

    /** Parse repo version.json. Pure — unit-testable. */
    fun parseVersionJson(body: String): Release? {
        val version = Regex("\"version\"\\s*:\\s*\"v?([0-9][^\"]*)\"").find(body)
            ?.groupValues?.get(1) ?: return null
        val apk = Regex("\"apk\"\\s*:\\s*\"([^\"]+)\"").find(body)
            ?.groupValues?.get(1) ?: apkUrlFor(version)
        val notes = Regex("\"notes\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            .find(body)?.groupValues?.get(1)?.replace("\\n", "\n") ?: ""
        return Release(version, apk, notes.take(600),
            "$RELEASES_PAGE/tag/v$version")
    }

    /** Tag from a releases/latest redirect Location. Pure. */
    fun parseRedirect(location: String?): Release? {
        val version = location?.let {
            Regex("/releases/tag/v?([0-9][^/?#]*)").find(it)?.groupValues?.get(1)
        } ?: return null
        return Release(version, apkUrlFor(version), "",
            "$RELEASES_PAGE/tag/v$version")
    }

    /** First (newest) tag from the releases atom feed. Pure. */
    fun parseAtom(body: String): Release? {
        val version = Regex("/releases/tag/v?([0-9][^\"<]*)").find(body)
            ?.groupValues?.get(1) ?: return null
        return Release(version, apkUrlFor(version), "",
            "$RELEASES_PAGE/tag/v$version")
    }

    private fun fetch(url: String, accept: String): Pair<Int, String> {
        val conn = Net.open(url, "Driveline/${FALLBACK_CURRENT}")
        conn.setRequestProperty("Accept", accept)
        val code = conn.responseCode
        val body = try {
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText() ?: ""
        } catch (_: Throwable) { "" }
        return code to body
    }

    /** Blocking network; call off main thread. Tries every endpoint,
     *  records each failure for the diagnosis report. */
    fun fetchLatest(): Release? {
        val errors = mutableListOf<String>()
        fun attempt(name: String, block: () -> Release?): Release? = try {
            val rel = block()
            if (rel == null) errors.add("$name: no version in reply")
            rel
        } catch (e: Throwable) {
            errors.add("$name: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
            null
        }
        attempt("api.github.com") {
            val (code, body) = fetch(API, "application/vnd.github+json")
            if (code != 200) throw Exception("HTTP $code")
            parseApi(body)
        }?.let { return ok(it, "api.github.com") }
        attempt("raw version.json") {
            val (code, body) = fetch(RAW_VERSION, "application/json")
            if (code != 200) throw Exception("HTTP $code")
            parseVersionJson(body)
        }?.let { return ok(it, "raw version.json") }
        attempt("releases/latest redirect") {
            val conn = Net.open(LATEST_PAGE, "Driveline/$FALLBACK_CURRENT")
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            parseRedirect(conn.getHeaderField("Location"))
                ?: throw Exception("HTTP $code, no tag redirect")
        }?.let { return ok(it, "releases/latest redirect") }
        attempt("releases atom") {
            val (code, body) = fetch(ATOM, "application/atom+xml")
            if (code != 200) throw Exception("HTTP $code")
            parseAtom(body)
        }?.let { return ok(it, "releases atom") }
        lastStatus = "FAILED — " + errors.joinToString(" | ")
        DiagLog.log("update", lastStatus)
        return null
    }

    private fun ok(rel: Release, via: String): Release {
        lastStatus = "latest v${rel.version} via $via"
        DiagLog.log("update", lastStatus)
        return rel
    }

    fun check(activity: Activity, silentIfCurrent: Boolean) {
        val cur = current(activity)
        if (!silentIfCurrent) Toast.makeText(activity,
            "Checking for updates…", Toast.LENGTH_SHORT).show()
        Thread {
            val rel = fetchLatest()
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                when {
                    rel == null -> if (!silentIfCurrent) showFailure(activity, cur)
                    newer(rel.version, cur) -> offer(activity, rel, cur)
                    !silentIfCurrent -> Toast.makeText(activity,
                        "Driveline $cur is up to date", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun showFailure(activity: Activity, cur: String) {
        AlertDialog.Builder(activity)
            .setTitle("Update check could not reach GitHub")
            .setMessage("You have Driveline $cur.\n\n$lastStatus\n\n" +
                "Check the unit is on Wi-Fi/hotspot with internet, then " +
                "retry. Manual update: open this page in the unit " +
                "browser (or a phone) and install the newest APK:\n" +
                RELEASES_PAGE)
            .setPositiveButton("Retry") { _, _ -> check(activity, false) }
            .setNeutralButton("Open releases page") { _, _ ->
                try { activity.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(RELEASES_PAGE))) } catch (_: Throwable) { } }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun offer(activity: Activity, rel: Release, cur: String) {
        AlertDialog.Builder(activity)
            .setTitle("Driveline ${rel.version} available")
            .setMessage("You have $cur.\n\n${rel.notes}")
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
                val conn = Net.open(rel.apkUrl!!, "Driveline/$FALLBACK_CURRENT")
                conn.readTimeout = 60000
                conn.instanceFollowRedirects = true
                if (conn.responseCode != 200)
                    throw Exception("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    FileOutputStream(file).use { input.copyTo(it) } }
                DiagLog.log("update", "downloaded v${rel.version} " +
                    "(${file.length()} bytes)")
                activity.runOnUiThread { install(activity, file) }
            } catch (e: Throwable) {
                lastStatus = "download v${rel.version} FAILED: " +
                    "${e.javaClass.simpleName} ${e.message ?: ""}"
                DiagLog.log("update", lastStatus)
                activity.runOnUiThread {
                    Toast.makeText(activity,
                        "Download failed: ${e.message}. Manual: $RELEASES_PAGE",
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
            DiagLog.log("update", "install failed: $e")
            Toast.makeText(activity, "Install failed: ${e.message}",
                Toast.LENGTH_LONG).show()
        }
    }
}
