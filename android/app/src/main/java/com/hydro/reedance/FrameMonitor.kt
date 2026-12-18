package com.hydro.reedance

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics

/**
 * Test builds only: how smoothly each page draws, in logcat (`[frames]`), to find where the app stutters instead of
 * guessing. Every frame the system reports is counted per page; a frame that misses its deadline is slow, and one over
 * [FreezeMs] is logged at once with where its time went:
 * - `input`: taps and touch handling;
 * - `compose`: recomposition and animations (Compose runs in the frame's animation step);
 * - `layout`: measure and layout;
 * - `draw`: recording the drawing;
 * - `gpu`: syncing, issuing and swapping on the render thread.
 *
 * Leaving a page (or [SummaryMs] on one page) writes its summary: frames, slow ones, the share and the worst.
 * The listener runs on its own thread, so measuring never costs the UI thread a frame.
 */
internal object FrameMonitor {
    private const val FreezeMs = 120L
    private const val SummaryMs = 10_000L
    /** The page on screen (App.kt sets it with every navigation). */
    @Volatile var page: String = "start"

    private var counted = ""
    private var frames = 0
    private var slow = 0
    private var worst = 0L
    private var worstParts = ""
    private var since = 0L

    fun attach(activity: Activity) {
        if(!BuildConfig.DEMO_BUILD) return
        try {
            val thread = HandlerThread("reedance-frames").apply { start() }
            @Suppress("DEPRECATION")
            val refresh = activity.windowManager.defaultDisplay.refreshRate.takeIf { it >= 30f } ?: 60f
            val periodNs = (1_000_000_000L / refresh).toLong()
            AppLog.i("frames", "measuring (${refresh.toInt()} Hz, debuggable=${debuggable(activity)})")
            activity.window.addOnFrameMetricsAvailableListener({ _, metrics, _ -> frame(metrics, periodNs) }, Handler(thread.looper))
        } catch(error: Exception) { AppLog.w("frames", "not measuring: ${error.javaClass.simpleName}") }
    }

    fun debuggable(activity: Activity) =
        activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun frame(metrics: FrameMetrics, periodNs: Long) {
        if(metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val now = android.os.SystemClock.elapsedRealtime()
        val current = page
        if(current != counted || now - since >= SummaryMs) { summary(); counted = current; since = now }
        val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val deadlineNs = if(Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 } ?: periodNs else periodNs
        val total = totalNs / 1_000_000
        frames++
        if(totalNs > deadlineNs) slow++
        if(total >= worst) { worst = total; worstParts = parts(metrics) }
        if(total >= FreezeMs) AppLog.w("frames", "$current: one frame took $total ms (${parts(metrics)})")
    }

    private fun parts(metrics: FrameMetrics): String {
        fun ms(id: Int) = metrics.getMetric(id) / 1_000_000
        val gpu = ms(FrameMetrics.SYNC_DURATION) + ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION)
        return "input ${ms(FrameMetrics.INPUT_HANDLING_DURATION)}, compose ${ms(FrameMetrics.ANIMATION_DURATION)}, " +
            "layout ${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)}, draw ${ms(FrameMetrics.DRAW_DURATION)}, gpu $gpu"
    }

    private fun summary() {
        if(frames > 0) {
            val share = slow * 1000 / frames / 10.0
            AppLog.i("frames", "$counted: $frames frames, $slow slow ($share%), worst $worst ms ($worstParts)")
        }
        frames = 0; slow = 0; worst = 0; worstParts = ""
    }
}
