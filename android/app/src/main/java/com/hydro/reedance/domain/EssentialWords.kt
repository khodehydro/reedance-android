package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*

/** Bundled asset with the 42 "504 Essential Words" lessons (English only); see scripts/import_504_words.py. */
internal const val EssentialWordsAsset = "vocab504.json"
internal const val EssentialWordsLanguage = "en"
/** Lesson ids ("songId" of each lesson) — Leitner cards of 504 words carry them like song cards do. */
internal const val EssentialSongPrefix = "504-words-lesson-"

/**
 * The bundled English word books of Learn: 504 Essential Words (one asset) and 1100 Words You Need to Know
 * (an index plus one file per lesson, see scripts/import_1100_words.py). Their lessons work alike everywhere:
 * the lesson screens, SpellPad and the Leitner box (cards carry the lesson id as their songId).
 */
internal enum class VocabBook(val key: String, val songPrefix: String, val wordsPerLesson: Int) {
    E504("504", EssentialSongPrefix, 12),
    E1100("1100", "en-1100-words-", 5),
    /** 4000 Essential English Words, Books 1–6: 30 units of 20 words each (see scripts/import_4000_words.py). */
    E4000B1("4000-1", "en-4000-book1-", 20),
    E4000B2("4000-2", "en-4000-book2-", 20),
    E4000B3("4000-3", "en-4000-book3-", 20),
    E4000B4("4000-4", "en-4000-book4-", 20),
    E4000B5("4000-5", "en-4000-book5-", 20),
    E4000B6("4000-6", "en-4000-book6-", 20);
    fun owns(songId: String): Boolean = songId.startsWith(songPrefix)
}
internal const val Words1100Folder = "vocab1100"
internal const val Words1100Index = "$Words1100Folder/index.json"
private val words1100Id = Regex("en-1100-words-w\\d{2}-d\\d")
/** Asset of one 1100 lesson, or null for anything that is not a well-formed lesson id. */
internal fun words1100Asset(songId: String): String? = if(words1100Id.matches(songId)) "$Words1100Folder/$songId.json" else null
internal const val Words4000Book1Folder = "vocab4000/book1"
internal const val Words4000Book1Index = "$Words4000Book1Folder/index.json"
private val words4000Book1Id = Regex("en-4000-book1-u\\d{2}")
internal const val Words4000Book2Folder = "vocab4000/book2"
internal const val Words4000Book2Index = "$Words4000Book2Folder/index.json"
private val words4000Book2Id = Regex("en-4000-book2-u\\d{2}")
internal const val Words4000Book3Folder = "vocab4000/book3"
internal const val Words4000Book3Index = "$Words4000Book3Folder/index.json"
private val words4000Book3Id = Regex("en-4000-book3-u\\d{2}")
internal const val Words4000Book4Folder = "vocab4000/book4"
internal const val Words4000Book4Index = "$Words4000Book4Folder/index.json"
private val words4000Book4Id = Regex("en-4000-book4-u\\d{2}")
internal const val Words4000Book5Folder = "vocab4000/book5"
internal const val Words4000Book5Index = "$Words4000Book5Folder/index.json"
private val words4000Book5Id = Regex("en-4000-book5-u\\d{2}")
internal const val Words4000Book6Folder = "vocab4000/book6"
internal const val Words4000Book6Index = "$Words4000Book6Folder/index.json"
private val words4000Book6Id = Regex("en-4000-book6-u\\d{2}")
/** Asset of one lesson of a book stored as one file per lesson (1100, 4000), or null for anything else. */
internal fun vocabLessonAsset(songId: String): String? = when {
    words1100Id.matches(songId) -> "$Words1100Folder/$songId.json"
    words4000Book1Id.matches(songId) -> "$Words4000Book1Folder/$songId.json"
    words4000Book2Id.matches(songId) -> "$Words4000Book2Folder/$songId.json"
    words4000Book3Id.matches(songId) -> "$Words4000Book3Folder/$songId.json"
    words4000Book4Id.matches(songId) -> "$Words4000Book4Folder/$songId.json"
    words4000Book5Id.matches(songId) -> "$Words4000Book5Folder/$songId.json"
    words4000Book6Id.matches(songId) -> "$Words4000Book6Folder/$songId.json"
    else -> null
}
internal fun vocabBookOf(songId: String): VocabBook? = VocabBook.entries.firstOrNull { it.owns(songId) }
internal fun isEssentialSongId(songId: String): Boolean = vocabBookOf(songId) != null
/** "songId|lexemeId" — a word's key in the Leitner box and in SpellPad. */
internal fun essentialWordKey(songId: String, lexemeId: String) = "$songId|$lexemeId"

