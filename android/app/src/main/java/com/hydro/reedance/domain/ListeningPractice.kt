package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import kotlin.random.Random

/**
 * A listening question's clip (ANDROID_PACKS_HANDOFF_FA.md §B7.1). It comes from the pack only: a `choice`, `order`
 * or `typing` question with `listen { lineIds, startMs, endMs }`; the installer has checked the times against the
 * lyrics (§B4), so they are played as they are. The app makes no listening question of its own.
 */
internal data class ListeningClip(
    val startMs: Long,
    val endMs: Long,
    /** The text heard (the listen lines, joined): shown after the answer, never before. */
    val heardText: String,
    /** Persian pieces (`chunksLanguage: "fa"`): the learner builds the meaning of [heardText]. */
    val persianPieces: Boolean,
)

/** A question's listen block, already validated at install (§B4): times are used as they are. */
internal fun listeningClipOf(question: JsonObject, lesson: JsonObject): ListeningClip? {
    val listen = question.get("listen")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    val ids = listen.strings("lineIds")
    val byId = lesson.a("lyrics").associateBy { it.s("id") }
    return ListeningClip(
        startMs = listen.n("startMs"),
        endMs = listen.n("endMs"),
        heardText = ids.mapNotNull { byId[it]?.s("text")?.trim() }.joinToString(" "),
        persianPieces = question.s("chunksLanguage") == "fa",
    )
}

/** Wrong pieces of an order question (any order question, listening or not): id → text. */
internal fun JsonObject.extraChunks(): Map<String, String> = a("extraChunks").associate { it.s("id") to it.s("text") }

/** [count] items taken evenly across [items] (beginning, middle and end of the song), in order. */
internal fun <T> evenlySpread(items: List<T>, count: Int): List<T> {
    if (count <= 0) return emptyList()
    if (items.size <= count) return items
    return List(count) { items[((it + .5) * items.size / count).toInt()] }
}

/**
 * Authored questions in a shuffled order, with the listening questions dealt evenly between them
 * (never first, never two in a row while other questions remain) so the practice keeps changing pace.
 */
internal fun mixPracticeQuestions(authored: List<GymQuestion>, listening: List<GymQuestion>, random: Random = Random.Default): List<GymQuestion> {
    val others = authored.shuffled(random)
    val clips = listening.shuffled(random)
    if (others.isEmpty() || clips.isEmpty()) return others + clips
    // Listening question i goes after slot[i] authored questions; slots are distinct and >= 1 when possible.
    val gap = others.size.toDouble() / (clips.size + 1)
    val slots = IntArray(clips.size)
    for (i in clips.indices) {
        val jitter = if (gap >= 3) random.nextInt(-1, 2) else 0
        val ideal = ((i + 1) * gap).toInt() + jitter
        val low = if (i == 0) 1 else slots[i - 1] + 1
        slots[i] = ideal.coerceAtLeast(low).coerceAtMost(others.size)
    }
    return buildList {
        var next = 0
        others.forEachIndexed { taken, question ->
            add(question)
            while (next < clips.size && slots[next] == taken + 1) add(clips[next++])
        }
        while (next < clips.size) add(clips[next++])
    }
}

/** Q5: all pieces shuffled with the question id as the seed; never the solved order. */
internal fun orderPieces(q: JsonObject): List<String> {
    val right = q.a("chunks").map { it.s("id") }
    val extra = q.a("extraChunks").map { it.s("id") }
    if (extra.isEmpty()) return practiceOptionOrder(q) // presentationOrder or the current rule
    val shuffled = (right + extra).shuffled(java.util.Random(q.s("id").hashCode().toLong()))
    // The right pieces must not read in their solved order (wrong pieces between them don't hide it): move the first
    // right piece to the end. Chunks are 2 or more (schema), so that breaks the order.
    return if (shuffled.filter { it in right } == right) shuffled - right.first() + right.first() else shuffled
}

/** Identical visible pieces are interchangeable; a wrong piece is never part of the answer. */
internal fun gradeOrderWithExtras(q: JsonObject, answer: List<String>): Grade {
    val chunks = q.a("chunks")
    val byId = (chunks + q.a("extraChunks")).associate { it.s("id") to it.s("text") }
    val correct = answer.size == chunks.size && answer.distinct().size == answer.size &&
        answer.map { byId[it] } == chunks.map { it.s("text") }
    return Grade(correct, emptySet())
}
