package com.hydro.reedance

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The last crash of the app, kept on the phone so it can be sent from the app on the next launch (no adb or logcat
 * needed). [install] wraps the process's uncaught-exception handler: the report is written synchronously, then the
 * system's own handler runs as before (the app still closes; nothing is swallowed). Only the trace, the thread, the
 * app version and the phone model go in the report: no account, phone number or content.
 */
internal object CrashLog {
    private const val FILE = "last_crash.txt"
    /** A trace is a few KB; a runaway cause chain is cut here. */
    internal const val MAX_CHARS = 48_000

    @Volatile private var installed = false

    fun install(context: Context) {
        if(installed) return
        installed = true
        val dir = context.applicationContext.noBackupFilesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            AppLog.e("crash", "FATAL in thread ${thread.name}: the app closes", error)
            try { write(dir, report(thread.name, error, System.currentTimeMillis())) } catch(_: Throwable) { }
            if(previous != null) previous.uncaughtException(thread, error)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
    }

    /** A failure caught in the background (it did not close the app): kept the same way, so it can be sent too. */
    fun recordCaught(context: Context, where: String, error: Throwable) {
        AppLog.w("crash", "caught in $where (the app stays open)", error)
        // A real crash waiting to be sent is never replaced by a caught one.
        if(pending(context) != null) return
        try { write(context.applicationContext.noBackupFilesDir, report("$where (caught)", error, System.currentTimeMillis())) }
        catch(_: Throwable) { }
    }

    /** The kept report, or null when the app has not crashed since the last one was dismissed. */
    fun pending(context: Context): String? = try {
        File(context.applicationContext.noBackupFilesDir, FILE).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    } catch(_: Exception) { null }

    fun clear(context: Context) {
        try { File(context.applicationContext.noBackupFilesDir, FILE).delete() } catch(_: Exception) { }
    }

    private fun write(dir: File, text: String) {
        dir.mkdirs()
        val temp = File(dir, "$FILE.tmp")
        temp.writeText(text)
        if(!temp.renameTo(File(dir, FILE))) File(dir, FILE).writeText(text)
    }

    /** Plain text, English, LTR: what the developer needs to find the line that failed. */
    internal fun report(thread: String, error: Throwable, nowMs: Long,
        app: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}",
        device: String = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(nowMs))
        val trace = trace(error)
        val text = "Reedance crash report\nTime: $time\nApp: $app\nDevice: $device\nThread: $thread\n\n$trace"
        return if(text.length <= MAX_CHARS) text else text.take(MAX_CHARS) + "\n… (cut)"
    }

    /**
     * The trace in Java's own layout, built without recursion: `printStackTrace` recurses once per cause and overflows
     * the stack on a very long cause chain (a crash report must never crash). Bounded causes, frames and suppressed.
     */
    private fun trace(error: Throwable): String = buildString {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = error
        var depth = 0
        while(current != null && depth < MAX_CAUSES && seen.add(current)) {
            if(depth > 0) append("Caused by: ")
            append(current.toString()).append('\n')
            frames(current, MAX_FRAMES, "\tat ")
            current.suppressed.take(MAX_SUPPRESSED).forEach { suppressed ->
                append("\tSuppressed: ").append(suppressed.toString()).append('\n')
                frames(suppressed, MAX_SUPPRESSED_FRAMES, "\t\tat ")
            }
            current = current.cause
            depth++
        }
        if(current != null) append("… more causes\n")
    }

    private fun StringBuilder.frames(error: Throwable, max: Int, prefix: String) {
        val stack = error.stackTrace
        stack.take(max).forEach { append(prefix).append(it).append('\n') }
        if(stack.size > max) append(prefix.replace("at ", "")).append("... ").append(stack.size - max).append(" more\n")
    }

    private const val MAX_CAUSES = 24
    private const val MAX_FRAMES = 80
    private const val MAX_SUPPRESSED = 4
    private const val MAX_SUPPRESSED_FRAMES = 12
}
