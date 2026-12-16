package com.hydro.reedance

import android.util.Log

/**
 * The app's own lines in logcat, all under one tag, [TAG] (`Reedance`), with the part of the app in brackets:
 * `[app]`, `[activity]`, `[page]`, `[model]`, `[entitlement]`, `[cover]`, `[player]`, `[home]`, `[crash]`, `[alive]`.
 * Filter logcat by that tag (and `AndroidRuntime` for the system's own crash lines). No account, phone number, token
 * or content is ever written here.
 */
internal object AppLog {
    const val TAG = "Reedance"
    /** Logcat cuts a line at about 4 KB: longer text (a crash report) goes in parts. */
    private const val CHUNK = 3_500

    fun d(area: String, message: String) { safe { Log.d(TAG, "[$area] $message") } }
    fun i(area: String, message: String) { safe { Log.i(TAG, "[$area] $message") } }
    fun w(area: String, message: String, error: Throwable? = null) { safe { Log.w(TAG, "[$area] $message", error) } }
    fun e(area: String, message: String, error: Throwable? = null) { safe { Log.e(TAG, "[$area] $message", error) } }

    /** [text] in numbered parts of at most [CHUNK] characters, at error level so it shows in any filter. */
    fun long(area: String, title: String, text: String) {
        val parts = text.chunked(CHUNK)
        parts.forEachIndexed { index, part -> safe { Log.e(TAG, "[$area] $title ${index + 1}/${parts.size}\n$part") } }
    }

    // Unit tests run against android.jar stubs, where Log throws: logging never breaks the caller.
    private inline fun safe(block: () -> Unit) { try { block() } catch(_: Throwable) { } }
}
