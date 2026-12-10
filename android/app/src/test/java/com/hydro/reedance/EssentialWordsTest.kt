package com.hydro.reedance

import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EssentialWordsTest {
    private val book by lazy {
        val asset = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, EssentialWordsAsset) }.first { it.exists() }
        parseEssentialWords(asset.readText())
    }

    @Test fun fortyTwoLessonsOfTwelveWords() {
        assertEquals(42, book.lessons.size)
        assertEquals(504, book.wordCount)
        assertEquals((1..42).toList(), book.lessons.map { it.number })
        assertEquals(listOf("B1", "B2", "C1"), book.levels.map { it.first })
        book.lessons.forEach { lesson ->
            assertEquals(12, lesson.words.size)
            assertEquals(12, lesson.sentences.size)
            assertTrue(lesson.storyPages.flatten().size >= 20)
            assertEquals("en", lesson.source.s("targetLanguage"))
        }
        assertEquals("abandon", book.lessons.first().words.first().s("lemma"))
    }

    @Test fun everyAuthoredQuestionCanBePractised() {
        book.lessons.forEach { lesson ->
            assertEquals(lesson.songId, 15, lesson.questions.size)
            val types = lesson.questions.map { it.question.s("type") }.toSet()
            assertEquals(lesson.songId, setOf("choice", "match", "typing", "order"), types)
            lesson.questions.filter { it.question.s("type") == "order" }.forEach { assertTrue(it.orderMeaningFa.orEmpty().isNotBlank()) }
        }
        val typing = book.lessons.first().questions.first { it.question.s("type") == "typing" }.question
        assertTrue(grade(typing, typing.strings("accepted").take(1), "en-US").correct)
        assertTrue(!grade(typing, listOf("zzz"), "en-US").correct)
    }

    @Test fun allFiveHundredFourWordsGoToSpellPad() {
        val words = book.spellingWords()
        assertEquals(504, words.size)
        assertEquals(504, words.distinctWords().size)
        val first = words.first()
        assertEquals("504-words-lesson-01|en:abandon", first.key)
        assertEquals("504 · Lesson 01", first.songTitle)
        assertTrue(first.translationFa.isNotBlank())
        assertTrue(words.all { spellingBlanks(it.word, 7).isNotEmpty() })
    }

    @Test fun bestScoreIsKept() {
        val scores = decodeEssentialScores("a=3/15;b=15/15;bad;c=1/0")
        assertEquals(mapOf("a" to (3 to 15), "b" to (15 to 15)), scores)
        val better = scores.withEssentialScore("a", 9, 15).withEssentialScore("b", 2, 15)
        assertEquals(9 to 15, better["a"])
        assertEquals(15 to 15, better["b"])
        assertEquals(better, decodeEssentialScores(encodeEssentialScores(better)))
    }
}
