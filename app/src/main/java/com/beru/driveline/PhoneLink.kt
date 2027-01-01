package com.beru.driveline

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ResolveInfo
import android.widget.Toast

/**
 * Apple CarPlay / Android Auto via companion receiver apps.
 * Driveline is GPL-3.0 and free for the community. This build integrates
 * with receiver apps already on the unit (vendor ZLink-type apps, or
 * open-source companions such as Headunit Revived): detect, launch from
 * the Phone page/home buttons, remember the choice, and guide setup
 * with download links when none is installed. Embedding a receiver
 * engine inside Driveline is the next phase, with proper licence
 * notices — no third-party code is copied into this build.
 */
object PhoneLink {
    enum class Kind(val label: String, val keywords: List<String>) {
        CARPLAY("Apple CarPlay", listOf(
            "carplay", "zlink", "autolink", "carlink", "tlink",
            "easyconnection", "phoenix", "car link", "phone link")),
        ANDROID_AUTO("Android Auto", listOf(
            "android auto", "gearhead", "zlink", "autolink", "carlink",
            "tlink", "easyconnection", "phoenix", "car link", "phone link"))
    }

    /** Known companion receiver packages (open-source + vendor). */
    val companionPackages = listOf(
        "com.andrerinas.headunitrevived", // Headunit Revived (AA/CarPlay beta)
        "gb.xxy.hr",                      // Headunit Reloaded lineage
        "com.zjinnova.zlink", "com.zjinnova.zlink5",
        "com.syu.carlink", "com.carlink", "com.tlink",
        "net.easyconn.carman", "com.easyconnection",
        "com.phoenix.carplay", "com.autolink"
    )

    fun installedCompanions(activity: Activity): List<String> =
        companionPackages.filter { pkg ->
            try { activity.packageManager.getPackageInfo(pkg, 0); true }
            catch (_: Throwable) { false }
        }

    /** Setup guide with download links when no receiver is installed. */
    fun showGuide(activity: Activity, kind: Kind) {
        AlertDialog.Builder(activity)
            .setTitle("${kind.label} setup")
            .setMessage(
                "Driveline is free and open source (GPL-3.0). " +
                "${kind.label} runs through a companion receiver app:\n\n" +
                "1. If your unit came with a CarPlay/Android Auto app " +
                "(often called ZLink, T-Link or EasyConnection), tap " +
                "\"Choose app\" and pick it — Driveline remembers it.\n\n" +
                "2. No receiver app? Install the free open-source " +
                "Headunit Revived companion, then come back and choose it.\n\n" +
                "3. Connect your phone by USB (or wireless if the " +
                "receiver supports it) and tap ${kind.label} here.")
            .setPositiveButton("Get Headunit Revived (free)") { _, _ ->
                try { activity.startActivity(Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse(
                        "https://github.com/andre-rinas/HeadunitRevived/releases")))
                } catch (_: Throwable) {
                    Toast.makeText(activity,
                        "Open github.com/andre-rinas/HeadunitRevived/releases",
                        Toast.LENGTH_LONG).show() } }
            .setNeutralButton("Choose app") { _, _ ->
                choose(activity, kind, launchableApps(activity)) }
            .setNegativeButton("Close", null)
            .show()
    }

    fun savedPackage(activity: Activity, kind: Kind): String? =
        if (kind == Kind.CARPLAY) Prefs.carPlayPackage(activity)
        else Prefs.androidAutoPackage(activity)

    fun savePackage(activity: Activity, kind: Kind, pkg: String?) {
        if (kind == Kind.CARPLAY) Prefs.saveCarPlayPackage(activity, pkg)
        else Prefs.saveAndroidAutoPackage(activity, pkg)
    }

    fun launchableApps(activity: Activity): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try { activity.packageManager.queryIntentActivities(intent, 0) }
            catch (_: Throwable) { emptyList() }
            .filter { it.activityInfo.packageName != activity.packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(activity.packageManager).toString().lowercase() }
    }

    fun candidates(activity: Activity, kind: Kind): List<ResolveInfo> =
        launchableApps(activity).filter { app ->
            val hay = (app.loadLabel(activity.packageManager).toString() + " " +
                app.activityInfo.packageName).lowercase()
            kind.keywords.any { hay.contains(it) }
        }

    private fun launchPackage(activity: Activity, pkg: String): Boolean {
        val intent = activity.packageManager.getLaunchIntentForPackage(pkg)
            ?: return false
        return try { activity.startActivity(intent); true }
        catch (_: Exception) { false }
    }

    /** Home-button behaviour: launch saved/detected receiver, else let the
     *  user pick (and remember) the right app. */
    fun open(activity: Activity, kind: Kind) {
        savedPackage(activity, kind)?.let { pkg ->
            if (launchPackage(activity, pkg)) return
            savePackage(activity, kind, null) // app was uninstalled
        }
        installedCompanions(activity).firstOrNull()?.let { pkg ->
            savePackage(activity, kind, pkg)
            if (launchPackage(activity, pkg)) return
        }
        val found = candidates(activity, kind)
        when {
            found.size == 1 -> {
                val pkg = found[0].activityInfo.packageName
                savePackage(activity, kind, pkg)
                if (!launchPackage(activity, pkg)) choose(activity, kind)
            }
            found.size > 1 -> choose(activity, kind, found)
            else -> showGuide(activity, kind)
        }
    }

    /** App picker; selection is remembered for the home button. */
    fun choose(activity: Activity, kind: Kind,
               apps: List<ResolveInfo> = launchableApps(activity)) {
        if (apps.isEmpty()) {
            Toast.makeText(activity, "No apps found on this unit",
                Toast.LENGTH_LONG).show()
            return
        }
        val labels = apps.map {
            it.loadLabel(activity.packageManager).toString()
        }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("Choose your ${kind.label} app")
            .setItems(labels) { _, which ->
                val pkg = apps[which].activityInfo.packageName
                savePackage(activity, kind, pkg)
                Toast.makeText(activity,
                    "${kind.label} button set to ${labels[which]}",
                    Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
