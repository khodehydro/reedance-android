package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Listening questions come from the pack only (ANDROID_PACKS_HANDOFF_FA.md §B7); the app makes none of its own. */
class ListeningPracticeTest {
    private fun obj(json: String) = JsonParser.parseString(json).asJsonObject

    private val source = obj("""{
      "songId":"demo", "locale":"en-US", "media":{"audio":{"path":"audio.wav","durationMs":9000}},
      "lyrics":[
        {"id":"first","text":"I keep hope alive.","translationFa":"امید را زنده نگه می‌دارم.","startMs":1000,"endMs":6000},
        {"id":"second","text":"Walk quietly home.","startMs":5000,"endMs":8000}
      ],
      "questions":[
        {"id":"authored","type":"order","promptFa":"جمله رو بساز","lineId":"first","translationFa":"امید را زنده نگه می‌دارم.","chunks":[{"id":"a","text":"I keep"},{"id":"b","text":"hope alive."}]},
        {"id":"heard","type":"order","promptFa":"گوش بده و جمله رو بساز","lineId":"first","translationFa":"امید را زنده نگه می‌دارم.",
         "listen":{"lineIds":["first","second"],"startMs":1000,"endMs":8000},
         "chunks":[{"id":"a","text":"I keep"},{"id":"b","text":"hope alive."}],"extraChunks":[{"id":"x","text":"home"}]}
      ]
    }""")

    @Test fun theClipIsThePacksListenBlockAsItIs() {
        val original = source.deepCopy()
        val entries = preparePracticeQuestions(source)
        assertEquals(listOf("authored", "heard"), entries.map { it.key.questionId })
        assertNull(entries[0].listening)
        assertEquals("امید را زنده نگه می‌دارم.", entries[0].orderMeaningFa)
        val clip = entries[1].listening!!
        assertEquals(1000L, clip.startMs)
        assertEquals(8000L, clip.endMs)
        assertEquals("I keep hope alive. Walk quietly home.", clip.heardText)
        assertFalse(clip.persianPieces)
        // The meaning would give the heard sentence away: only on the answer card.
        assertNull(entries[1].orderMeaningFa)
        assertEquals("امید را زنده نگه می‌دارم.", entries[1].meaningAfter)
        assertEquals(original, source)
    }

    @Test fun wrongPiecesAreShuffledWithTheQuestionIdAsTheSeedAndNeverCount() {
        val question = source.getAsJsonArray("questions")[1].asJsonObject
        val pieces = orderPieces(question)
        assertEquals(setOf("a", "b", "x"), pieces.toSet())
        assertEquals(pieces, orderPieces(question.deepCopy())) // the same order after a restart
        assertEquals(mapOf("x" to "home"), question.extraChunks())
        assertTrue(gradeOrderWithExtras(question, listOf("a", "b")).correct)
        assertFalse(gradeOrderWithExtras(question, listOf("a", "x")).correct)
        assertFalse(gradeOrderWithExtras(question, listOf("b", "a")).correct)
    }

    @Test fun identicalVisiblePiecesCanSwapButCannotBeReused() {
        val question = obj("""{"id":"q","chunks":[{"id":"1","text":"Go"},{"id":"2","text":"Go"}],"extraChunks":[{"id":"3","text":"Stop"}]}""")
        assertTrue(gradeOrderWithExtras(question, listOf("2", "1")).correct)
        assertFalse(gradeOrderWithExtras(question, listOf("1", "1")).correct)
    }

    @Test fun evenlySpreadTakesTheBeginningMiddleAndEnd() {
        assertEquals(listOf(1, 3), evenlySpread(listOf(0, 1, 2, 3), 2))
        assertEquals(listOf(0, 1), evenlySpread(listOf(0, 1), 5))
        assertTrue(evenlySpread(listOf(0, 1), 0).isEmpty())
    }

    @Test fun listeningQuestionsAreDealtBetweenTheOtherQuestions() {
        val authored = (0 until 18).map { i -> GymQuestion(obj("""{"id":"q$i","type":"choice"}"""), source) }
        val clip = ListeningClip(0, 1000, "Heard.", false)
        val listening = (0 until 5).map { i -> GymQuestion(obj("""{"id":"l$i","type":"typing"}"""), source, listening = clip) }
        repeat(50) { seed ->
            val mixed = mixPracticeQuestions(authored, listening, Random(seed))
            assertEquals(23, mixed.size)
            assertEquals((authored + listening).map { it.key }.toSet(), mixed.map { it.key }.toSet())
            val flags = mixed.map { it.listening != null }
            assertFalse(flags.first())
            assertFalse(flags.zipWithNext().any { (a, b) -> a && b })
            assertTrue(flags.indexOfFirst { it } <= 5)
            assertTrue(flags.indexOfLast { it } >= 16)
        }
    }
}
