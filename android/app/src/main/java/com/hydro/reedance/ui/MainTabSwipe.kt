package com.hydro.reedance.ui

import androidx.compose.ui.unit.LayoutDirection

/**
 * The bottom-bar tabs, in pager order (App.kt: one HorizontalPager that follows the finger), the same order as the bar
 * (FloatingNavigation.kt): Player and Explore on one side, Home in the middle, Learn and then Account on the other.
 *
 * Explore — until now a page of its own behind Home's «همه ›» (artists, songs) — takes the slot beside Home. ReeView's
 * tab is hidden while the films are not offered yet (ReeViewVisibility.kt); the same switch in FloatingNavigation.kt
 * gives it this slot back and Explore returns to its own page.
 */
internal val mainTabRoutes = listOf(PlayerRoute, if(ReeViewVisible) ReeViewRoute else "explore", "home", StudyHubRoute, AccountRoute)

internal fun mainTabAfterSwipe(page: String, dragLeft: Boolean, direction: LayoutDirection): String? {
    val index = mainTabRoutes.indexOf(page)
    if(index < 0) return null
    val next = dragLeft == (direction == LayoutDirection.Ltr)
    return mainTabRoutes.getOrNull(index + if(next) 1 else -1)
}
