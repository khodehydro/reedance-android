package com.hydro.reedance.ui

import androidx.compose.ui.unit.LayoutDirection

/**
 * The bottom-bar tabs, in pager order (App.kt: one HorizontalPager that follows the finger), the same order as the bar
 * (FloatingNavigation.kt): Explore and ReeView on one side, Home in the middle, Learn and then Account on the other.
 */
internal val mainTabRoutes = listOf("explore", ReeViewRoute, "home", StudyHubRoute, AccountRoute)

internal fun mainTabAfterSwipe(page: String, dragLeft: Boolean, direction: LayoutDirection): String? {
    val index = mainTabRoutes.indexOf(page)
    if(index < 0) return null
    val next = dragLeft == (direction == LayoutDirection.Ltr)
    return mainTabRoutes.getOrNull(index + if(next) 1 else -1)
}

/**
 * An Explore swipe either stops on its other segment or exits at the appropriate edge. Explore is the first tab: its
 * only neighbour is ReeView, which meets its Artists segment.
 */
internal fun explorePageForMainSwipe(from: String, to: String, currentExplorePage: Int): Int? = when {
    from == "explore" && to == ReeViewRoute && currentExplorePage == 0 -> 1
    from == ReeViewRoute && to == "explore" -> 1
    else -> null
}
