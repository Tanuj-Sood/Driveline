package com.beru.driveline

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ResolveInfo
import android.widget.Toast

/**
 * Phone projection (Apple CarPlay / Android Auto) is provided by the head
 * unit's own receiver app or dongle — a launcher cannot implement those
 * licensed protocols. Driveline detects that receiver app and launches it
 * from prominent home buttons, remembering the user's choice.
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
        val found = candidates(activity, kind)
        when {
            found.size == 1 -> {
                val pkg = found[0].activityInfo.packageName
                savePackage(activity, kind, pkg)
                if (!launchPackage(activity, pkg)) choose(activity, kind)
            }
            found.size > 1 -> choose(activity, kind, found)
            else -> {
                Toast.makeText(activity,
                    "No ${kind.label} receiver app found on this unit. " +
                        "${kind.label} needs the head unit's receiver app/dongle; " +
                        "pick it manually if it is installed under another name.",
                    Toast.LENGTH_LONG).show()
                choose(activity, kind, launchableApps(activity))
            }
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
