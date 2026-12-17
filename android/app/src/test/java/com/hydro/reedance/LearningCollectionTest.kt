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
         "sentences": [{"id": "s1", "kind": "sentence", "text": "I love you", "translationFa": "دوستت دارم", "lineId": "l1"},
                       {"id": "i1", "kind": "idiom", "text": "fall for", "translationFa": "عاشق شدن"}],
         "notes": [{"id": "n1", "kind": "culture", "titleFa": "عشق توی ترانه‌ها", "bodyFa": "…", "lineIds": ["l1"]}],
         "questions": [{"id": "q1", "type": "choice", "promptFa": "کدام درست است؟", "skillFa": "واژه"}],
         "voices": {"boxes": [{"id": "v1", "titleFa": "تلفظ love", "noteFa": "به صدای v گوش کن"}]},
         "story": {"title": "A Long Night", "pages": [{"lines": [{"text": "She waited.", "meaningFa": "او منتظر ماند."}]}]}}
    """).asJsonObject

    @Test fun everyKindOfASongIsCollected() {
        val items = lessonCollectionItems("song-a", "Song A", lesson("love"))
        val kinds = items.groupBy { it.kind }
        assertEquals(CollectionKind.entries.toSet(), kinds.keys)
        assertEquals("love", kinds.getValue(CollectionKind.Words).single().title)
        assertEquals("معنی love", kinds.getValue(CollectionKind.Words).single().detail)
        assertEquals("حال ساده", kinds.getValue(CollectionKind.Grammar).single().title)
        // Studio 1.0.74: notes apart from grammar; idioms are in the one sentences list, in array order.
        assertEquals("عشق توی ترانه‌ها", kinds.getValue(CollectionKind.Notes).single().title)
        assertEquals(listOf("I love you", "fall for"), kinds.getValue(CollectionKind.Sentences).map { it.title })
        assertEquals(listOf("گرامر", "نکته‌ها", "جمله‌ها و اصطلاحات"),
            listOf(CollectionKind.Grammar, CollectionKind.Notes, CollectionKind.Sentences).map { it.labelFa })
        assertEquals("تلفظ love", kinds.getValue(CollectionKind.Voices).single().title)
        assertEquals("کدام درست است؟", kinds.getValue(CollectionKind.Questions).single().title)
        val story = kinds.getValue(CollectionKind.Stories).single()
        assertEquals("A Long Night", story.title)
        assertEquals("او منتظر ماند.", story.detail)
        assertTrue(items.all { it.songId == "song-a" && it.songTitle == "Song A" })
    }

    @Test fun aStoryCountsOnlyWhenItHasATitleAndSomethingToRead() {
        fun stories(json: String) = lessonCollectionItems("s", "S", JsonParser.parseString(json).asJsonObject)
            .filter { it.kind == CollectionKind.Stories }
        // Prose pages are plain strings: no cast error, no meaning on the card.
        val prose = stories("""{"story": {"title": "Rain", "pages": ["It rained all day."]}}""").single()
        assertEquals("Rain", prose.title)
        assertEquals("", prose.detail)
        assertEquals(1, stories("""{"story": {"title": "One", "text": "Once upon a time."}}""").size)
        assertEquals(0, stories("""{"story": {"title": "", "pages": ["text"]}}""").size)
        assertEquals(0, stories("""{"story": {"title": "Empty", "pages": [{"lines": []}]}}""").size)
        assertEquals(0, stories("""{"lyrics": []}""").size)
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

    @Test fun sharedWordsMatchLeitnersNormalisedLemma() {
        val items = lessonCollectionItems("a", "A", lesson("to love")) + lessonCollectionItems("b", "B", lesson("Love!")) +
            lessonCollectionItems("c", "C", lesson("love (verb)"))
        assertEquals(1, buildLearningCollection(3, items, "en").count(CollectionKind.Words))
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
