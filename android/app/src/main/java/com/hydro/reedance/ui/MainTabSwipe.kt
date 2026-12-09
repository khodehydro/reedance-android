package com.hydro.reedance.ui

import androidx.compose.ui.unit.LayoutDirection

/** The bottom-bar tabs, in pager order (App.kt: one HorizontalPager that follows the finger). */
internal val mainTabRoutes = listOf("home", "explore", StudyHubRoute)

internal fun mainTabAfterSwipe(page: String, dragLeft: Boolean, direction: LayoutDirection): String? {
    val index = mainTabRoutes.indexOf(page)
    if(index < 0) return null
    val next = dragLeft == (direction == LayoutDirection.Ltr)
    return mainTabRoutes.getOrNull(index + if(next) 1 else -1)
}

/** An Explore swipe either stops on its other segment or exits at the appropriate edge. */
internal fun explorePageForMainSwipe(from: String, to: String, currentExplorePage: Int): Int? = when {
    from == "explore" && to == StudyHubRoute && currentExplorePage == 0 -> 1
    from == "explore" && to == "home" && currentExplorePage == 1 -> 0
    from == "home" && to == "explore" -> 0
    from == StudyHubRoute && to == "explore" -> 1
    else -> null
}
