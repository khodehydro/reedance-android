package com.hydro.reedance.domain

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The adaptive Leitner box (docs/LANGUAGE_LEARNING_STORAGE.md, "Adaptive Leitner").
 *
 * Every card keeps its own memory: the current interval in days, an ease factor (how fast the interval grows, 1.3–3.5,
 * 2.5 to start) and its counts of reviews and lapses. An answer grows or shrinks the interval with the ease, so an easy
 * word soon comes back only after a month, two, four… (capped at [MaxIntervalDays]), and a hard one keeps coming back
 * often. Answering late counts: a word still known after a long gap grows more.
 *
 * The five boxes stay as the visible Leitner stages (widget, deck bar): a card's box follows its interval —
 * 1: a day, 2: 2–3 days, 3: 4–7, 4: 8–15, 5: 16 days and longer (long-term memory). The old fixed 1/2/4/8/16-day
 * boxes map onto the same stages (Room migration 4→5).
 */
enum class ReviewGrade {
    /** «بلد نیستم»: back to box one, again tomorrow; the word gets harder (lower ease). */
    DontKnow,
    /** «سخت بود»: known with effort; a small step and a slightly lower ease. */
    Hard,
    /** «بلدم»: the normal step (interval × ease). */
    Know,
    /** «خیلی راحت بود»: a big step and a higher ease. */
    Easy,
}

/** The scheduling memory of one card (ReviewCard's columns). [dueAt] 0 = never scheduled. */
data class MemoryState(
    val stage: Int = 1,
    val intervalDays: Int = 0,
    val ease: Double = DefaultEase,
    val reps: Int = 0,
    val lapses: Int = 0,
    val dueAt: Long = 0L,
)

data class Schedule(
    val stage: Int,
    val dueAt: Long,
    val intervalDays: Int = 0,
    val ease: Double = DefaultEase,
    val reps: Int = 0,
    val lapses: Int = 0,
)

const val LeitnerBoxes = 5
const val DefaultEase = 2.5
const val MinEase = 1.3
const val MaxEase = 3.5
const val MaxIntervalDays = 365
private const val DayMs = 86_400_000L

/** The old fixed boxes (0, 1, 2, 4, 8, 16 days), only to read cards saved before the adaptive schedule. */
private val legacyIntervalDays = intArrayOf(0, 1, 2, 4, 8, 16)

fun legacyMemory(stage: Int, dueAt: Long = 0L): MemoryState {
    val box = stage.coerceIn(1, LeitnerBoxes)
    return MemoryState(box, if(box == 1) 0 else legacyIntervalDays[box], DefaultEase, box - 1, 0, dueAt)
}

/** The visible box of an interval: 1 (≤ a day), 2 (2–3), 3 (4–7), 4 (8–15), 5 (16+). */
fun leitnerStage(intervalDays: Int): Int = when {
    intervalDays < 2 -> 1
    intervalDays < 4 -> 2
    intervalDays < 8 -> 3
    intervalDays < 16 -> 4
    else -> 5
}

/** The next interval in days for each answer, ordered Hard < Know < Easy (DontKnow is always one day). */
fun nextIntervalDays(state: MemoryState, grade: ReviewGrade, now: Long): Int {
    val previous = state.intervalDays.coerceAtLeast(0)
    val fresh = previous == 0
    // Days past the due date: a word remembered after a longer gap than planned is stronger than its interval says.
    val late = if(fresh || state.dueAt <= 0L) 0 else ((now - state.dueAt).coerceAtLeast(0L) / DayMs).toInt()
    val ease = state.ease.coerceIn(MinEase, MaxEase)
    val hard = if(fresh) 1 else max(previous + 1, ((previous + late / 4.0) * 1.2).roundToInt())
    val good = if(fresh) 2 else max(hard + 1, ((previous + late / 2.0) * ease).roundToInt())
    val easy = if(fresh) 4 else max(good + 1, ((previous + late) * ease * 1.3).roundToInt())
    return min(MaxIntervalDays, when(grade) {
        ReviewGrade.DontKnow -> 1
        ReviewGrade.Hard -> hard
        ReviewGrade.Know -> good
        ReviewGrade.Easy -> easy
    })
}

fun schedule(state: MemoryState, grade: ReviewGrade, now: Long): Schedule {
    val interval = nextIntervalDays(state, grade, now)
    val ease = when(grade) {
        ReviewGrade.DontKnow -> state.ease - .2
        ReviewGrade.Hard -> state.ease - .15
        ReviewGrade.Know -> state.ease
        ReviewGrade.Easy -> state.ease + .15
    }.coerceIn(MinEase, MaxEase)
    val lapses = state.lapses + if(grade == ReviewGrade.DontKnow) 1 else 0
    val stage = if(grade == ReviewGrade.DontKnow) 1 else leitnerStage(interval)
    return Schedule(stage, now + interval * DayMs, interval, ease, state.reps + 1, lapses)
}

/** A word missed in a quiz or class: box one and due now (reviewed right away), and a little harder from now on. */
fun lapse(state: MemoryState, now: Long): Schedule =
    Schedule(1, now, 0, (state.ease - .2).coerceIn(MinEase, MaxEase), state.reps, state.lapses + 1)

/** Kept for the widget and older callers: the card's box only (as saved before the adaptive schedule). */
fun schedule(stage: Int, grade: ReviewGrade, now: Long): Schedule = schedule(legacyMemory(stage), grade, now)

fun schedule(stage: Int, remembered: Boolean, now: Long): Schedule =
    schedule(stage, if(remembered) ReviewGrade.Know else ReviewGrade.DontKnow, now)

/**
 * The word a card teaches, the same in every song, film and word book: the language and the normalised lemma
 * ("en:hello"). Cards with one key share one memory (ReviewGrading.kt), and Leitner shows that word once.
 * Normalised: Unicode NFC, lower case, a "(…)" note and the English infinitive "to " removed, outer punctuation and
 * extra spaces trimmed. Empty when the language or the lemma is unknown (such a card stays on its own).
 */
fun reviewWordKey(language: String, lemma: String): String {
    val code = language.trim().lowercase(Locale.ROOT).substringBefore('-')
    if(code.isEmpty()) return ""
    val text = normalizedLemma(lemma, code)
    return if(text.isEmpty()) "" else "$code:$text"
}

/** A lemma compared across songs (see [reviewWordKey]); [language] only adds the English "to " rule. */
fun normalizedLemma(lemma: String, language: String = ""): String {
    val code = language.trim().lowercase(Locale.ROOT).substringBefore('-')
    var text = Normalizer.normalize(lemma, Normalizer.Form.NFC)
        .lowercase(if(code.isEmpty()) Locale.ROOT else Locale.forLanguageTag(code))
        .replace(Regex("\\([^)]*\\)"), " ")
        .replace('\u2019', '\'')
        .replace(Regex("[\\s\\p{Z}]+"), " ").trim()
        .trim { !it.isLetterOrDigit() && it != '\'' }
    if(code == "en" && text.startsWith("to ") && text.length > 3) text = text.removePrefix("to ").trim()
    return text
}
