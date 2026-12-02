package com.hydro.reedance

import com.hydro.reedance.domain.LyricClock
import org.junit.Assert.*
import org.junit.Test

class LyricClockTest {
    private val boundaries = LyricClock.boundaries(listOf(3000L, 1000L, 3000L, 5200L, -1L))

    @Test fun boundariesAreSortedDistinctAndNonNegative() {
        assertArrayEquals(longArrayOf(1000, 3000, 5200), boundaries)
    }

    @Test fun nextBoundaryIsStrictlyAfterTheClock() {
        assertEquals(1000L, LyricClock.nextBoundary(boundaries, 0))
        assertEquals(3000L, LyricClock.nextBoundary(boundaries, 1000))
        assertEquals(3000L, LyricClock.nextBoundary(boundaries, 2999))
        assertNull(LyricClock.nextBoundary(boundaries, 5200))
        assertNull(LyricClock.nextBoundary(LongArray(0), 10))
    }

    @Test fun sleepsExactlyUntilTheNextLineWithinLimits() {
        assertEquals(120L, LyricClock.waitMs(boundaries, 2880))          // wakes right at 3000
        assertEquals(LyricClock.MaxWaitMs, LyricClock.waitMs(boundaries, 1200)) // re-reads the clock regularly
        assertEquals(LyricClock.MinWaitMs, LyricClock.waitMs(boundaries, 2998)) // never spins
        assertEquals(LyricClock.MaxWaitMs, LyricClock.waitMs(boundaries, 9000)) // after the last line
    }
}
