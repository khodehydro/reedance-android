package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.s
import java.time.Instant

/** Newest publication first; legacy undated entries retain server/feed order. */
fun latestSongs(songs: List<JsonObject>): List<JsonObject> = songs.sortedByDescending {
    runCatching { Instant.parse(it.s("publishedAt")).toEpochMilli() }.getOrDefault(Long.MIN_VALUE)
}.take(40)

/** Audio availability is deliberately independent of the educational preview. */
data class LessonAccess(val premium: Boolean, val subscribed: Boolean = false) {
    /** A Premium pack without the subscription. */
    val locked: Boolean get() = premium && !subscribed
    val allowsBackgroundPlayback: Boolean get() = subscribed

    fun canBookmarkContent(): Boolean = !premium || subscribed
    fun canAddBookmark(sectionCount: Int): Boolean = subscribed || sectionCount < FREE_BOOKMARKS_PER_SECTION

    /**
     * PREMIUM_ACCESS_ANDROID_FA.md §9.1 (A-7): an installed Premium pack without the subscription opens nothing — no
     * free words, lines, voice box or scene. [section] stays for the call sites.
     */
    @Suppress("UNUSED_PARAMETER")
    fun limit(section: String): Int = if(locked) 0 else Int.MAX_VALUE

    companion object {
        const val FREE_BOOKMARKS_PER_SECTION = 30
    }
}
