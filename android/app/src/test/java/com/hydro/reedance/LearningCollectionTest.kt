package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.account.normalizeInviteCode
import com.hydro.reedance.account.personalInviteCode
import com.hydro.reedance.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LearningCollectionTest {
    private fun lesson(word: String): JsonObject = JsonParser.parseString("""
        {"lyrics": [{"id": "l1", "text": "I love you", "tokens": [{"lexemeId": "en:love"}]}],
         "vocabulary": [{"lexemeId": "en:$word", "lemma": "$word", "translationFa": "معنی $word", "translationEn": "$word"}],
         "grammar": [{"id": "g1", "tagFa": "زمان حال", "titleFa": "حال ساده", "titleEn": "Present simple", "bodyFa": "…"}],
         "idioms": [{"id": "i1", "text": "fall for", "translationFa": "عاشق شدن"}],
         "sentences": [{"id": "s1", "text": "I love you", "translationFa": "دوستت دارم", "lineId": "l1"}],
         "questions": [{"id": "q1", "type": "choice", "promptFa": "کدام درست است؟", "skillFa": "واژه"}],
         "voices": {"boxes": [{"id": "v1", "titleFa": "تلفظ love", "noteFa": "به صدای v گوش کن"}]}}
    """).asJsonObject

    @Test fun everyKindOfASongIsCollected() {
        val items = lessonCollectionItems("song-a", "Song A", lesson("love"))
        val kinds = items.groupBy { it.kind }
        assertEquals(CollectionKind.entries.toSet(), kinds.keys)
        assertEquals("love", kinds.getValue(CollectionKind.Words).single().title)
        assertEquals("معنی love", kinds.getValue(CollectionKind.Words).single().detail)
        assertEquals("حال ساده", kinds.getValue(CollectionKind.Grammar).single().title)
        assertEquals("تلفظ love", kinds.getValue(CollectionKind.Voices).single().title)
        assertEquals("کدام درست است؟", kinds.getValue(CollectionKind.Questions).single().title)
        assertTrue(items.all { it.songId == "song-a" && it.songTitle == "Song A" })
    }

    @Test fun aWordTaughtByTwoSongsCountsOnce() {
        val items = lessonCollectionItems("a", "A", lesson("love")) + lessonCollectionItems("b", "B", lesson("Love")) +
            lessonCollectionItems("c", "C", lesson("heart"))
        val collection = buildLearningCollection(3, items)
        assertEquals(3, collection.songs)
        assertEquals(listOf("love", "heart"), collection.of(CollectionKind.Words).map { it.title })
        assertEquals("a", collection.of(CollectionKind.Words).first().songId)
        assertEquals(3, collection.count(CollectionKind.Grammar)) // only words are merged
        assertEquals(0, LearningCollection.Empty.total)
    }

    @Test fun slicesFillTheRingAndSmallKindsStayTappable() {
        val sweeps = collectionSweeps(listOf(CollectionKind.Words to 500, CollectionKind.Voices to 1,
            CollectionKind.Grammar to 0, CollectionKind.Questions to 40), minimum = 28f)
        assertEquals(listOf(CollectionKind.Words, CollectionKind.Voices, CollectionKind.Questions), sweeps.map { it.first })
        assertTrue(abs(360f - sweeps.sumOf { it.second.toDouble() }.toFloat()) < .01f)
        assertTrue(sweeps.all { it.second >= 28f - .01f })
        assertTrue(sweeps[0].second > sweeps[2].second)
        assertEquals(emptyList<Pair<CollectionKind, Float>>(), collectionSweeps(listOf(CollectionKind.Words to 0)))
        assertEquals(360f, collectionSweeps(listOf(CollectionKind.Words to 3)).single().second, .01f)
    }

    @Test fun everyAccountHasItsOwnStableInviteCode() {
        val code = personalInviteCode("test-1234")
        assertEquals(code, personalInviteCode("test-1234"))
        assertNotEquals(code, personalInviteCode("test-1235"))
        assertEquals(8, code.length)
        assertTrue(code.startsWith("RD"))
        assertEquals(code, normalizeInviteCode(code)) // a valid code to type in on sign-up
        assertTrue(code.none { it in "01IO" })
    }
}
