package com.hydro.reedance.ui

/**
 * Auto-scroll keeps the playing line resting at this fraction of the visible lyric list (from the
 * top), so every new line moves the list by one gentle step instead of a jump at the bottom edge.
 */
internal const val LyricAnchorFraction = .32f

/**
 * Pixels to scroll so the playing line (top at [itemOffset]) rests on the anchor, or null when no
 * move is needed. A line still above the anchor near the start of the song is left where it is:
 * the list never pulls backwards just to centre the opening lines.
 */
internal fun lyricScrollDelta(itemOffset: Int, viewportStart: Int, viewportEnd: Int): Float? {
    val anchor = viewportStart + (viewportEnd - viewportStart) * LyricAnchorFraction
    val delta = itemOffset - anchor
    if(kotlin.math.abs(delta) < 1f) return null
    if(delta < 0f && itemOffset >= viewportStart) return null
    return delta
}

/** Step length follows the music: about half of the line's sung time, between 320 and 750 ms. */
internal fun lyricScrollDurationMs(lineDurationMs: Long?): Int =
    if(lineDurationMs == null || lineDurationMs <= 0) 450 else (lineDurationMs * .45f).toInt().coerceIn(320, 750)
