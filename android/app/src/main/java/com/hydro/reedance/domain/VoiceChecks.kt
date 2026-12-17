package com.hydro.reedance.domain

import kotlin.random.Random

/*
 * The questions of a teacher-voice box (docs/interop/SONG_VOICES_FA.md §4.4 and §6): the six types, an answer, its
 * grade and the texts the result card shows. Pure Kotlin, so every type is unit-tested without a device. The rules
 * are Studio's `src/shared/voiceAnswer.ts` (evaluateVoiceAnswer, normalizeVoiceAnswer, shuffleNotIdentity).
 */

data class VoiceOption(val id: String, val text: String)
data class VoiceMatchPair(val id: String, val left: String, val right: String)
data class VoiceOrderChunk(val id: String, val text: String)

/** One question of a box, as lesson.json writes it (`voices.boxes[].checks[]`). */
sealed class VoiceCheckType {
    abstract val type: String
    abstract val questionFa: String
    abstract val explainFa: String
    data class Choice(override val questionFa: String, override val explainFa: String,
        val options: List<VoiceOption>, val correctId: String): VoiceCheckType() { override val type get() = "choice" }
    /** [lineId]: the lyric line it plays from the song. */
    data class Listen(override val questionFa: String, override val explainFa: String,
        val lineId: String, val options: List<VoiceOption>, val correctId: String): VoiceCheckType() { override val type get() = "listen" }
    data class TrueFalse(override val questionFa: String, override val explainFa: String,
        val statement: String, val answer: Boolean): VoiceCheckType() { override val type get() = "truefalse" }
    data class Blank(override val questionFa: String, override val explainFa: String,
        val text: String, val answers: List<String>, val options: List<String>?): VoiceCheckType() { override val type get() = "blank" }
    data class Match(override val questionFa: String, override val explainFa: String,
        val pairs: List<VoiceMatchPair>): VoiceCheckType() { override val type get() = "match" }
    data class Order(override val questionFa: String, override val explainFa: String,
        val chunks: List<VoiceOrderChunk>): VoiceCheckType() { override val type get() = "order" }
}

sealed class VoiceAnswer {
    /** «نمی‌دونم». */
    data object DontKnow: VoiceAnswer()
    /** choice / listen option id. */
    data class Option(val id: String): VoiceAnswer()
    data class TrueFalse(val value: Boolean): VoiceAnswer()
    /** blank: the picked option or the typed text. */
    data class Text(val value: String): VoiceAnswer()
    /** match: left pair id → the pair id whose right side was chosen. */
    data class Pairs(val chosen: Map<String, String>): VoiceAnswer()
    /** order: chunk ids in the learner's order. */
    data class Sequence(val ids: List<String>): VoiceAnswer()
}

data class VoiceGrade(val correct: Boolean, val dontKnow: Boolean = false, val wrongPairs: List<String> = emptyList())

/** Typed `blank` answers: `normalizeAnswer` of the typed quiz, plus curly apostrophes as `'` and runs of spaces as one. */
fun normalizeVoiceAnswer(value: String, locale: String): String =
    normalizeAnswer(value.replace('\u2019', '\'').replace('\u2018', '\'').replace(Regex("\\s+"), " "), locale)

fun gradeVoiceCheck(check: VoiceCheckType, answer: VoiceAnswer, locale: String): VoiceGrade {
    if(answer is VoiceAnswer.DontKnow) return VoiceGrade(false, dontKnow = true,
        wrongPairs = (check as? VoiceCheckType.Match)?.pairs?.map { it.id }.orEmpty())
    return when(check) {
        is VoiceCheckType.Choice -> VoiceGrade((answer as? VoiceAnswer.Option)?.id == check.correctId)
        is VoiceCheckType.Listen -> VoiceGrade((answer as? VoiceAnswer.Option)?.id == check.correctId)
        is VoiceCheckType.TrueFalse -> VoiceGrade((answer as? VoiceAnswer.TrueFalse)?.value == check.answer)
        is VoiceCheckType.Blank -> {
            val given = (answer as? VoiceAnswer.Text)?.value
            VoiceGrade(given != null && check.answers.any { normalizeVoiceAnswer(it, locale) == normalizeVoiceAnswer(given, locale) })
        }
        is VoiceCheckType.Match -> {
            val chosen = (answer as? VoiceAnswer.Pairs)?.chosen.orEmpty()
            val wrong = check.pairs.filter { chosen[it.id] != it.id }.map { it.id }
            VoiceGrade(wrong.isEmpty(), wrongPairs = wrong)
        }
        is VoiceCheckType.Order -> VoiceGrade((answer as? VoiceAnswer.Sequence)?.ids == check.chunks.map { it.id })
    }
}

/** A presentation shuffle that is never the original order (an `order` question's chunks, a `match` card's right column). */
fun <T> shuffleNotIdentity(items: List<T>, random: Random = Random.Default): List<T> {
    if(items.size < 2) return items
    var shuffled = items.shuffled(random)
    while(shuffled == items) shuffled = items.shuffled(random)
    return shuffled
}

/** The chunk ids of an `order` question in the order they are offered. */
fun voiceShuffledOrder(chunks: List<VoiceOrderChunk>, random: Random = Random.Default): List<String> =
    shuffleNotIdentity(chunks.map { it.id }, random)

/** The Persian column of a `match` card, shuffled once per question so it never simply mirrors the left column. */
fun voiceMatchRightOrder(pairs: List<VoiceMatchPair>, random: Random): List<String> = shuffleNotIdentity(pairs.map { it.id }, random)

/* ---------------------------------------------------------------- what the result card shows */

const val VOICE_TRUE_FA = "درسته"
const val VOICE_FALSE_FA = "غلطه"

/** The blank of a `blank` sentence (exactly one). */
const val VOICE_BLANK = "___"

fun voiceFillBlank(text: String, value: String): String = text.replaceFirst(VOICE_BLANK, value)

/** The right answer, readable: the option, the filled sentence, the pairs one per line, the chunks in order. */
fun voiceCorrectAnswerText(check: VoiceCheckType): String = when(check) {
    is VoiceCheckType.Choice -> check.options.first { it.id == check.correctId }.text
    is VoiceCheckType.Listen -> check.options.first { it.id == check.correctId }.text
    is VoiceCheckType.TrueFalse -> if(check.answer) VOICE_TRUE_FA else VOICE_FALSE_FA
    is VoiceCheckType.Blank -> voiceFillBlank(check.text, check.answers.first())
    is VoiceCheckType.Match -> check.pairs.joinToString("\n") { "${it.left} = ${it.right}" }
    is VoiceCheckType.Order -> check.chunks.joinToString(" ") { it.text }
}
