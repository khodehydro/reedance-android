package com.hydro.reedance.domain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/** One card as a song-like lesson, for WordLearningContent, LearningNote, PhraseLearningContent and practice (§9.2). */
internal fun reeViewCardLesson(film: JsonObject, card: JsonObject): JsonObject = JsonObject().apply {
    addProperty("songId", reeViewCardKey(film.s("movieId"), card.s("id")))
    addProperty("targetLanguage", film.s("targetLanguage")); addProperty("locale", film.s("locale"))
    add("lyrics", JsonArray().apply { card.a("lines").forEach { line -> add(JsonObject().apply {
        for(key in listOf("id", "startMs", "endMs", "text", "translationFa", "translationEn", "tokens")) line.get(key)?.let { add(key, it.deepCopy()) }
    }) } })
    for(key in listOf("vocabulary", "grammar", "sentences", "notes", "questions")) add(key, card.get(key)?.deepCopy() ?: JsonArray())
}

/** The whole film for Leitner and the library: vocabulary merged in card order, first lexemeId wins. */
internal fun reeViewReviewLesson(film: JsonObject): JsonObject = JsonObject().apply {
    addProperty("songId", reeViewFilmId(film.s("movieId")))
    addProperty("targetLanguage", film.s("targetLanguage")); addProperty("locale", film.s("locale"))
    val seen = HashSet<String>()
    add("vocabulary", JsonArray().apply { film.a("cards").flatMap { it.a("vocabulary") }.forEach { if(seen.add(it.s("lexemeId"))) add(it.deepCopy()) } })
    add("lyrics", JsonArray()); add("grammar", JsonArray()); add("sentences", JsonArray()); add("notes", JsonArray()); add("questions", JsonArray())
}

/** The first line of [card] whose tokens carry [lexemeId] ("hear the sentence" in the vocabulary tab, §10.5). */
internal fun reeViewLineForLexeme(card: JsonObject, lexemeId: String): JsonObject? =
    card.a("lines").firstOrNull { line -> line.a("tokens").any { it.s("lexemeId") == lexemeId } }

/** The line playing at [positionMs] (subtitle overlay, §10.4): `startMs <= position < endMs`. */
internal fun reeViewLineAt(lines: List<JsonObject>, positionMs: Long): JsonObject? =
    lines.firstOrNull { positionMs >= it.n("startMs") && positionMs < it.n("endMs") }

/** Bookmark item id (§9.3): the lexemeId for words; `card:item` for grammar, sentences (and expressions) and notes. */
internal fun reeViewBookmarkItem(cardId: String, itemId: String) = "$cardId:$itemId"
