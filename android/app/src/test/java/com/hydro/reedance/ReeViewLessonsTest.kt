package com.hydro.reedance

import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class ReeViewLessonsTest {
    private val film = ReeViewFixtures.film

    @Test fun cardLessonIsSongShaped() {
        val card = film.a("cards")[0]
        val lesson = reeViewCardLesson(film, card)
        assertEquals("reeview:en-the-lighthouse-keeper#c-1", lesson.s("songId"))
        assertEquals("en", lesson.s("targetLanguage"))
        val lyrics = lesson.a("lyrics")
        assertEquals(4, lyrics.size)
        assertEquals(listOf(700L, 3800L, 8400L, 12800L), lyrics.map { it.n("startMs") })
        assertEquals(listOf(3200L, 7500L, 11900L, 16400L), lyrics.map { it.n("endMs") })
        assertFalse(lyrics[0].has("speakerId"))
        assertEquals(card.a("vocabulary").size, lesson.a("vocabulary").size)
        // A copy: editing the lesson never edits the film.
        lesson.getAsJsonArray("vocabulary").remove(0)
        assertEquals(2, film.a("cards")[0].a("vocabulary").size.coerceAtMost(2))
        for(key in listOf("vocabulary", "grammar", "sentences", "notes", "questions")) assertTrue(lesson.has(key))
    }

    @Test fun practiceUsesTheCardKey() {
        film.a("cards").forEach { card ->
            val questions = preparePracticeQuestions(reeViewCardLesson(film, card))
            assertTrue(questions.all { it.key.songId == reeViewCardKey("en-the-lighthouse-keeper", card.s("id")) })
            assertEquals(card.a("questions").map { it.s("id") }.filter { id -> questions.any { it.key.questionId == id } }, questions.map { it.key.questionId })
        }
        val first = preparePracticeQuestions(reeViewCardLesson(film, film.a("cards")[0]))
        assertEquals(listOf("c-1-q-1"), first.map { it.key.questionId })
    }

    @Test fun reviewLessonMergesVocabularyInCardOrder() {
        val lesson = reeViewReviewLesson(film)
        assertEquals("reeview:en-the-lighthouse-keeper", lesson.s("songId"))
        val expected = film.a("cards").flatMap { it.a("vocabulary") }.map { it.s("lexemeId") }.distinct()
        assertEquals(expected, lesson.a("vocabulary").map { it.s("lexemeId") })
        assertEquals(0, lesson.a("lyrics").size)
    }

    @Test fun lineHelpers() {
        val card = film.a("cards")[0]
        val lines = card.a("lines")
        assertEquals("c-1-l-1", reeViewLineAt(lines, 700)?.s("id"))
        assertNull(reeViewLineAt(lines, 3200))
        assertEquals("c-1-l-2", reeViewLineAt(lines, 7499)?.s("id"))
        assertNull(reeViewLineAt(lines, 0))
        assertEquals("c-1-l-1", reeViewLineForLexeme(card, "en:look")?.s("id"))
        assertNull(reeViewLineForLexeme(card, "en:nothing"))
        assertEquals("c-1:c-1-g-1", reeViewBookmarkItem("c-1", "c-1-g-1"))
    }
}
