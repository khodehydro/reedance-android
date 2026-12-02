package com.hydro.reedance.domain

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*

/** One graded answer, as stored for a resumable song practice session. */
internal data class SavedGrade(val answer: List<String>, val correct: Boolean, val missed: Set<String> = emptySet())

/**
 * Where a learner left a song's practice: the question order they were given, how many they finished,
 * their graded answers, and a graded-but-not-yet-continued answer on the current question ([pending]).
 */
internal data class PracticeProgress(val order: List<String>, val index: Int, val grades: List<SavedGrade>,
    val pending: SavedGrade? = null)

private fun SavedGrade.json() = JsonObject().apply {
    add("answer", JsonArray().apply { answer.forEach(::add) })
    addProperty("correct", correct)
    add("missed", JsonArray().apply { missed.forEach(::add) })
}

private fun JsonObject.savedGrade(): SavedGrade? {
    if(!has("correct")) return null
    return SavedGrade(strings("answer"), get("correct").asBoolean, strings("missed").toSet())
}

internal fun PracticeProgress.toJson(): String = JsonObject().apply {
    addProperty("version", 1)
    add("order", JsonArray().apply { order.forEach(::add) })
    addProperty("index", index)
    add("grades", JsonArray().apply { grades.forEach { add(it.json()) } })
    pending?.let { add("pending", it.json()) }
}.toString()

/** Unreadable or partial records are ignored, so a corrupt entry simply starts a fresh session. */
internal fun practiceProgressFrom(text: String?): PracticeProgress? {
    if(text.isNullOrBlank()) return null
    return try {
        val json = JsonParser.parseString(text).asJsonObject
        if(json.n("version") != 1L) return null
        val grades = json.a("grades").map { it.savedGrade() ?: return null }
        val pending = if(json.has("pending")) json.obj("pending").savedGrade() ?: return null else null
        PracticeProgress(json.strings("order"), json.n("index", -1).toInt(), grades, pending)
    } catch(_: Exception) { null }
}

/**
 * Reapply a saved session only when it still describes exactly the questions available now (same IDs,
 * consistent counts). Otherwise the fresh order is kept and the saved progress dropped.
 */
internal fun restorePracticeOrder(fresh: List<GymQuestion>, saved: PracticeProgress?): Pair<List<GymQuestion>, PracticeProgress?> {
    if(saved == null) return fresh to null
    val byId = fresh.associateBy { it.question.s("id") }
    val valid = byId.size == fresh.size && saved.order.size == fresh.size && saved.order.toSet() == byId.keys &&
        saved.index in 0 until fresh.size && saved.grades.size == saved.index
    if(!valid) return fresh to null
    return saved.order.map(byId::getValue) to saved
}
