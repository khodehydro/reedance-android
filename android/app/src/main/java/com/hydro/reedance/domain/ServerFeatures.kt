package com.hydro.reedance.domain

/**
 * The app ships **without a server** for the first releases (the project's decision, 2026-12): content, covers and
 * pack links are hard-coded in the APK and every release adds the new songs; there is no backend to pay for yet.
 *
 * Everything that needs that backend — signing in with a phone number (SMS), the account row and its sign-out,
 * invitation codes and their reward, comments and likes, and buying a Premium subscription — stays in the code but
 * is **hidden**: no screen offers it, and the app opens straight after the welcome instead of asking for an account.
 * Nothing was deleted, so turning the server on later is [Online] plus the real repositories behind
 * `account/AccountRepository` and `comments/CommentRepository`; the hidden entry points come back with it.
 *
 * What is *not* behind these flags: downloading a song or a ReeView film (its link is in the app's catalog assets),
 * covers (an URL in the same assets), and every lesson feature — they either need no server or ask only the
 * hard-coded host for a file.
 */
internal object ServerFeatures {
    /** The whole backend. False while the app is offline-first; true brings every feature below back. */
    const val Online = false

    /** Sign-in (phone + SMS), the account card with its number and sign-out, and the session they create. */
    val Account: Boolean get() = Online

    /** Comments, likes and the display name that goes with them (song and film discussions). */
    val Comments: Boolean get() = Online

    /** Invitation codes, the friends invited and the Premium days they earn. */
    val Invites: Boolean get() = Online

    /** Paying for Premium. The sheet stays (a locked song still explains itself); only the purchase is off. */
    val PremiumPurchase: Boolean get() = Online
}
