package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import com.hydro.reedance.install.LessonValidation
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Studio 1.0.26 `highlights` (docs/interop/SONG_HIGHLIGHTS_FA.md): schema, semantic checks and the UI model. Studio 1.0.74:
 * three lists (words, grammar, sentences & expressions by `sentenceId`, idioms included, up to 8); `idioms` is gone.
 */
class LessonHighlightsTest {
    private val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
    private val golden: JsonObject get() =
        JsonParser.parseString(javaClass.getResourceAsStream("/lesson.json")!!.readBytes().decodeToString()).asJsonObject
    private fun check(lesson: JsonObject) { validator.validate(lesson); validator.semantics(lesson) }
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }
    private fun withHighlights(json: String) = golden.apply { add("highlights", JsonParser.parseString(json)) }
    private val all = """{
        "vocabulary": [{ "lexemeId": "en:hope", "reasonFa": "دلیل", "reasonEn": "why" }, { "lexemeId": "en:quiet" }],
        "grammar": [{ "grammarId": "keep-object", "reasonEn": "only English" }],
        "sentences": [{ "sentenceId": "one-step" }, { "sentenceId": "hope-sentence" }]
    }"""

    @Test fun lessonWithAllThreeListsIsAcceptedAndOneWithoutIsUnchanged() {
        check(golden)
        assertNull(golden.lessonHighlights())
        check(withHighlights(all))
        check(withHighlights("""{ "grammar": [{ "grammarId": "keep-object" }] }"""))
    }

    @Test fun semanticChecksRejectUnknownAndRepeatedReferencesAndEmptyHighlights() {
        for(json in listOf(
            """{ "vocabulary": [{ "lexemeId": "en:missing" }] }""",
            """{ "grammar": [{ "grammarId": "missing" }] }""",
            """{ "sentences": [{ "sentenceId": "missing" }] }""",
            """{ "vocabulary": [{ "lexemeId": "en:hope" }, { "lexemeId": "en:hope" }] }""",
            """{ "grammar": [{ "grammarId": "one-step" }] }""", // an idiom (a sentence item) is not a grammar card
            """{ "sentences": [{ "sentenceId": "note-keep-alive" }] }""", // notes are never highlights
            """{}""",
        )) {
            val lesson = withHighlights(json)
            reject { check(lesson) }
        }
    }

    @Test fun schemaRejectsEmptyListsExtraKeysAndTooManyEntries() {
        reject { validator.validate(withHighlights("""{ "vocabulary": [] }""")) }
        reject { validator.validate(withHighlights("""{ "vocabulary": [{ "lexemeId": "en:hope", "weight": 1 }] }""")) }
        reject { validator.validate(withHighlights("""{ "vocabulary": [{ "lexemeId": "en:hope" }], "words": [] }""")) }
        val thirteen = (1..13).joinToString(",") { """{ "lexemeId": "en:hope" }""" }
        reject { validator.validate(withHighlights("""{ "vocabulary": [$thirteen] }""")) }
        val six = (1..6).joinToString(",") { """{ "grammarId": "keep-object" }""" }
        reject { validator.validate(withHighlights("""{ "grammar": [$six] }""")) }
        reject { validator.validate(withHighlights("""{ "vocabulary": [{ "lexemeId": "en:hope", "reasonFa": "${"x".repeat(257)}" }] }""")) }
    }

    @Test fun sentencesHoldUpToEightAndTheOldIdiomsListIsRefused() {
        val eight = (1..8).joinToString(",") { """{ "sentenceId": "one-step" }""" }
        validator.validate(withHighlights("""{ "sentences": [$eight] }"""))
        val nine = (1..9).joinToString(",") { """{ "sentenceId": "one-step" }""" }
        reject { validator.validate(withHighlights("""{ "sentences": [$nine] }""")) }
        // Studio 1.0.74 removed `highlights.idioms` / `idiomId`: a lesson that still has them is refused.
        reject { check(withHighlights("""{ "idioms": [{ "idiomId": "one-step" }] }""")) }
        reject { check(withHighlights("""{ "sentences": [{ "idiomId": "one-step" }] }""")) }
    }

    @Test fun modelKeepsContractOrderReasonsAndSourceIndices() {
        val highlights = withHighlights(all).lessonHighlights()!!
        assertEquals(listOf("en:hope", "en:quiet"), highlights.vocabulary.map { it.id })
        // Place in the Words tab (teaching vocabulary order), not the rank among highlights.
        assertEquals(listOf(3, 0), highlights.vocabulary.map { it.sourceIndex })
        assertEquals(setOf("en:hope", "en:quiet"), highlights.lexemeIds)
        assertEquals(5, highlights.count)
        assertEquals("دلیل", highlights.vocabulary[0].reason(true))
        assertEquals("why", highlights.vocabulary[0].reason(false))
        // Only one language written: shown in both interface languages.
        assertEquals("only English", highlights.grammar.single().reason(true))
        assertEquals("", highlights.vocabulary[1].reason(true))
        assertEquals(listOf("vocabulary", "grammar", "sentences"),
            listOf(highlights.vocabulary[0].type, highlights.grammar[0].type, highlights.sentences[0].type))
        // One list in the studio's order, idioms included; sourceIndex is the place in the sentences tab.
        assertEquals(listOf("one-step", "hope-sentence"), highlights.sentences.map { it.id })
        assertEquals(listOf(1, 0), highlights.sentences.map { it.sourceIndex })
    }

    @Test fun modelDropsForeignOnlyWordsAndPhrasesOnAnotherLanguagesLine() {
        // line-2 in Korean: en:keep / en:hope appear only there, and hope-sentence sits on it.
        val lesson = withHighlights(all).apply { a("lyrics")[1].addProperty("language", "ko") }
        val highlights = lesson.lessonHighlights()!!
        assertEquals(listOf("en:quiet"), highlights.vocabulary.map { it.id })
        assertEquals(listOf("one-step"), highlights.sentences.map { it.id })
        // Nothing left at all → no highlights.
        val onlyForeign = golden.apply {
            a("lyrics")[1].addProperty("language", "ko")
            add("highlights", JsonParser.parseString("""{ "vocabulary": [{ "lexemeId": "en:hope" }] }"""))
        }
        assertNull(onlyForeign.lessonHighlights())
    }

    // PREMIUM_ACCESS_ANDROID_FA.md §9.1: a locked Premium pack has no free card at any position.
    @Test fun aLockedPackOpensNoHighlightAtAnyPosition() {
        val locked = LessonAccess(premium = true)
        val subscribed = LessonAccess(premium = true, subscribed = true)
        val sixthWord = HighlightItem("vocabulary", "en:x", JsonObject(), "", "", sourceIndex = 5)
        assertFalse(sixthWord.unlocked(locked))
        assertTrue(sixthWord.unlocked(subscribed))
        assertFalse(sixthWord.copy(sourceIndex = 0).unlocked(locked))
        assertFalse(HighlightItem("grammar", "g", JsonObject(), "", "", sourceIndex = 2).unlocked(locked))
        assertFalse(HighlightItem("sentences", "i", JsonObject(), "", "", sourceIndex = 0).unlocked(locked))
        assertTrue(withHighlights(all).lessonHighlights()!!.vocabulary.none { it.unlocked(locked) })
        assertTrue(withHighlights(all).lessonHighlights()!!.vocabulary.all { it.unlocked(subscribed) })
    }

    // Studio 1.0.29: key words are bold in the lyrics, matched by lexemeId only, never on a foreign line.
    private fun token(surface: String, id: String? = null) = JsonObject().apply {
        addProperty("surface", surface); id?.let { addProperty("lexemeId", it) }
    }

    @Test fun lyricTokensAreBoldOnlyByLexemeIdOnSongLanguageLines() {
        val key = setOf("en:remember")
        assertTrue(isBoldLyricToken(token("remember", "en:remember"), key, foreign = false))
        assertTrue(isBoldLyricToken(token("remembered", "en:remember"), key, foreign = false)) // any form, every repeat
        assertFalse(isBoldLyricToken(token("remember", "en:remember"), key, foreign = true))
        assertFalse(isBoldLyricToken(token("remember"), key, foreign = false)) // same text, no id: never guessed
        assertFalse(isBoldLyricToken(token("night", "en:night"), key, foreign = false))
        assertFalse(isBoldLyricToken(token("remember", "en:remember"), emptySet(), foreign = false))
    }

    @Test fun goldenStudioSampleBoldsKeepAndStepInTheLyrics() {
        val sample = JsonParser.parseString(javaClass.getResourceAsStream("/android-0.1.7-sample.lesson.json")!!
            .readBytes().decodeToString()).asJsonObject
        val highlighted = sample.lessonHighlights()!!.lexemeIds
        assertEquals(setOf("en:keep", "en:step"), highlighted)
        val bold = sample.a("lyrics").flatMap { line ->
            line.a("tokens").filter { isBoldLyricToken(it, highlighted, sample.isForeignLyric(line)) }.map { it.s("surface") }
        }
        assertEquals(listOf("step.", "keep"), bold)
        // A lesson without highlights has no bold words.
        assertNull(golden.lessonHighlights())
    }
}
