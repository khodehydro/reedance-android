package com.hydro.reedance

import com.hydro.reedance.data.FreeManualWords
import com.hydro.reedance.data.ManualSongId
import com.hydro.reedance.data.ManualWordsStore
import com.hydro.reedance.data.manualWordsLesson
import com.hydro.reedance.data.obj
import com.hydro.reedance.data.s
import com.hydro.reedance.data.tr
import com.hydro.reedance.domain.teachingVocabulary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Words the learner types in themselves (no song, no film, no book): the small JSON file behind them and the synthetic
 * lesson the deck, the card and the widget read (data/ManualWords.kt). The first 10 are free; a subscription lifts the
 * limit (data/AppModel.addManualWord), and the card itself is an ordinary ReviewCard with `songId = "manual"`.
 */
class ManualWordsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file() = File(temp.root, "manual_words.json")

    @Test fun aTypedWordSurvivesTheProcess() {
        val store = ManualWordsStore(file())
        val added = store.add("  hello  ", "  سلام ", " Hello there. ")
        assertEquals("hello", added.word)
        assertEquals("سلام", added.meaning)
        assertEquals("Hello there.", added.example)
        assertEquals("manual:${added.id}", added.lexemeId)
        // The file is the only home of the text: a fresh store on it reads the same words.
        val again = ManualWordsStore(file())
        assertEquals(listOf(added), again.words.value)
        assertTrue("a temp file is never left behind", file().parentFile!!.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun removingOneWordLeavesTheRest() {
        val store = ManualWordsStore(file())
        val first = store.add("hello", "سلام")
        val second = store.add("book", "کتاب")
        store.remove(first.id)
        assertEquals(listOf(second), store.words.value)
        assertEquals(listOf(second), ManualWordsStore(file()).words.value)
        store.remove("no-such-id") // idempotent, like every removal in the app
        assertEquals(listOf(second), store.words.value)
    }

    @Test fun aBrokenFileNeverCrashesTheApp() {
        file().writeText("{ not json")
        val store = ManualWordsStore(file())
        assertTrue(store.words.value.isEmpty())
        assertEquals("hello", store.add("hello", "سلام").word)
        assertEquals(1, ManualWordsStore(file()).words.value.size)
    }

    @Test fun theirLessonLooksLikeAnyOtherLesson() {
        val store = ManualWordsStore(file())
        store.add("hello", "سلام", "Hello there.")
        store.add("book", "کتاب")
        val lesson = manualWordsLesson(store.words.value, "en")
        assertEquals(ManualSongId, lesson.s("songId"))
        assertEquals("en-US", lesson.s("locale"))
        assertEquals(0, lesson.getAsJsonArray("lyrics").size())
        val words = lesson.teachingVocabulary()
        assertEquals(listOf("hello", "book"), words.map { it.s("lemma") })
        assertEquals("سلام", words[0].tr("translation", true))
        assertEquals("Hello there.", words[0].obj("example").s("text"))
        // No example typed: no «کاربرد واژه» panel on the card.
        assertEquals("", words[1].obj("example").s("text"))
    }

    @Test fun tenWordsAreFree() {
        // The premium allowance the sheet counts down (data/AppModel.addManualWord: after this, the subscription sheet).
        assertEquals(10, FreeManualWords)
        val store = ManualWordsStore(file())
        repeat(FreeManualWords) { index -> store.add("word$index", "معنی$index") }
        assertEquals(FreeManualWords, store.words.value.size)
    }
}
