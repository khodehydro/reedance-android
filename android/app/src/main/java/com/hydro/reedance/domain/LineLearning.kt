package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import java.util.Locale

/**
 * What a lyric line teaches («یادگیری این خط», docs/interop/LINE_LEARNING_SHEET_FA.md; desktop src/shared/lineLearning.ts):
 * its four tabs, grammar | notes | sentences & expressions | words. Studio 1.0.74: idioms are `sentences` items (`kind`)
 * and `notes` are the points that are not grammar.
 */
internal data class LineLearning(val grammar: List<JsonObject>, val notes: List<JsonObject>, val sentences: List<JsonObject>,
    val words: List<JsonObject>) {
    /** The tab the sheet opens on: the first that has something, grammar → notes → sentences → words. */
    val firstTab: Int get() = when {
        grammar.isNotEmpty() -> 0
        notes.isNotEmpty() -> 1
        sentences.isNotEmpty() -> 2
        else -> 3
    }
}

private val linePunctuation = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private fun lineKey(text: String, locale: Locale) = linePunctuation.replace(text.lowercase(locale), " ").trim()

internal fun lineLearning(lesson: JsonObject, line: JsonObject, access: LessonAccess): LineLearning {
    if(lesson.isForeignLyric(line)) return LineLearning(emptyList(), emptyList(), emptyList(), emptyList())
    val locale = Locale.forLanguageTag(lesson.s("locale"))
    val text = lineKey(line.s("text"), locale)
    val id = line.s("id")
    fun matchesLine(example: String) = text.isNotEmpty() && lineKey(example, locale) == text
    val grammar = lesson.a("grammar").take(access.limit("grammar"))
        .filter { id in it.strings("lineIds") || matchesLine(it.obj("example").s("text")) }
    // A note names its lines (`lineIds`); one without them is about the whole song and only in the Notes tab.
    val notes = lesson.a("notes").take(access.limit("notes")).filter { id in it.strings("lineIds") }
    val sentences = lesson.a("sentences").take(access.limit("sentences")).filter { item ->
        val reference = item.s("lineId")
        if(reference.isNotBlank()) reference == id else matchesLine(item.s("text"))
    }
    val vocabulary = lesson.teachingVocabulary().take(access.limit("vocabulary")).associateBy { it.s("lexemeId") }
    val words = line.a("tokens").mapNotNull { token ->
        val lexeme = token.s("lexemeId")
        vocabulary[lexeme] ?: if(access.locked && lexeme.isNotBlank()) null else JsonObject().apply {
            addProperty("lemma", token.s("surface"))
            addProperty("translationFa", token.s("translationFa"))
            addProperty("translationEn", token.s("translationEn"))
        }
    }.distinctBy { word -> word.s("lexemeId").ifBlank { lineKey(word.s("lemma"), locale) + ":" + word.s("translationFa") } }
    return LineLearning(grammar, notes, sentences, words)
}
