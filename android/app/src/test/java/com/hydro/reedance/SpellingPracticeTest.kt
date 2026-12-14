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
    @Test fun someLettersAreBlankNeverNoneAndNeverAll() {
        repeat(50) { seed ->
            val blanks = spellingBlanks("smart", seed)
            assertEquals(2, blanks.size) // 35% of 5 letters: s m _ _ t
            assertFalse(0 in blanks) // the first letter stays as a clue
            assertEquals(blanks.sorted(), blanks)
        }
        assertEquals(1, spellingBlanks("go", 1).size)
        assertEquals(3, spellingBlanks("smart", 1, level = 3).size) // known words get more blanks, never all
        assertFalse(4 in spellingBlanks("give up", 3, level = 3)) // the space is never a blank
        assertTrue(spellingClean(blanks = 2, wrongTries = 1, revealed = 0))
        assertFalse(spellingClean(blanks = 2, wrongTries = 2, revealed = 0))
        assertFalse(spellingClean(blanks = 8, wrongTries = 0, revealed = 1))
    }

    @Test fun hardModeShowsOnlyTheFirstLetter() {
        repeat(20) { seed ->
            assertEquals(listOf(1, 2, 3, 4), spellingBlanks("smart", seed, hard = true)) // s _ _ _ _
            assertEquals(listOf(1, 2, 3, 5, 6), spellingBlanks("give up", seed, level = 3, hard = true)) // g _ _ _  _ _
        }
        assertEquals(listOf(1), spellingBlanks("go", 1, hard = true))
        assertEquals(listOf(1, 2, 3, 4), spellingBlanks("çocuk", 1, hard = true)) // the first letter ç stays; the rest is written
        assertEquals(listOf(2, 3, 4, 5, 6), spellingBlanks("o'clock", 1, hard = true)) // the apostrophe is never a blank
    }

    @Test fun onlyLatinLettersAreHidden() {
        repeat(20) { assertFalse(0 in spellingBlanks("çocuk", it)) }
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

    @Test fun handwrittenFormsAreReadAsTheirLetter() {
        fun ink(strokes: List<LetterStroke>, slant: Float = 0f) = strokes.withIndex()
            .flatMap { (stroke, points) -> points.map { LetterRecognizer.Point((it.first + slant * (1f - it.second)) * 200, it.second * 200, stroke) } }
        // every handwritten form (the "fish" a, looped l/e/f/g/y …), upright and slanted like real handwriting
        for((letter, strokes) in LetterTemplates.handwritten) {
            assertTrue("$letter", LetterRecognizer.accepts(ink(strokes), letter))
            assertTrue("$letter slanted", LetterRecognizer.accepts(ink(strokes, .22f), letter))
        }
        val fish = LetterTemplates.handwritten.first { it.first == 'a' }.second
        assertFalse(LetterRecognizer.accepts(ink(fish), 'l'))
    }

    @Test fun personalLettersAreLearnedAndStored() {
        // a squiggle no template knows, taught as "k"
        val squiggle = listOf(0f to 0f, 50f to 80f, 100f to 0f, 150f to 80f, 200f to 0f, 120f to 160f)
            .map { LetterRecognizer.Point(it.first, it.second, 0) }
        val cloud = LetterRecognizer.learn(squiggle)!!
        val stored = LetterRecognizer.decodeCloud(LetterRecognizer.encodeCloud(cloud))!!
        assertEquals(LetterRecognizer.CLOUD_SIZE, stored.size)
        val shifted = squiggle.map { it.copy(x = it.x * 1.1f + 30f, y = it.y + 12f) }
        assertTrue(LetterRecognizer.accepts(shifted, 'k', mapOf('k' to listOf(stored))))
        assertNull(LetterRecognizer.decodeCloud("1,2"))
    }
}
