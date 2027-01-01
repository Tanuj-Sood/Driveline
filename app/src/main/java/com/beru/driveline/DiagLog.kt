package com.beru.driveline

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small ring-buffer log for diagnosis reports: Bluetooth, updates, errors.
 *  No location, no contacts, no message contents — ever. Persisted to app
 *  storage (capped) so a report sent after a restart still has context. */
object DiagLog {
    private const val MAX = 200
    private val lines = ArrayDeque<String>()
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        try {
            val f = file() ?: return
            if (f.exists()) f.readLines().takeLast(MAX).forEach { lines.addLast(it) }
        } catch (_: Throwable) { }
    }

    private fun file(): File? = try {
        appContext?.let { File(it.filesDir, "diag-log.txt") }
    } catch (_: Throwable) { null }

    @Synchronized
    fun log(tag: String, message: String) {
        try {
            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val line = "$ts [$tag] ${message.replace("\n", " ").take(300)}"
            lines.addLast(line)
            while (lines.size > MAX) lines.removeFirst()
            file()?.let { f ->
                f.appendText(line + "\n")
                if (f.length() > 64 * 1024) f.writeText(lines.joinToString("\n") + "\n")
            }
        } catch (_: Throwable) { }
    }

    @Synchronized
    fun dump(): String =
        if (lines.isEmpty()) "(no log lines yet)" else lines.joinToString("\n")
}
