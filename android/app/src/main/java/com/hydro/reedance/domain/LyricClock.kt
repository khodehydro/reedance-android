package com.hydro.reedance.domain

/**
 * Timing for lyric highlighting. Instead of sampling the player on a fixed interval (which made
 * a line light up up to half a second late), the follower sleeps exactly until the next lyric
 * boundary, then reads the media clock again.
 */
object LyricClock {
    /**
     * Lines switch this much ahead of the audio clock: it covers the frame or two needed to
     * recompose and draw, so the highlight lands on the sung word instead of after it.
     */
    const val LeadMs = 90L
    /** Re-read the clock at least this often, so seeks/stalls are corrected quickly. */
    const val MaxWaitMs = 250L
    /** Roughly half a 60 Hz frame; never spin. */
    const val MinWaitMs = 8L

    /** Sorted, distinct boundaries (line starts, and ends where a gap shows nothing). */
    fun boundaries(times: Iterable<Long>): LongArray = times.filter { it >= 0 }.distinct().sorted().toLongArray()

    /** First boundary strictly after [positionMs], or null after the last one. */
    fun nextBoundary(boundaries: LongArray, positionMs: Long): Long? {
        var low = 0
        var high = boundaries.size
        while(low < high) {
            val mid = (low + high) ushr 1
            if(boundaries[mid] <= positionMs) low = mid + 1 else high = mid
        }
        return boundaries.getOrNull(low)
    }

    /** How long to sleep before the displayed line can change, for a clock reading of [positionMs]. */
    fun waitMs(boundaries: LongArray, positionMs: Long): Long {
        val next = nextBoundary(boundaries, positionMs) ?: return MaxWaitMs
        return (next - positionMs).coerceIn(MinWaitMs, MaxWaitMs)
    }
}
