package com.hydro.reedance.ui

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/**
 * Hand-off between a full-screen pager (main tabs, song sections) and the horizontal scrollers inside it
 * (Explore's Songs/Artists pager, Home banners, the artist strip).
 *
 * Replaces `PagerDefaults.pageNestedScrollConnection`, which in our Compose version (BOM 2025.04, foundation
 * 1.8) has two problems that made the swipe stutter and stick:
 * - **RTL:** while the pager is between pages it takes the finger's deltas with the LTR sign, so in the
 *   Persian (RTL) layout it moved *against* the finger once an inner scroller had reached its edge
 *   (fixed upstream later behind `isReverseLayoutNestedScrollConnectionInPagerFixEnabled`).
 * - **Momentum:** it swallows the inner scroller's fling, so a flick that started on a banner or on Explore
 *   only snapped back to the nearest page.
 *
 * Here deltas are converted to the pager's scroll direction for both layout directions, and a fling that
 * ends while the pager is between pages settles it in the fling's direction (or to the nearest page when slow).
 */
internal class PagerHandoffConnection(
    private val state: PagerState,
    private val rtl: Boolean,
    private val flingThreshold: Float,
) : NestedScrollConnection {
    /** Screen x delta → pager scroll delta (positive = towards the next page). */
    internal fun toScroll(x: Float) = if(rtl) x else -x
    private fun toScreen(scroll: Float) = if(rtl) scroll else -scroll

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val fraction = state.currentPageOffsetFraction
        if(source != NestedScrollSource.UserInput || abs(fraction) <= 1e-6f || available.x == 0f) return Offset.Zero
        val info = state.layoutInfo
        val space = (info.pageSize + info.pageSpacing).toFloat()
        if(space <= 0f) return Offset.Zero
        // Between pages the pager moves first, but only until it reaches the current or the neighbouring page.
        val coerced = pagerHandoffDelta(fraction, space, toScroll(available.x))
        val consumed = state.dispatchRawDelta(coerced)
        return Offset(toScreen(consumed), 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // An inner fling that hits its edge stops there; it never drags the pager along.
        if(source == NestedScrollSource.SideEffect && available.x != 0f) throw CancellationException("Scroll cancelled")
        // A finger that pushes an inner scroller past its edge moves the pager; programmatic inner scrolls
        // (banner auto-advance) never do.
        return if(source == NestedScrollSource.UserInput) Offset.Zero else Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val fraction = state.currentPageOffsetFraction
        // Vertical list flings (or a fling during a tab-bar slide) leave the pager alone.
        if(abs(fraction) <= 1e-3f || abs(available.y) > abs(available.x)) return Velocity.Zero
        val target = pagerHandoffTarget(state.currentPage, fraction, toScroll(available.x), flingThreshold, state.pageCount)
        state.animateScrollToPage(target)
        return Velocity(available.x, 0f)
    }

    // Like the default: the pager's own fling never continues into an outer scroller.
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = Velocity(available.x, 0f)
}

/**
 * The part of [scrollDelta] the pager takes while it sits at [fraction] of a page of [space] px: it may go back
 * to its current page or on to the neighbouring one, not further.
 */
internal fun pagerHandoffDelta(fraction: Float, space: Float, scrollDelta: Float): Float {
    val offset = fraction * space
    return if(fraction > 0f) scrollDelta.coerceIn(-offset, space - offset) else scrollDelta.coerceIn(-space - offset, -offset)
}

/** Page to settle on: a fast fling goes in its direction, a slow release to the nearest page. */
internal fun pagerHandoffTarget(currentPage: Int, fraction: Float, scrollVelocity: Float, threshold: Float, pageCount: Int): Int {
    val target = when {
        scrollVelocity > threshold -> if(fraction > 0f) currentPage + 1 else currentPage
        scrollVelocity < -threshold -> if(fraction < 0f) currentPage - 1 else currentPage
        else -> currentPage // currentPage is already the nearest one (|fraction| ≤ 0.5)
    }
    return target.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
}

@Composable internal fun rememberPagerHandoff(state: PagerState): NestedScrollConnection {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The same speed Compose uses to decide that a release is a fling to the next page.
    val threshold = with(LocalDensity.current) { 400.dp.toPx() }
    return remember(state, rtl, threshold) { PagerHandoffConnection(state, rtl, threshold) }
}
