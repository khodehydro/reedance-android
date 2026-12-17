package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.a
import com.hydro.reedance.data.obj
import com.hydro.reedance.data.s

/**
 * What the downloaded songs teach, for the account tab's chart and its lists («حساب من»): each kind is a slice of
 * the chart and opens a page with all its items side by side.
 */
enum class CollectionKind(val key: String, val labelFa: String, val labelEn: String) {
    Words("words", "واژه‌ها", "Words"),
    Voices("voices", "ویس‌ها", "Voices"),
    Grammar("grammar", "گرامر", "Grammar"),
    /** Studio 1.0.74 `notes`: culture, colloquial speech, pronunciation… (not grammar). */
    Notes("notes", "نکته‌ها", "Notes"),
    Questions("questions", "سؤال‌ها", "Questions"),
    /** Studio 1.0.74 `sentences`: useful sentences, idioms, expressions, phrasal verbs and slang in one list. */
    Sentences("sentences", "جمله‌ها و اصطلاحات", "Sentences & expressions"),
    /** The song's story (one per song); it left Learn for the chart. */
    Stories("stories", "داستان‌ها", "Stories");

    companion object { fun of(key: String): CollectionKind? = entries.firstOrNull { it.key == key } }
}

/**
 * One item of a list. [title] is what the card shows big (the word, the phrase, the grammar title, the question);
 * [detail] its Persian meaning or note (learning content is always Persian), [json] the lesson object for its sheet.
 */
data class CollectionItem(val kind: CollectionKind, val songId: String, val songTitle: String, val id: String,
    val title: String, val detail: String, val json: JsonObject)

data class LearningCollection(val songs: Int, val items: Map<CollectionKind, List<CollectionItem>>) {
    fun count(kind: CollectionKind): Int = items[kind]?.size ?: 0
    fun of(kind: CollectionKind): List<CollectionItem> = items[kind].orEmpty()
    val total: Int get() = items.values.sumOf { it.size }

    companion object { val Empty = LearningCollection(0, emptyMap()) }
}

/** Every teachable item of one installed song's lesson. Lines sung in another language are left out, like the Library. */
fun lessonCollectionItems(songId: String, songTitle: String, lesson: JsonObject): List<CollectionItem> = buildList {
    val foreign = lesson.foreignLyricIds()
    fun item(kind: CollectionKind, json: JsonObject, id: String, title: String, detail: String) {
        if(title.isNotBlank()) add(CollectionItem(kind, songId, songTitle, id, title.trim(), detail.trim(), json))
    }
    lesson.teachingVocabulary().forEach { word ->
        item(CollectionKind.Words, word, word.s("lexemeId"), word.s("lemma"), word.s("translationFa").ifBlank { word.s("translationEn") })
    }
    lesson.obj("voices").a("boxes").forEach { box -> item(CollectionKind.Voices, box, box.s("id"), box.s("titleFa"), box.s("noteFa")) }
    lesson.a("grammar").forEach { note ->
        item(CollectionKind.Grammar, note, note.s("id"), note.s("titleFa").ifBlank { note.s("titleEn") }, note.s("tagFa").ifBlank { note.s("bodyFa") })
    }
    lesson.a("notes").forEach { note ->
        item(CollectionKind.Notes, note, note.s("id"), note.s("titleFa").ifBlank { note.s("titleEn") }, note.s("bodyFa").ifBlank { note.s("bodyEn") })
    }
    lesson.a("questions").forEach { question ->
        item(CollectionKind.Questions, question, question.s("id"), question.s("promptFa").ifBlank { question.s("promptEn") },
            question.s("skillFa").ifBlank { question.s("skillEn") })
    }
    lesson.a("sentences").filterNot { it.s("lineId") in foreign }.forEach { line ->
        item(CollectionKind.Sentences, line, line.s("id"), line.s("text"), line.s("translationFa").ifBlank { line.s("translationEn") })
    }
    lesson.storyObject()?.let { story -> item(CollectionKind.Stories, story, "story", story.s("title"), storyFirstMeaning(story)) }
}

/** The lesson's story when it has a title and something to read (pages of lines or prose, or one text), like the story page. */
internal fun JsonObject.storyObject(): JsonObject? {
    val story = get("story")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    if(story.s("title").isBlank()) return null
    val pages = story.get("pages")?.takeIf { it.isJsonArray }?.asJsonArray
    val readable = pages?.any { page ->
        (page.isJsonPrimitive && page.asJsonPrimitive.isString && page.asString.isNotBlank()) ||
            (page.isJsonObject && page.asJsonObject.a("lines").any { it.s("text").isNotBlank() })
    } == true || story.s("text").isNotBlank()
    return story.takeIf { readable }
}

/** The Persian meaning of the story's first line, shown under its title on the card (empty for prose stories). */
private fun storyFirstMeaning(story: JsonObject): String {
    // Pages may be prose strings, so read the raw array (JsonObject.a would cast every page to an object).
    val pages = story.get("pages")?.takeIf { it.isJsonArray }?.asJsonArray ?: return ""
    return pages.asSequence()
        .flatMap { page -> if(page.isJsonObject) page.asJsonObject.a("lines").asSequence() else emptySequence() }
        .map { it.s("meaningFa") }.firstOrNull { it.isNotBlank() }.orEmpty()
}

/**
 * The collection of [songs] downloaded songs from their items: a word taught by several songs counts once (the first
 * song, by id order, keeps it); everything else is per song. Kinds keep the [CollectionKind] order.
 */
fun buildLearningCollection(songs: Int, items: List<CollectionItem>, language: String = ""): LearningCollection {
    // The same lemma as Leitner's shared words (normalizedLemma): "Hello", "hello!" and "to love"/"love" count once.
    val seenWords = HashSet<String>()
    val kept = items.filter { item ->
        item.kind != CollectionKind.Words || seenWords.add(normalizedLemma(item.title, language).ifEmpty { item.title.lowercase().trim() })
    }
    val grouped = kept.groupBy { it.kind }
    return LearningCollection(songs, CollectionKind.entries.associateWith { grouped[it].orEmpty() }.filterValues { it.isNotEmpty() })
}

/**
 * The chart's slices: each kind with items gets a sweep proportional to its count, but never less than [minimum]
 * degrees so a small kind stays tappable; the sweeps add up to 360. Empty kinds have no slice.
 */
fun collectionSweeps(counts: List<Pair<CollectionKind, Int>>, minimum: Float = 14f): List<Pair<CollectionKind, Float>> {
    val shown = counts.filter { it.second > 0 }
    if(shown.isEmpty()) return emptyList()
    val floor = minOf(minimum, 360f / shown.size)
    val total = shown.sumOf { it.second }.toFloat()
    var sweeps = shown.map { it.first to 360f * it.second / total }
    // Lift the small slices to the floor and take that room from the others, in proportion.
    repeat(shown.size) {
        val small = sweeps.filter { it.second < floor }
        if(small.isEmpty()) return@repeat
        val need = small.sumOf { (floor - it.second).toDouble() }.toFloat()
        val bigTotal = sweeps.filter { it.second >= floor }.sumOf { it.second.toDouble() }.toFloat()
        if(bigTotal <= 0f) return@repeat
        sweeps = sweeps.map { (kind, sweep) ->
            kind to if(sweep < floor) floor else sweep - need * sweep / bigTotal
        }
    }
    return sweeps
}
