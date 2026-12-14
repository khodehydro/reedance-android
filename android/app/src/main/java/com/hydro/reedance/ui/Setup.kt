package com.hydro.reedance.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * Setup before the app, which is not entered without an account: the setup mascot appears on the plain blue, rises
 * onto the sheet, and the mobile number (required) with an optional invite code appears under it, then the SMS code
 * ([AccountSignIn]). [showWelcome] (first launch) plays the rise; after signing out everything is in place at once.
 * [onFinished] runs after the account's short welcome; the app opens then.
 *
 * Always light (a white sheet under the blue band), whatever the app's theme. The system bars' icons (white on the
 * blue, dark navigation icons on the sheet) are set by ReedanceApp with the rest of the bars.
 */
@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit) {
    MaterialTheme(colorScheme = GroupedLightColors) {
        AccountSignIn(onSignedIn = onFinished, intro = showWelcome)
    }
}
