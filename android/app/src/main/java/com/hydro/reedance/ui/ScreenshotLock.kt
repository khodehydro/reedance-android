package com.hydro.reedance.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.hydro.reedance.BuildConfig

/**
 * Screenshots and screen recording are blocked only on the song playback page, and only in the release build
 * (debug / fastDemo builds can capture everything, for testing and store screenshots).
 */
internal val ScreenshotLockEnabled: Boolean = !BuildConfig.DEMO_BUILD

/** The floating lyrics window (playback content shown over other apps) follows the same release rule. */
internal val SecureOverlayFlag: Int = if(ScreenshotLockEnabled) WindowManager.LayoutParams.FLAG_SECURE else 0

private tailrec fun Context.activity(): Activity? = when(this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Sets FLAG_SECURE on the activity window while [secure] is true and clears it again afterwards. Bottom sheets and
 * dialogs opened meanwhile inherit it (their SecureFlagPolicy is Inherit).
 */
@Composable internal fun SecureWindow(secure: Boolean) {
    val activity = LocalContext.current.activity()
    DisposableEffect(activity, secure) {
        val window = activity?.window
        if(secure) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if(secure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
