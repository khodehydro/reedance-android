package com.hydro.reedance.ui

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Setup before the app, which is not entered without an account: the splash's logo rises into the header and the
 * mobile number (required) with an optional invite code appears under it, then the SMS code ([AccountSignIn]).
 * [showWelcome] (first launch) plays the rise; after signing out everything is in place at once. [onFinished] runs
 * after the account's short welcome; the app opens then.
 *
 * Always light (a white sheet under the blue band), whatever the app's theme: white status-bar icons on the blue,
 * dark navigation-bar icons on the white; the app's own bars come back when Setup closes.
 */
@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit) {
    val view = LocalView.current
    if(!view.isInEditMode) DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val status = bars?.isAppearanceLightStatusBars
        val navigation = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = true
        onDispose {
            status?.let { bars.isAppearanceLightStatusBars = it }
            navigation?.let { bars.isAppearanceLightNavigationBars = it }
        }
    }
    MaterialTheme(colorScheme = GroupedLightColors) {
        AccountSignIn(onSignedIn = onFinished, intro = showWelcome)
    }
}