/**
 * One lesson of 504 Essential Words. [source] is shaped like a song lesson (`songId`, `lyrics`, `vocabulary`,
 * `questions`, `sentences` with their `kind`), so the regular practice, grading and word cards work with it unchanged.
 */
internal class EssentialLesson(val source: JsonObject) {
    init { addOrderMeanings(source) }
    val number: Int = source.n("number").toInt()
    /** 1100 Words: the book's week (1–46) and day (1–4); 0 for 504. */
    val week: Int = source.n("week").toInt()
    val day: Int = source.n("day").toInt()
    /** 4000 Words: the unit's theme ("The Amalfi Coast"); blank for the other books. */
    val topic: String = source.s("topic")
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
/** "1100 · Week 03 · Day 2". */
internal fun words1100LessonLabel(week: Int, day: Int): String = "1100 · Week %02d · Day %d".format(week, day)
/** "4000 · Book 1 · Unit 07". */
internal fun words4000LessonLabel(book: Int, unit: Int): String = "4000 · Book %d · Unit %02d".format(book, unit)
/** A lesson's source label in SpellPad, for any book. */
internal fun vocabLessonLabel(book: VocabBook?, number: Int, week: Int, day: Int): String = when(book) {
    VocabBook.E1100 -> words1100LessonLabel(week, day)
    VocabBook.E4000B1 -> words4000LessonLabel(1, number)
    VocabBook.E4000B2 -> words4000LessonLabel(2, number)
    VocabBook.E4000B3 -> words4000LessonLabel(3, number)
    VocabBook.E4000B4 -> words4000LessonLabel(4, number)
    VocabBook.E4000B5 -> words4000LessonLabel(5, number)
    VocabBook.E4000B6 -> words4000LessonLabel(6, number)
    VocabBook.E504, null -> essentialLessonLabel(number)
}

private fun spellingWord(songId: String, card: JsonObject, label: String): SpellingWord? {
    val word = spellingText(card.s("lemma")) ?: return null
    val id = card.s("lexemeId").ifBlank { "en:" + word.lowercase() }
    return SpellingWord(songId, id, word, card.s("translationFa").trim(), card.s("translationEn").trim(), label)
}

/** The lesson's core words for SpellPad, keyed `songId|lexemeId` like song key words. */
internal fun EssentialLesson.spellingWords(): List<SpellingWord> {
    val label = vocabLessonLabel(vocabBookOf(songId), number, week, day)
    return words.mapNotNull { spellingWord(songId, it, label) }
}

internal fun EssentialWordsBook.spellingWords(): List<SpellingWord> = lessons.flatMap { it.spellingWords() }

/** A lesson in a book's list: enough for the list and SpellPad without loading the lesson itself. */
internal class VocabLessonInfo(val number: Int, val week: Int, val day: Int, val songId: String, val level: String,
    val storyTitle: String, val words: List<JsonObject>)

/** A book's lesson list (lessons are opened one at a time with VocabStore.lesson). */
internal class VocabCatalog(val book: VocabBook, val lessons: List<VocabLessonInfo>, val noticeFa: String, val noticeEn: String) {
    val wordCount: Int get() = lessons.sumOf { it.words.size }
    fun info(songId: String): VocabLessonInfo? = lessons.firstOrNull { it.songId == songId }
    fun next(info: VocabLessonInfo): VocabLessonInfo? = lessons.firstOrNull { it.number == info.number + 1 }
    /** Lessons grouped by CEFR level, in order. */
    val levels: List<Pair<String, List<VocabLessonInfo>>> get() = lessons.groupBy { it.level }.toList()
    fun spellingWords(): List<SpellingWord> = lessons.flatMap { info ->
        val label = vocabLessonLabel(book, info.number, info.week, info.day)
        info.words.mapNotNull { spellingWord(info.songId, it, label) }
    }
}

internal fun EssentialWordsBook.catalog(): VocabCatalog = VocabCatalog(VocabBook.E504,
    lessons.map { VocabLessonInfo(it.number, 0, 0, it.songId, it.level, it.storyTitle, it.words) }, noticeFa, noticeEn)

/** The 1100 Words index (`vocab1100/index.json`). */
internal fun parseWords1100Index(text: String): VocabCatalog {
    val root = JsonParser.parseString(text).asJsonObject
    val lessons = root.a("lessons").map { l ->
        VocabLessonInfo(l.n("number").toInt(), l.n("week").toInt(), l.n("day").toInt(), l.s("songId"), l.s("level"),
            l.s("storyTitle"), l.a("words"))
    }.filter { VocabBook.E1100.owns(it.songId) }.sortedBy { it.number }
    return VocabCatalog(VocabBook.E1100, lessons, root.s("noticeFa"), root.s("noticeEn"))
}

/** A 4000 Words book index (`vocab4000/bookN/index.json`): its units, numbered 1–30. */
internal fun parseWords4000Index(text: String, book: VocabBook): VocabCatalog {
    val root = JsonParser.parseString(text).asJsonObject
    val lessons = root.a("lessons").map { l ->
        VocabLessonInfo(l.n("number").toInt(), 0, 0, l.s("songId"), l.s("level"), l.s("storyTitle"), l.a("words"))
    }.filter { book.owns(it.songId) }.sortedBy { it.number }
    return VocabCatalog(book, lessons, root.s("noticeFa"), root.s("noticeEn"))
}

/** One 1100 / 4000 lesson file (`vocab1100/<songId>.json`), shaped like a 504 lesson. */
internal fun parseVocabLesson(text: String): EssentialLesson {
    val lesson = JsonParser.parseString(text).asJsonObject
    if(!lesson.has("targetLanguage")) lesson.addProperty("targetLanguage", EssentialWordsLanguage)
    return EssentialLesson(lesson)
}

/** Best score per lesson, stored as `songId=correct/total;…` (device-local). */
internal fun decodeEssentialScores(raw: String?): Map<String, Pair<Int, Int>> =
    raw.orEmpty().split(';').mapNotNull { entry ->
        val (id, score) = entry.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        val (correct, total) = score.split('/').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 } ?: return@mapNotNull null
        if(id.isBlank() || total <= 0) null else id to (correct.coerceIn(0, total) to total)
    }.toMap()

