package com.hydro.reedance

import com.google.gson.JsonObject
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.latestSongs
import org.junit.Assert.*
import org.junit.Test

class ContentAccessTest {
    @Test fun aLockedPremiumPackOpensNothing() {
        // PREMIUM_ACCESS_ANDROID_FA.md §9.1: no free part of an installed Premium pack without the subscription.
        val access = LessonAccess(premium = true)
        listOf("vocabulary", "lyrics", "voices", "grammar", "idioms", "sentences", "reeview").forEach { assertEquals(it, 0, access.limit(it)) }
    }
    @Test fun reeViewPaidFilmHasNoFreeSceneWithoutTheSubscription() {
        assertEquals(0, LessonAccess(true, false).limit("reeview"))
        assertEquals(Int.MAX_VALUE, LessonAccess(true, true).limit("reeview"))
        assertEquals(Int.MAX_VALUE, LessonAccess(false).limit("reeview"))
    }
    @Test fun freeAndSubscribedLessonsHaveNoPreviewCap() {
        assertFalse(LessonAccess(false).locked)
        assertFalse(LessonAccess(true, subscribed = true).locked)
        assertEquals(Int.MAX_VALUE, LessonAccess(false).limit("lyrics"))
        assertEquals(Int.MAX_VALUE, LessonAccess(true, true).limit("vocabulary"))
    }
    @Test fun freeBookmarkAndBackgroundLimitsLiftOnlyForPremium() {
        val free = LessonAccess(premium = false)
        val paidTrackOnFreePlan = LessonAccess(premium = true)
        val subscribed = LessonAccess(premium = true, subscribed = true)
        assertTrue(free.canBookmarkContent())
        assertFalse(paidTrackOnFreePlan.canBookmarkContent())
        assertTrue(subscribed.canBookmarkContent())
        assertTrue(free.canAddBookmark(29))
        assertFalse(free.canAddBookmark(30))
        assertTrue(subscribed.canAddBookmark(500))
        assertFalse(free.allowsBackgroundPlayback)
        assertTrue(subscribed.allowsBackgroundPlayback)
    }
    @Test fun homeCapsAtFortyNewestPublications() {
        val songs = (1..45).map { day -> JsonObject().apply {
            addProperty("id", "$day")
            addProperty("publishedAt", java.time.Instant.ofEpochSecond(day.toLong()).toString())
        } }
        val result = latestSongs(songs)
        assertEquals(40, result.size)
        assertEquals("45", result.first().get("id").asString)
        assertEquals("6", result.last().get("id").asString)
    }
    @Test fun missingDatesPreserveFeedOrderWithoutInventingChronology() {
        val songs = listOf("first", "second").map { JsonObject().apply { addProperty("id", it) } }
        assertEquals(songs, latestSongs(songs))
    }
}
