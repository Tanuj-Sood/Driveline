package com.beru.driveline

import android.content.Context
import android.content.Intent
import android.net.Uri

/** One-tap diagnosis to the developer — no account or token in the app.
 *  Primary: open GitHub's new-issue page prefilled with the report; the
 *  tester just taps Submit in the browser (sign-in there is theirs).
 *  Manual fallback: save the report as a text file, the method testers
 *  already know. Copy/share stay as secondary routes.
 *  Report contains unit/BT/update facts + recent in-app log only —
 *  no location, no contacts. */
object Diagnosis {
    private const val NEW_ISSUE =
        "https://github.com/Tanuj-Sood/Driveline/issues/new"
    // Browsers/servers reject very long URLs; keep the prefilled body
    // safely under common limits and point at the saved file for the rest.
    private const val MAX_BODY_CHARS = 5500

    fun report(context: Context): String = BluetoothMusic.carReport(context)

    fun issueUrl(context: Context): String {
        val full = report(context)
        val body = if (full.length <= MAX_BODY_CHARS) full else
            full.take(MAX_BODY_CHARS) +
                "\n\n[truncated — full report saved via " +
                "'Save report file (manual fallback)' in Settings; " +
                "please attach that file]"
        val title = "Car report: ${android.os.Build.MODEL} " +
            "Driveline ${UpdateCheck.current(context)}"
        return NEW_ISSUE + "?title=" + Uri.encode(title) +
            "&body=" + Uri.encode("```\n$body\n```")
    }

    /** (1) Send to developer on GitHub — prefilled issue, one tap to submit. */
    fun sendToGitHub(context: Context): Boolean = try {
        DiagLog.log("diag", "opening prefilled GitHub issue")
        context.startActivity(Intent(Intent.ACTION_VIEW,
            Uri.parse(issueUrl(context)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Throwable) {
        DiagLog.log("diag", "GitHub issue open failed: $e")
        false
    }

    /** (2) Manual fallback: save report text file; returns its path. */
    fun saveFile(context: Context): String? = BluetoothMusic.saveCarReport(context)

    fun copy(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(
            "Driveline diagnosis", report(context)))
        true
    } catch (_: Throwable) { false }

    fun share(context: Context): Boolean = try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Driveline diagnosis")
            putExtra(Intent.EXTRA_TEXT, report(context))
        }
        context.startActivity(Intent.createChooser(send, "Send diagnosis")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Throwable) { false }
}
