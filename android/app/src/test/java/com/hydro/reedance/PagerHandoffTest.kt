package com.hydro.reedance

import com.hydro.reedance.ui.pagerHandoffDelta
import com.hydro.reedance.ui.pagerHandoffTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class PagerHandoffTest {
    @Test fun betweenPagesThePagerMovesOnlyToItsNeighbours() {
        assertEquals(500f, pagerHandoffDelta(0.3f, 1000f, 500f), 0.01f)
        assertEquals(700f, pagerHandoffDelta(0.3f, 1000f, 900f), 0.01f)
        assertEquals(-300f, pagerHandoffDelta(0.3f, 1000f, -900f), 0.01f)
        assertEquals(300f, pagerHandoffDelta(-0.3f, 1000f, 900f), 0.01f)
        assertEquals(-700f, pagerHandoffDelta(-0.3f, 1000f, -900f), 0.01f)
    }

    @Test fun aFlingSettlesInItsDirectionAndASlowReleaseOnTheNearestPage() {
        assertEquals(2, pagerHandoffTarget(1, 0.2f, 2000f, 1000f, 3))
        assertEquals(1, pagerHandoffTarget(1, -0.2f, 2000f, 1000f, 3))
        assertEquals(0, pagerHandoffTarget(1, -0.2f, -2000f, 1000f, 3))
        assertEquals(1, pagerHandoffTarget(1, 0.4f, 10f, 1000f, 3))
        assertEquals(2, pagerHandoffTarget(2, 0.2f, 2000f, 1000f, 3))
        assertEquals(0, pagerHandoffTarget(0, -0.2f, -2000f, 1000f, 3))
    }
}
