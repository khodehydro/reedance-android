package com.hydro.reedance

import com.hydro.reedance.data.ReviewCard
import com.hydro.reedance.widget.WidgetSong
import com.hydro.reedance.widget.WidgetWord
import com.hydro.reedance.widget.buildReviewWidgetDeck
import com.hydro.reedance.widget.nextReviewLabel
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReviewWidgetDeckTest {
    private val order = listOf("en", "tr", "es", "ko", "de", "fr", "ru")
    private val now = 1_000_000_000L
    private fun word(lemma: String) = WidgetWord(lemma, "/$lemma/", "معنی $lemma")
    private val songs = mapOf(
        "en-song" to WidgetSong("en", mapOf("love" to word("love"), "night" to word("night"), "rain" to word("rain"))),
        "tr-song" to WidgetSong("tr", mapOf("gul" to word("gül"))),
    )

    @Test fun boxesCountEveryCardOfTheShownLanguageAndTheMostOverdueCardComesFirst() {
        val cards = listOf(
            ReviewCard("love", stage = 2, dueAt = now - 10, songId = "en-song"),
            ReviewCard("night", stage = 1, dueAt = now - 500, songId = "en-song"),
            ReviewCard("rain", stage = 5, dueAt = now + 86_400_000, songId = "en-song"),
            ReviewCard("gul", stage = 3, dueAt = now - 900, songId = "tr-song"),
        )
        val deck = buildReviewWidgetDeck(cards, songs, preferred = null, appLanguage = "en", now = now, languageOrder = order)
        assertEquals(listOf("en", "tr"), deck.languages)
        assertEquals("en", deck.language)
        assertEquals(listOf(1, 1, 0, 0, 1), deck.boxes)
        assertEquals(2, deck.dueCount)
        assertEquals("night", deck.current?.lexemeId)
        assertEquals(1, deck.current?.stage)
        assertNull(deck.nextDueAt)
        assertEquals(now + 86_400_000, deck.wakeAt)
    }

    @Test fun aWordSharedBySeveralSongsIsOneCard() {
        val withShared = songs + ("en-song-2" to WidgetSong("en", mapOf("love-2" to word("love"))))
        val cards = listOf(
            ReviewCard("love", stage = 2, dueAt = now - 10, songId = "en-song", wordKey = "en:love"),
            ReviewCard("love-2", stage = 2, dueAt = now - 10, songId = "en-song-2", wordKey = "en:love"),
            ReviewCard("night", stage = 1, dueAt = now - 500, songId = "en-song", wordKey = "en:night"),
        )
        val deck = buildReviewWidgetDeck(cards, withShared, preferred = null, appLanguage = "en", now = now, languageOrder = order)
        assertEquals(listOf(1, 1, 0, 0, 0), deck.boxes)
        assertEquals(2, deck.dueCount)
    }

    @Test fun theFlagChosenInTheWidgetWinsOverTheAppLanguageAndUnknownChoicesFallBack() {
        val cards = listOf(ReviewCard("love", dueAt = now - 1, songId = "en-song"), ReviewCard("gul", dueAt = now - 1, songId = "tr-song"))
        assertEquals("tr", buildReviewWidgetDeck(cards, songs, "tr", "en", now, order).language)
        assertEquals("gül", buildReviewWidgetDeck(cards, songs, "tr", "en", now, order).current?.word?.lemma)
        // A language without cards (or a stale choice) falls back to the app's song language, then to the first flag.
        assertEquals("en", buildReviewWidgetDeck(cards, songs, "ko", "en", now, order).language)
        assertEquals("en", buildReviewWidgetDeck(cards, songs, null, "de", now, order).language)
    }

    @Test fun cardsOfUninstalledSongsOrRemovedWordsAreSkippedLikeOnTheReviewScreen() {
        val cards = listOf(
            ReviewCard("love", dueAt = now - 1, songId = "deleted-song"),
            ReviewCard("gone", dueAt = now - 1, songId = "en-song"),
        )
        val deck = buildReviewWidgetDeck(cards, songs, null, "tr", now, order)
        assertEquals(emptyList<String>(), deck.languages)
        assertEquals("tr", deck.language)
        assertEquals(0, deck.total)
        assertNull(deck.current)
    }

    @Test fun answeredCardsGetANewKeySoARevealedMeaningNeverCarriesOver() {
        val before = buildReviewWidgetDeck(listOf(ReviewCard("love", stage = 1, dueAt = now - 1, songId = "en-song")), songs, null, "en", now, order)
        val after = buildReviewWidgetDeck(listOf(ReviewCard("love", stage = 2, dueAt = now - 1, songId = "en-song")), songs, null, "en", now, order)
        assertNotEquals(before.current!!.key, after.current!!.key)
    }

    @Test fun whenNothingIsDueTheWidgetSaysWhenTheNextReviewIs() {
        val due = now + 3_600_000
        val deck = buildReviewWidgetDeck(listOf(ReviewCard("love", stage = 3, dueAt = due, songId = "en-song")), songs, null, "en", now, order)
        assertNull(deck.current)
        assertEquals(due, deck.nextDueAt)
        assertEquals(listOf(0, 0, 1, 0, 0), deck.boxes)
        val zone = ZoneId.of("Asia/Tehran")
        val base = LocalDateTime.of(2026, 12, 1, 20, 0).atZone(zone).toInstant().toEpochMilli()
        val hour = 3_600_000L
        assertEquals("امروز 21:00", nextReviewLabel(base + hour, base, fa = true, zone = zone))
        assertEquals("tomorrow 09:30", nextReviewLabel(base + 13 * hour + hour / 2, base, fa = false, zone = zone))
        assertEquals("4 روز دیگه", nextReviewLabel(base + 4 * 24 * hour, base, fa = true, zone = zone))
    }
}
