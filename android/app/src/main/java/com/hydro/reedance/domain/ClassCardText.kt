package com.hydro.reedance.domain

import kotlin.random.Random

/*
 * What the song class result card shows (SONG_CLASS_FA.md §5.4): the right answer ✓ and, for a wrong answer, what
 * the user gave ✗. Pure, so the six question types are unit-tested without a device.
 */

const val CLASS_TRUE_FA = "درسته"
const val CLASS_FALSE_FA = "غلطه"
const val CLASS_DONT_KNOW_FA = "نمی‌دونم"

/** The blank of a `blank` sentence (exactly one, S13). */
const val CLASS_BLANK = "___"

fun classFillBlank(text: String, value: String): String = text.replaceFirst(CLASS_BLANK, value)

fun classCorrectAnswerText(check: ClassCheck): String = when(check) {
    is ClassCheck.Choice -> check.options.first { it.id == check.correctId }.text
    is ClassCheck.Listen -> check.options.first { it.id == check.correctId }.text
    is ClassCheck.TrueFalse -> if(check.answer) CLASS_TRUE_FA else CLASS_FALSE_FA
    is ClassCheck.Blank -> classFillBlank(check.text, check.answers.first())
    is ClassCheck.Match -> check.pairs.joinToString("\n") { "${it.left} = ${it.right}" }
    is ClassCheck.Order -> check.chunks.joinToString(" ") { it.text }
}

/** The user's answer as the card shows it; «نمی‌دونم» for don't-know. */
fun classGivenAnswerText(check: ClassCheck, answer: ClassAnswer): String = when(answer) {
    ClassAnswer.DontKnow -> CLASS_DONT_KNOW_FA
    is ClassAnswer.Option -> when(check) {
        is ClassCheck.Choice -> check.options.firstOrNull { it.id == answer.id }?.text
        is ClassCheck.Listen -> check.options.firstOrNull { it.id == answer.id }?.text
        else -> null
    } ?: "—"
    is ClassAnswer.TrueFalse -> if(answer.value) CLASS_TRUE_FA else CLASS_FALSE_FA
    is ClassAnswer.Text -> if(check is ClassCheck.Blank) classFillBlank(check.text, answer.value.trim()) else answer.value
    is ClassAnswer.Pairs -> (check as? ClassCheck.Match)?.pairs?.joinToString("\n") { pair ->
        "${pair.left} = ${check.pairs.firstOrNull { it.id == answer.chosen[pair.id] }?.right ?: "—"}"
    } ?: "—"
    is ClassAnswer.Sequence -> (check as? ClassCheck.Order)?.let { order ->
        answer.ids.mapNotNull { id -> order.chunks.firstOrNull { it.id == id }?.text }.joinToString(" ")
    } ?: "—"
}

/** The Persian column of a `match` card, shuffled once per question so it never simply mirrors the left column. */
fun classMatchRightOrder(pairs: List<MatchPair>, random: Random): List<String> {
    val ids = pairs.map { it.id }
    if(ids.size < 2) return ids
    var shuffled = ids.shuffled(random)
    while(shuffled == ids) shuffled = ids.shuffled(random)
    return shuffled
}
