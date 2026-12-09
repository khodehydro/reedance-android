package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SpellingPracticeTest {
    @Test fun blanksHideSomeLettersButNeverAllAndKeepTheFirstLetter() {
        repeat(50) { seed ->
            val blanks = spellingBlanks("smart", seed)
            assertEquals(2, blanks.size) // 35% of 5 letters
            assertFalse(0 in blanks)
            assertEquals(blanks.sorted(), blanks)
        }
        assertEquals(1, spellingBlanks("go", 1).size)
        assertEquals(3, spellingBlanks("smart", 1, level = 3).size) // known words get harder
        val phrase = spellingBlanks("give up", 3, level = 3)
        assertFalse(4 in phrase) // the space is never a blank
    }

    @Test fun onlyLatinLettersAreHidden() {
        val word = "çocuk"
        repeat(20) { assertFalse(0 in spellingBlanks(word, it)) }
        assertNull(spellingText("привет")) // Cyrillic is not supported yet
        assertNull(spellingText("a"))
        assertNull(spellingText("rock'n'roll!"))
        assertEquals("give up", spellingText("  give   up "))
    }

    @Test fun statsRoundTripAndLevel() {
        val stats = SpellingStats().after(true, 5).after(true, 6).after(false, 7)
        assertEquals(SpellingStats(2, 1, 7), SpellingStats.decode(stats.encode()))
        assertEquals(2, stats.level)
        assertEquals(SpellingStats(), SpellingStats.decode("garbage"))
    }

    @Test fun weakAndUnseenWordsComeFirst() {
        fun word(id: String) = SpellingWord("s", id, id, "", "", "")
        val words = listOf(word("known"), word("weak"), word("new"))
        val stats = mapOf("s|known" to SpellingStats(3, 0, 10), "s|weak" to SpellingStats(0, 2, 20))
        val round = pickSpellingRound(words, stats, size = 2, random = Random(1))
        assertEquals(listOf("weak", "new"), round.map { it.lexemeId })
    }

    @Test fun keyWordsComeFromHighlightsOnly() {
        val lesson = JsonParser.parseString("""{"title":"Song","targetLanguage":"en","lyrics":[],
            "vocabulary":[{"lexemeId":"l1","lemma":"smart","translationFa":"باهوش"},{"lexemeId":"l2","lemma":"run","translationFa":"دویدن"}],
            "highlights":{"vocabulary":[{"lexemeId":"l1"}]}}""").asJsonObject
        val words = lesson.spellingWords("song", LessonAccess(false))
        assertEquals(listOf("smart"), words.map { it.word })
        assertEquals("باهوش", words[0].translationFa)
        lesson.remove("highlights")
        assertTrue(lesson.spellingWords("song", LessonAccess(false)).isEmpty()) // older packs: no key words
    }

    @Test fun recognizerReadsTemplateLettersAndRejectsOthers() {
        fun ink(letter: Char) = LetterTemplates.all.first { it.first == letter }.second.withIndex()
            .flatMap { (stroke, points) -> points.map { LetterRecognizer.Point(it.first * 200, it.second * 200, stroke) } }
        for(letter in 'a'..'z') assertTrue("$letter", LetterRecognizer.accepts(ink(letter), letter))
        assertTrue(LetterRecognizer.accepts(ink('a'), 'A')) // case does not matter
        assertFalse(LetterRecognizer.accepts(ink('x'), 'o'))
        assertFalse(LetterRecognizer.accepts(ink('m'), 'l'))
        assertFalse(LetterRecognizer.accepts(emptyList(), 'a'))
    }
}
