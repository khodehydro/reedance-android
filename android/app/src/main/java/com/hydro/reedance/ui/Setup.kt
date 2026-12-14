package com.hydro.reedance.ui

import androidx.compose.runtime.Composable

/**
 * Setup before the app, which is not entered without an account: the splash's logo rises into the header and the
 * mobile number (required) with an optional invite code appears under it, then the SMS code ([AccountSignIn]).
 * [showWelcome] (first launch) plays the rise; after signing out everything is in place at once. [onFinished] runs
 * after the account's short welcome; the app opens then.
 */
@Composable internal fun Setup(showWelcome: Boolean, onFinished: () -> Unit) {
    AccountSignIn(onSignedIn = onFinished, intro = showWelcome)
}
