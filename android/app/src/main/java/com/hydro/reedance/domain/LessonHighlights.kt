package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/**
 * One entry of a song's `highlights` (Studio 1.0.26), resolved to its card.
 * [type] is the lesson section (`vocabulary`, `grammar`, `idioms`, `sentences`), the same name that
 * bookmarks, card audio and [LessonAccess.limit] use. [sourceIndex] is the card's place in the list its
 * own tab shows, so preview locking is judged exactly as in that tab, never by its rank among highlights.
 */
internal data class HighlightItem(val type: String, val id: String, val card: JsonObject,
    val reasonFa: String, val reasonEn: String, val sourceIndex: Int) {
    /** Open in the preview when the card is open in its own tab. */
    fun unlocked(access: LessonAccess): Boolean = sourceIndex < access.limit(type)
}

internal data class LessonHighlights(val vocabulary: List<HighlightItem>, val grammar: List<HighlightItem>,
    val idioms: List<HighlightItem>, val sentences: List<HighlightItem>) {
    val isEmpty: Boolean get() = vocabulary.isEmpty() && grammar.isEmpty() && idioms.isEmpty() && sentences.isEmpty()
    val lexemeIds: Set<String> get() = vocabulary.map { it.id }.toSet()
    val phrases: List<HighlightItem> get() = idioms + sentences
    val count: Int get() = vocabulary.size + grammar.size + idioms.size + sentences.size
}

/**
 * The lesson's `highlights`, in the order the studio wrote them (the recommended learning order).
 * Words come from [teachingVocabulary] and phrases skip lines in another language, as in their tabs;
 * a reference whose card is not shown there is dropped. `null` when nothing is left (or no field).
 */
internal fun JsonObject.lessonHighlights(): LessonHighlights? {
    if(!has("highlights") || !get("highlights").isJsonObject) return null
    val highlights = obj("highlights")
    val foreignIds = foreignLyricIds()
    fun resolve(list: String, field: String, cards: List<JsonObject>, key: String): List<HighlightItem> {
        val index = cards.withIndex().associate { (position, card) -> card.s(key) to position }
        val seen = hashSetOf<String>()
        return highlights.a(list).mapNotNull { entry ->
            val id = entry.s(field)
            val position = index[id] ?: return@mapNotNull null
            if(!seen.add(id)) return@mapNotNull null
            HighlightItem(list, id, cards[position], entry.s("reasonFa").trim(), entry.s("reasonEn").trim(), position)
        }
    }
    val result = LessonHighlights(
        vocabulary = resolve("vocabulary", "lexemeId", teachingVocabulary(), "lexemeId"),
        grammar = resolve("grammar", "grammarId", a("grammar"), "id"),
        idioms = resolve("idioms", "idiomId", a("idioms").filterNot { it.s("lineId") in foreignIds }, "id"),
        sentences = resolve("sentences", "sentenceId", a("sentences").filterNot { it.s("lineId") in foreignIds }, "id"),
    )
    return result.takeUnless { it.isEmpty }
}

/** The reason in the interface language, or the other language when only one was written. */
internal fun HighlightItem.reason(fa: Boolean): String = if(fa) reasonFa.ifBlank { reasonEn } else reasonEn.ifBlank { reasonFa }

/**
 * Studio 1.0.29 lyric rule: a token is drawn bold ⇔ it has a `lexemeId`, that id is in `highlights.vocabulary`
 * ([highlighted], e.g. [LessonHighlights.lexemeIds]) and its line is in the song's language. Every repeat and
 * inflected form with the same id is bold; the text (`surface`) is never compared.
 */
internal fun isBoldLyricToken(token: JsonObject, highlighted: Set<String>, foreign: Boolean): Boolean {
    if(foreign || highlighted.isEmpty()) return false
    val id = token.s("lexemeId")
    return id.isNotEmpty() && id in highlighted
}
