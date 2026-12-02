package com.hydro.reedance

import com.hydro.reedance.ui.lyricScrollDelta
import com.hydro.reedance.ui.lyricScrollDurationMs
import org.junit.Assert.*
import org.junit.Test

class LyricAutoScrollTest {
    // A 1000 px list: the playing line rests at 320 px from the top.
    @Test fun eachNewLineMovesTheListOneStepToTheAnchor() {
        assertEquals(180f, lyricScrollDelta(500, 0, 1000)!!, .01f)  // next line just below: one gentle step
        assertEquals(580f, lyricScrollDelta(900, 0, 1000)!!, .01f)  // near the bottom: still lands on the anchor, not the top
        assertNull(lyricScrollDelta(320, 0, 1000))                  // already resting
    }

    @Test fun openingLinesAreNotPulledBackButLinesAboveTheViewAreBroughtDown() {
        assertNull(lyricScrollDelta(120, 0, 1000))
        assertEquals(-470f, lyricScrollDelta(-150, 0, 1000)!!, .01f)
    }

    @Test fun stepLengthFollowsTheLine() {
        assertEquals(450, lyricScrollDurationMs(null))
        assertEquals(320, lyricScrollDurationMs(400))
        assertEquals(675, lyricScrollDurationMs(1500))
        assertEquals(750, lyricScrollDurationMs(6000))
    }
}
