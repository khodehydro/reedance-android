package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test
class LearningTest {
    private val day = 86400000L
    @Test fun adaptiveLeitnerStartsWithShortStepsAndGrowsByEase() {
        // A new word (old box 1): Hard 1, Know 2, Easy 4 days.
        val fresh = MemoryState()
        assertEquals(Schedule(2, 1000 + 2 * day, 2, 2.5, 1, 0), schedule(fresh, ReviewGrade.Know, 1000))
        assertEquals(Schedule(1, 1000 + day, 1, 2.35, 1, 0), schedule(fresh, ReviewGrade.Hard, 1000))
        assertEquals(Schedule(3, 1000 + 4 * day, 4, 2.65, 1, 0), schedule(fresh, ReviewGrade.Easy, 1000))
        // Remembered after 16 days at ease 2.5: 40 days (box 5), and the intervals keep growing past the old 16-day cap.
        val strong = MemoryState(5, 16, 2.5, 5, 0, 1000)
        assertEquals(40, nextIntervalDays(strong, ReviewGrade.Know, 1000))
        assertEquals(5, schedule(strong, ReviewGrade.Know, 1000).stage)
        assertTrue(nextIntervalDays(MemoryState(5, 40, 2.5, 6, 0, 1000), ReviewGrade.Know, 1000) >= 100)
        assertEquals(MaxIntervalDays, nextIntervalDays(MemoryState(5, 300, 3.5, 9, 0, 1000), ReviewGrade.Easy, 1000))
    }
    @Test fun answerIntervalsAreOrderedAndALapseResetsTheBox() {
        for(state in listOf(MemoryState(), MemoryState(3, 2, DefaultEase, 2, 0, 0), MemoryState(4, 9, 1.3, 4, 3, 1000), MemoryState(5, 60, 3.1, 8, 0, 1000))) {
            val hard = nextIntervalDays(state, ReviewGrade.Hard, 1000)
            val good = nextIntervalDays(state, ReviewGrade.Know, 1000)
            val easy = nextIntervalDays(state, ReviewGrade.Easy, 1000)
            assertEquals(1, nextIntervalDays(state, ReviewGrade.DontKnow, 1000))
            assertTrue("$state", hard < good && good < easy)
        }
        val forgot = schedule(MemoryState(5, 60, 2.5, 8, 1, 1000), ReviewGrade.DontKnow, 1000)
        assertEquals(Schedule(1, 1000 + day, 1, 2.3, 9, 2), forgot)
        assertEquals(Schedule(1, 5000, 0, 2.3, 8, 2), lapse(MemoryState(5, 60, 2.5, 8, 1, 1000), 5000))
        // Reviewed late: the extra days count (half of them at Know).
        assertEquals(30, nextIntervalDays(MemoryState(4, 8, 2.5, 4, 0, 1000), ReviewGrade.Know, 1000 + 8 * day))
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 4, 5), listOf(0, 1, 2, 3, 4, 7, 8, 15, 16).map(::leitnerStage))
    }
    @Test fun sharedWordKeysIgnoreCaseNotesAndInfinitiveTo() {
        assertEquals("en:hello", reviewWordKey("en", "Hello!"))
        assertEquals("en:hello", reviewWordKey("en-GB", " hello "))
        assertEquals("en:run", reviewWordKey("en", "to run (verb)"))
        assertEquals("es:sí", reviewWordKey("es", "SI\u0301"))
        assertNotEquals(reviewWordKey("en", "hello"), reviewWordKey("de", "hello"))
        assertEquals("", reviewWordKey("", "hello"))
        assertEquals("", reviewWordKey("en", "?!"))
    }
    @Test fun speakingIsScoredWordByWord() {
        assertEquals(listOf("i", "am", "going", "to", "say", "hello", "world"), speechWords("I'm gonna say: Hello, World!", "en-US"))
        val exact = scoreSpeech(listOf("I can't stop loving you"), listOf("i can not stop loving you"), "en-US")
        assertEquals(100, exact.score); assertTrue(exact.passed)
        val missed = scoreSpeech(listOf("I can't stop loving you"), listOf("i can stop love you"), "en-US")
        assertEquals(67, missed.score); assertFalse(missed.passed)
        assertEquals(listOf(true, true, false, true, false, true), missed.words.map { it.heard })
        // One letter off in a longer word counts half; the best hypothesis and the best accepted sentence win.
        assertEquals(75, scoreSpeech(listOf("Remember me"), listOf("remembers me"), "en-US").score)
        val best = scoreSpeech(listOf("Hold on", "Hold on tight"), listOf("old on", "hold on tight"), "en-US")
        assertEquals(100, best.score); assertEquals(1, best.target); assertEquals("hold on tight", best.heard)
        assertEquals(0, scoreSpeech(listOf("Hello"), emptyList(), "en").score)
    }
    @Test fun speakQuestionsUseTheirOwnPassMark() {
        val q = JsonParser.parseString("""{"id":"s","type":"speak","prompt":"Say it","text":"Take me home","minScore":90}""").asJsonObject
        assertTrue(complete(q, listOf("take me home")))
        assertFalse(complete(q, emptyList()))
        assertTrue(grade(q, listOf("take me home"), "en-US").correct)
        assertFalse(grade(q, listOf("take me hom"), "en-US").correct)
        assertTrue(grade(q.deepCopy().apply { remove("minScore") }, listOf("take me"), "en-US").correct.not())
    }
    @Test fun reviewExampleHighlightsExactOrInflectedWord() {
        assertEquals(4..13, com.hydro.reedance.ui.exampleHighlightRange("The bestemming van de trein", "bestemming"))
        assertEquals(2..7, com.hydro.reedance.ui.exampleHighlightRange("I walked home", "walk"))
        assertEquals(0..6, com.hydro.reedance.ui.exampleHighlightRange("Studies are hard", "study"))
        assertNull(com.hydro.reedance.ui.exampleHighlightRange("Nothing here", "quiet"))
    }
    @Test fun unicodeAndAccentsArePreserved() {
        assertEquals("sí", normalizeAnswer("  SI\u0301! ", "es-ES"))
        assertNotEquals(normalizeAnswer("sí"), normalizeAnswer("si"))
        assertEquals("밤", normalizeAnswer(" 밤… ", "ko-KR"))
        assertEquals("hope", normalizeAnswer(" HOPE?! "))
    }
    private fun lesson() = JsonParser.parseString(javaClass.getResource("/lesson.json")!!.readText()).asJsonObject
    @Test fun allFourQuestionTypesHaveCorrectAndIncorrectCases() {
        val questions = lesson().a("questions")
        for(q in questions) {
            val answer = when(q.s("type")) {
                "choice" -> listOf(q.s("correctId"))
                "typing" -> listOf(q.strings("accepted").first())
                "order" -> q.a("chunks").map { it.s("id") }
                else -> q.a("pairs").map { it.s("id") }
            }
            assertTrue(complete(q, answer)); assertTrue(grade(q, answer).correct)
            assertFalse(grade(q, listOf("wrong")).correct)
            assertFalse(complete(q, emptyList()))
        }
    }
    @Test fun matchOnlyQueuesIncorrectPairs() {
        val q = lesson().a("questions").first { it.s("type") == "match" }
        val pairs = q.a("pairs")
        val result = grade(q, listOf(pairs[0].s("id"), "wrong"))
        assertFalse(result.correct)
        assertEquals(setOf(pairs[1].s("lexemeId")), result.missed)
    }
}
