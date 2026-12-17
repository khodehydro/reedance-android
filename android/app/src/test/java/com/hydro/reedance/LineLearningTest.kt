package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.lineLearning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** «یادگیری این خط» (docs/interop/LINE_LEARNING_SHEET_FA.md, Studio 1.0.74): grammar | notes | sentences & expressions | words. */
class LineLearningTest {
    private val lesson = JsonParser.parseString("""{
        "locale":"en-US", "targetLanguage":"en",
        "lyrics":[{"id":"l1","text":"Stay home"},{"id":"l2","text":"Come home"},{"id":"l3","text":"Vuelve a casa","language":"es"}],
        "grammar":[{"id":"match","example":{"text":"COME home!"}},{"id":"other","example":{"text":"Stay home"}}],
        "notes":[{"id":"chorus","kind":"pronunciation","titleFa":"t","bodyFa":"b","lineIds":["l1","l2"]},
                 {"id":"only-l1","kind":"culture","titleFa":"t","bodyFa":"b","lineIds":["l1"]},
                 {"id":"whole-song","kind":"background","titleFa":"t","bodyFa":"b"}],
        "sentences":[{"id":"linked","kind":"idiom","lineId":"l2","text":"Come back"},{"id":"wrong-ref","kind":"phrasalVerb","lineId":"l1","text":"Come home"},
                     {"id":"same-text","kind":"sentence","text":"Come home."}],
        "vocabulary":[{"lexemeId":"en:home","lemma":"home"},{"lexemeId":"en:stay","lemma":"stay"}]
    }""").asJsonObject
    private fun line(json: String) = JsonParser.parseString(json).asJsonObject

    @Test fun selectsOnlyContentLinkedToTheTappedLine() {
        val result = lineLearning(lesson, line("""{
            "id":"l2","text":"Come home", "tokens":[{"surface":"Come"},{"surface":"home","lexemeId":"en:home"}]
        }"""), LessonAccess(premium = false))
        assertEquals(listOf("match"), result.grammar.map { it.s("id") })
        // A note by its lineIds only (never by text); one without lineIds is about the whole song: in no sheet.
        assertEquals(listOf("chorus"), result.notes.map { it.s("id") })
        // Sentences & expressions in array order, idioms included: by lineId, or by text when there is none.
        assertEquals(listOf("linked", "same-text"), result.sentences.map { it.s("id") })
        assertEquals(listOf("Come", "home"), result.words.map { it.s("lemma") })
        assertEquals(0, result.firstTab)
    }

    @Test fun opensOnTheFirstTabThatHasSomethingGrammarNotesSentencesWords() {
        val access = LessonAccess(premium = false)
        val noGrammar = lesson.deepCopy().apply { add("grammar", JsonParser.parseString("[]")) }
        assertEquals(1, lineLearning(noGrammar, line("""{"id":"l1","text":"Stay home"}"""), access).firstTab)
        val noNotes = noGrammar.deepCopy().apply { add("notes", JsonParser.parseString("[]")) }
        assertEquals(2, lineLearning(noNotes, line("""{"id":"l2","text":"Come home"}"""), access).firstTab)
        val wordsOnly = noNotes.deepCopy().apply { add("sentences", JsonParser.parseString("[]")) }
        assertEquals(3, lineLearning(wordsOnly, line("""{"id":"l2","text":"Come home","tokens":[{"surface":"home","lexemeId":"en:home"}]}"""), access).firstTab)
    }

    @Test fun aLineInAnotherLanguageHasAnEmptySheetAndAWholeSongNoteIsInNone() {
        val access = LessonAccess(premium = false)
        val foreign = lineLearning(lesson, line("""{"id":"l3","text":"Vuelve a casa","language":"es"}"""), access)
        assertTrue(foreign.grammar.isEmpty() && foreign.notes.isEmpty() && foreign.sentences.isEmpty() && foreign.words.isEmpty())
        val all = listOf("l1" to "Stay home", "l2" to "Come home").flatMap { (id, text) ->
            lineLearning(lesson, line("""{"id":"$id","text":"$text"}"""), access).notes.map { it.s("id") }
        }
        assertEquals(listOf("chorus", "only-l1", "chorus"), all)
        // A locked Premium pack teaches nothing in the sheet.
        val locked = lineLearning(lesson, line("""{"id":"l1","text":"Stay home"}"""), LessonAccess(premium = true))
        assertTrue(locked.notes.isEmpty() && locked.sentences.isEmpty())
    }
}
