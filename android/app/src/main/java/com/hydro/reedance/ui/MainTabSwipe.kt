package com.hydro.reedance.ui

import androidx.compose.ui.unit.LayoutDirection

/**
 * The bottom-bar tabs, in pager order (App.kt: one HorizontalPager that follows the finger). ReeView sits between
 * Explore and Learn; the account tab comes after Learn.
 */
internal val mainTabRoutes = listOf("home", "explore", ReeViewRoute, StudyHubRoute, AccountRoute)

internal fun mainTabAfterSwipe(page: String, dragLeft: Boolean, direction: LayoutDirection): String? {
    val index = mainTabRoutes.indexOf(page)
    if(index < 0) return null
    val next = dragLeft == (direction == LayoutDirection.Ltr)
    return mainTabRoutes.getOrNull(index + if(next) 1 else -1)
}

/** An Explore swipe either stops on its other segment or exits at the appropriate edge. */
internal fun explorePageForMainSwipe(from: String, to: String, currentExplorePage: Int): Int? = when {
    from == "explore" && to == ReeViewRoute && currentExplorePage == 0 -> 1
    from == "explore" && to == "home" && currentExplorePage == 1 -> 0
    from == "home" && to == "explore" -> 0
    from == ReeViewRoute && to == "explore" -> 1
    else -> null
}
