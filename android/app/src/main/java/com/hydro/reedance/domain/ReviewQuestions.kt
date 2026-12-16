package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*

/** Structural checks only: linguistic correctness still depends on the authored package. */
fun usablePracticeQuestion(q: JsonObject): Boolean {
    if(q.s("id").isBlank() || q.s("promptFa").isBlank()) return false
    fun validIds(rows: List<JsonObject>) = rows.all { it.s("id").isNotBlank() } && rows.map { it.s("id") }.distinct().size == rows.size
    return when(q.s("type")) {
        "choice" -> {
            val options = q.a("options")
            val correct = options.singleOrNull { it.s("id") == q.s("correctId") }
            options.size >= 2 && validIds(options) && options.all { it.s("fa").isNotBlank() } && correct != null &&
                options.count { normalizeAnswer(it.s("fa"), "fa") == normalizeAnswer(correct.s("fa"), "fa") } == 1
        }
        "typing" -> q.strings("accepted").isNotEmpty() && q.strings("accepted").all { it.isNotBlank() } &&
            (q.s("context").isBlank() && q.s("translationFa").isNotBlank() ||
                Regex("_{2,}").findAll(q.s("context")).count() == 1)
        "order" -> {
            val chunks = q.a("chunks")
            val order = q.strings("presentationOrder")
            // Wrong pieces (ANDROID_PACKS_HANDOFF_FA.md §B7.2; checked at install, §B4 rule 6): ids of their own and
            // no presentationOrder with them.
            val extra = q.a("extraChunks")
            chunks.size >= 2 && validIds(chunks) && chunks.all { it.s("text").isNotBlank() } &&
                (order.isEmpty() || order.size == chunks.size && order.toSet() == chunks.map { it.s("id") }.toSet()) &&
                (extra.isEmpty() || order.isEmpty() && validIds(chunks + extra) && extra.all { it.s("text").isNotBlank() })
        }
        "match" -> {
            val pairs = q.a("pairs")
            val order = q.strings("meaningOrder")
            pairs.size >= 2 && validIds(pairs) && pairs.all { it.s("text").isNotBlank() && it.s("fa").isNotBlank() } &&
                (order.isEmpty() || order.size == pairs.size && order.toSet() == pairs.map { it.s("id") }.toSet())
        }
        // Offline speaking: something to say (the microphone UI handles a phone with no recogniser).
        "speak" -> speakTargets(q).all { speechWords(it).isNotEmpty() }
        else -> false
    }
}
