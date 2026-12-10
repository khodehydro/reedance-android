package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*

/** Bundled asset with the 42 "504 Essential Words" lessons (English only); see scripts/import_504_words.py. */
internal const val EssentialWordsAsset = "vocab504.json"
internal const val EssentialWordsLanguage = "en"
/** Lesson ids ("songId" of each lesson) — Leitner cards of 504 words carry them like song cards do. */
internal const val EssentialSongPrefix = "504-words-lesson-"
internal fun isEssentialSongId(songId: String): Boolean = songId.startsWith(EssentialSongPrefix)
/** "songId|lexemeId" — a word's key in the Leitner box and in SpellPad. */
internal fun essentialWordKey(songId: String, lexemeId: String) = "$songId|$lexemeId"

/**
 * One lesson of 504 Essential Words. [source] is shaped like a song lesson (`songId`, `lyrics`, `vocabulary`,
 * `questions`, `idioms`, `sentences`), so the regular practice, grading and word cards work with it unchanged.
 */
internal class EssentialLesson(val source: JsonObject) {
    val number: Int = source.n("number").toInt()
    val songId: String = source.s("songId")
    val level: String = source.s("level")
    val words: List<JsonObject> = source.a("vocabulary")
    val sentences: List<JsonObject> = source.a("lyrics")
    val storyTitle: String = source.obj("story").s("title")
    val storyPages: List<List<JsonObject>> =
        source.obj("story").getAsJsonArray("pages")?.map { page -> page.asJsonArray.map { it.asJsonObject } } ?: emptyList()
    /** lexemeIds of the 12 core words: bold and blue wherever they appear in the sentences and the story. */
    val coreIds: Set<String> = words.map { it.s("lexemeId") }.filter(String::isNotBlank).toSet()
    private val cards: Map<String, JsonObject> by lazy {
        (source.a("glossary") + words).filter { it.s("lexemeId").isNotBlank() }.associateBy { it.s("lexemeId") }
    }
    /** True for a token of one of the lesson's core words. */
    fun isCore(token: JsonObject): Boolean = token.s("lexemeId").let { it.isNotEmpty() && it in coreIds }

    /**
     * The card shown when a word of a sentence or the story is tapped: the full card of a core word; otherwise the
     * lesson's glossary entry (or the token's own gloss) with the tapped line as its example.
     */
    fun tokenCard(token: JsonObject, line: JsonObject): JsonObject {
        val id = token.s("lexemeId")
        if(id in coreIds) cards[id]?.let { return it }
        val known = cards[id]
        return JsonObject().apply {
            addProperty("lexemeId", id)
            addProperty("lemma", known?.s("lemma")?.takeIf(String::isNotBlank) ?: tokenWord(token.s("surface")))
            addProperty("translationFa", token.s("translationFa").ifBlank { known?.s("translationFa").orEmpty() })
            for(key in listOf("ipa", "faReading", "partFa", "partEn")) known?.s(key)?.takeIf(String::isNotBlank)?.let { addProperty(key, it) }
            add("example", JsonObject().apply {
                addProperty("text", line.s("text"))
                line.s("translationFa").takeIf(String::isNotBlank)?.let { addProperty("translationFa", it) }
            })
        }
    }

    /** The lesson's questions in the authored order; ones the app cannot show are left out. */
    val questions: List<GymQuestion> by lazy { preparePracticeQuestions(source) }
}

internal class EssentialWordsBook(val lessons: List<EssentialLesson>, val noticeFa: String, val noticeEn: String) {
    val wordCount: Int get() = lessons.sumOf { it.words.size }
    fun lesson(songId: String): EssentialLesson? = lessons.firstOrNull { it.songId == songId }
    /** Lessons grouped by CEFR level, in order (B1 → B2 → C1). */
    val levels: List<Pair<String, List<EssentialLesson>>> get() =
        lessons.groupBy { it.level }.toList()
}

internal fun parseEssentialWords(text: String): EssentialWordsBook {
    val root = JsonParser.parseString(text).asJsonObject
    val lessons = root.a("lessons").map { lesson ->
        // Practice and spelling look up the lesson language like they do for songs.
        if(!lesson.has("targetLanguage")) lesson.addProperty("targetLanguage", EssentialWordsLanguage)
        EssentialLesson(lesson)
    }.filter { it.songId.isNotBlank() }.sortedBy { it.number }
    return EssentialWordsBook(lessons, root.s("noticeFa"), root.s("noticeEn"))
}

/** A token's surface without the punctuation around it: "data." → "data", "“Never" → "Never". */
internal fun tokenWord(surface: String): String =
    surface.trim().trim { !it.isLetterOrDigit() }.ifBlank { surface.trim() }

/** "504 · Lesson 07" — shown as the word's source in SpellPad. */
internal fun essentialLessonLabel(number: Int): String = "504 · Lesson %02d".format(number)

/** The lesson's 12 core words for SpellPad, keyed `songId|lexemeId` like song key words. */
internal fun EssentialLesson.spellingWords(): List<SpellingWord> = words.mapNotNull { card ->
    val word = spellingText(card.s("lemma")) ?: return@mapNotNull null
    val id = card.s("lexemeId").ifBlank { "en:" + word.lowercase() }
    SpellingWord(songId, id, word, card.s("translationFa").trim(), card.s("translationEn").trim(), essentialLessonLabel(number))
}

internal fun EssentialWordsBook.spellingWords(): List<SpellingWord> = lessons.flatMap { it.spellingWords() }

/** Best score per lesson, stored as `songId=correct/total;…` (device-local). */
internal fun decodeEssentialScores(raw: String?): Map<String, Pair<Int, Int>> =
    raw.orEmpty().split(';').mapNotNull { entry ->
        val (id, score) = entry.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        val (correct, total) = score.split('/').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 } ?: return@mapNotNull null
        if(id.isBlank() || total <= 0) null else id to (correct.coerceIn(0, total) to total)
    }.toMap()

internal fun encodeEssentialScores(scores: Map<String, Pair<Int, Int>>): String =
    scores.entries.sortedBy { it.key }.joinToString(";") { (id, s) -> "$id=${s.first}/${s.second}" }

/** Keeps the better result; a tie on correct answers keeps the newer total. */
internal fun Map<String, Pair<Int, Int>>.withEssentialScore(songId: String, correct: Int, total: Int): Map<String, Pair<Int, Int>> {
    if(total <= 0) return this
    val old = this[songId]
    return if(old != null && old.first > correct) this else this + (songId to (correct to total))
}
