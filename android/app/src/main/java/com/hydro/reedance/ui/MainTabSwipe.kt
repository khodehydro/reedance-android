package com.hydro.reedance.ui

import androidx.compose.ui.unit.LayoutDirection

/**
 * The bottom-bar tabs, in pager order (App.kt: one HorizontalPager that follows the finger), the same order as the bar
 * (FloatingNavigation.kt): Player and ReeView on one side, Home in the middle, Learn and then Account on the other.
 * Explore is no longer a tab: it is a page of its own, opened from Home's «همه ›» (artists, songs) and artist cards.
 */
internal val mainTabRoutes = listOf(PlayerRoute, ReeViewRoute, "home", StudyHubRoute, AccountRoute)

internal fun mainTabAfterSwipe(page: String, dragLeft: Boolean, direction: LayoutDirection): String? {
    val index = mainTabRoutes.indexOf(page)
    if(index < 0) return null
    val next = dragLeft == (direction == LayoutDirection.Ltr)
    return mainTabRoutes.getOrNull(index + if(next) 1 else -1)
}