internal fun encodeEssentialScores(scores: Map<String, Pair<Int, Int>>): String =
    scores.entries.sortedBy { it.key }.joinToString(";") { (id, s) -> "$id=${s.first}/${s.second}" }

/** A lesson in the 504 / 1100 lists: green once its practice is passed, orange when finished below the bar. */
internal enum class LessonStatus { NEW, PARTIAL, DONE }
/** Share of right answers that completes a lesson (12 of 15). */
internal const val LessonPassPercent = 80
/** Right answers needed out of [total] to complete a lesson. */
internal fun lessonPassCount(total: Int): Int = (total * LessonPassPercent + 99) / 100
/** From the lesson's best practice score (saved only when a practice round is finished). */
internal fun essentialLessonStatus(score: Pair<Int, Int>?): LessonStatus = when {
    score == null || score.second <= 0 -> LessonStatus.NEW
    score.first >= lessonPassCount(score.second) -> LessonStatus.DONE
    else -> LessonStatus.PARTIAL
}

/** Keeps the better result; a tie on correct answers keeps the newer total. */
internal fun Map<String, Pair<Int, Int>>.withEssentialScore(songId: String, correct: Int, total: Int): Map<String, Pair<Int, Int>> {
    if(total <= 0) return this
    val old = this[songId]
    return if(old != null && old.first > correct) this else this + (songId to (correct to total))
}

private val sentenceSpace = Regex("[\\s\\p{Z}]+")
private fun sentenceKey(text: String): String = normalizeAnswer(text.replace(sentenceSpace, " "))

/**
 * The bundled word books' order questions carry no `translationFa`: like the Studio's export (a song pack's order
 * question always has it, ANDROID_PACKS_HANDOFF_FA.md §B4 rule 7), it is copied once from the lesson's sentence or
 * word example whose text is exactly the built sentence. Never guessed; a question without an exact match keeps none.
 */
private fun addOrderMeanings(lesson: JsonObject) {
    val candidates by lazy { lesson.a("lyrics") + lesson.a("sentences") + lesson.a("vocabulary").map { it.obj("example") } }
    lesson.a("questions").filter { it.s("type") == "order" && it.s("translationFa").isBlank() && it.s("chunksLanguage") != "fa" }.forEach { q ->
        val sentence = sentenceKey(q.a("chunks").joinToString(" ") { it.s("text") })
        if(sentence.isBlank()) return@forEach
        candidates.firstOrNull { sentenceKey(it.s("text")) == sentence && it.s("translationFa").isNotBlank() }
            ?.let { q.addProperty("translationFa", it.s("translationFa").trim()) }
    }
}
