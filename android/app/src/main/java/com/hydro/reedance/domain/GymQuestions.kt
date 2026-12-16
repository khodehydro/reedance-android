package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import kotlin.random.Random

internal data class PracticeKey(val songId: String, val questionId: String)
/**
 * One question of a round. [orderMeaningFa]: the Persian meaning shown with an order question before the answer
 * (not for a listening one: it would give the heard sentence away); [meaningAfter]: the meaning for the answer card.
 */
internal data class GymQuestion(val question: JsonObject, val source: JsonObject, val orderMeaningFa: String? = null,
    val listening: ListeningClip? = null, val meaningAfter: String? = null) {
    val key = PracticeKey(source.s("songId"), question.s("id"))
}

/**
 * The pack's questions exactly as authored (ANDROID_PACKS_HANDOFF_FA.md §B7.2): listening clips from `listen`,
 * Persian pieces from `chunksLanguage: "fa"`, the meaning of an order question only from its own `translationFa`.
 * Nothing is generated or guessed.
 */
internal fun preparePracticeQuestions(source: JsonObject): List<GymQuestion> {
    val foreignLines = source.foreignLyricIds()
    val foreignWords = source.foreignOnlyLexemes()
    return source.a("questions").mapNotNull { question ->
        if(question.s("lineId") in foreignLines || question.strings("relatedLexemeIds").any { it in foreignWords } ||
            question.a("pairs").any { it.s("lexemeId") in foreignWords }) return@mapNotNull null
        if(!usablePracticeQuestion(question)) return@mapNotNull null
        val clip = listeningClipOf(question, source)
        // A song pack always has it (§B4 rule 7); a ReeView card's order question may not: then no meaning is shown.
        val meaning = if(question.s("type") != "order" || question.s("chunksLanguage") == "fa") null
            else question.s("translationFa").trim().ifEmpty { null }
        // A listening order question hides the meaning until the answer (it is shown with the heard text).
        GymQuestion(question, source, orderMeaningFa = meaning.takeIf { clip == null }, listening = clip, meaningAfter = meaning)
    }.distinctBy { it.key }
}

private enum class GymQuestionType { LISTENING_ORIGINAL, LISTENING_PERSIAN, CHOICE, ORDER, MATCH, TYPING, SPEAK }

private fun GymQuestion.typeForRound(): GymQuestionType? = when {
    listening?.persianPieces == true -> GymQuestionType.LISTENING_PERSIAN
    listening != null -> GymQuestionType.LISTENING_ORIGINAL
    else -> when (question.s("type")) {
        "choice" -> GymQuestionType.CHOICE
        "order" -> GymQuestionType.ORDER
        "match" -> GymQuestionType.MATCH
        "typing" -> GymQuestionType.TYPING
        "speak" -> GymQuestionType.SPEAK
        else -> null
    }
}

/** One question per available type, preferring unanswered questions and then the oldest answers. */
internal fun selectGymRound(
    candidates: List<GymQuestion>, history: Map<PracticeKey, Long>, random: Random = Random.Default
): List<GymQuestion> {
    val picked = candidates.distinctBy { it.key }.groupBy(GymQuestion::typeForRound)
        .filterKeys { it != null }.values.map { entries ->
            val oldest = entries.minOfWith(nullsFirst(naturalOrder<Long>())) { history[it.key] }
            entries.filter { history[it.key] == oldest }.random(random)
        }
    // Presentation has no fixed type sequence. Prefer switching songs where possible.
    val songs = picked.shuffled(random).groupBy { it.key.songId }
        .mapValues { (_, entries) -> entries.toMutableList() }.toMutableMap()
    return buildList {
        while (songs.isNotEmpty()) {
            val choices = songs.keys.filter { it != lastOrNull()?.key?.songId }.ifEmpty { songs.keys.toList() }
            val song = choices.random(random)
            val entries = songs.getValue(song)
            add(entries.removeAt(entries.lastIndex))
            if (entries.isEmpty()) songs.remove(song)
        }
    }
}
