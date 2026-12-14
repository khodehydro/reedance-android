package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.s
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * «املانویس» (SpellPad): spelling practice with the song's key words (`highlights.vocabulary`, the new
 * lesson structure). The Persian meaning is shown with the word partly blank (باهوش → s m _ _ t), never the
 * whole word: the learner writes each missing letter by hand, left to right, on a whiteboard ([LetterRecognizer]).
 */
internal data class SpellingWord(
    val songId: String,
    val lexemeId: String,
    val word: String,
    val translationFa: String,
    val translationEn: String,
    val songTitle: String,
) {
    val key: String get() = "$songId|$lexemeId"
}

/** A letter a blank may hide: one the handwriting recognizer reads (a–z in either case). */
internal fun isSpellableLetter(c: Char): Boolean = c.lowercaseChar() in LetterRecognizer.alphabet

/** Same letter, ignoring case. */
internal fun sameSpellingLetter(a: Char, b: Char): Boolean = a.lowercaseChar() == b.lowercaseChar()

/**
 * The word as practised, or null when it cannot be: 2–24 characters of letters, spaces, apostrophes and hyphens,
 * with at least one spellable letter (so Cyrillic or other scripts are skipped for now).
 */
internal fun spellingText(lemma: String): String? {
    val word = lemma.trim().replace(Regex("\\s+"), " ")
    if(word.length !in 2..24) return null
    if(word.any { !it.isLetter() && it != ' ' && it != '\'' && it != '’' && it != '-' }) return null
    if(word.count { isSpellableLetter(it) } < 2) return null
    return word
}

/**
 * Indices to leave blank, ascending — some letters, never the whole word and never none. About 35% of the
 * letters at [level] 0, 10% more per level up to 3 (better-known words get harder), at least one and never every
 * letter; the first letter stays as a clue whenever the word is long enough. Only spellable letters are hidden
 * (spaces, apostrophes and letters like ç, é stay visible). Deterministic for a [seed]. [hard] («سخت»): every spellable
 * letter but the first is blank, whatever the level.
 */
internal fun spellingBlanks(word: String, seed: Int, level: Int = 0, hard: Boolean = false): List<Int> {
    val letters = word.count { it.isLetter() }
    val spellable = word.indices.filter { isSpellableLetter(word[it]) }
    if(spellable.isEmpty()) return emptyList()
    // «سخت»: only the first letter is shown; the learner writes every other spellable letter.
    if(hard) {
        val firstLetter = word.indexOfFirst { it.isLetter() }
        return (spellable - firstLetter).ifEmpty { spellable }
    }
    val ratio = .35f + .10f * level.coerceIn(0, 3)
    val wanted = (letters * ratio).roundToInt().coerceIn(1, maxOf(1, letters - 1)).coerceAtMost(spellable.size)
    val firstLetter = word.indexOfFirst { it.isLetter() }
    val pool = if(letters >= 3 && spellable.size - 1 >= wanted) spellable - firstLetter else spellable
    return pool.shuffled(Random(seed)).take(wanted).sorted()
}

/** A word counts as known when no letter was shown and at most a quarter of its letters needed a second try. */
internal fun spellingClean(blanks: Int, wrongTries: Int, revealed: Int): Boolean =
    revealed == 0 && wrongTries <= maxOf(1, blanks / 4)

/** What the learner did with one word, kept between sessions. */
internal data class SpellingStats(val correct: Int = 0, val mistakes: Int = 0, val lastAt: Long = 0L) {
    /** More blanks for words already spelled right a few times. */
    val level: Int get() = (correct - mistakes / 2).coerceIn(0, 3)

    fun encode() = "$correct,$mistakes,$lastAt"

    companion object {
        fun decode(text: String?): SpellingStats {
            val parts = text?.split(',') ?: return SpellingStats()
            return SpellingStats(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toIntOrNull() ?: 0,
                parts.getOrNull(2)?.toLongOrNull() ?: 0L)
        }
    }
}

/** After a word: correct when every letter was written without a reveal and with at most one wrong try. */
internal fun SpellingStats.after(clean: Boolean, now: Long) =
    if(clean) copy(correct = correct + 1, lastAt = now) else copy(mistakes = mistakes + 1, lastAt = now)

/**
 * The next round: words that went wrong more often than right first, then those not seen for longest
 * (never-seen words count as oldest). Ties are shuffled so rounds vary.
 */
internal fun pickSpellingRound(words: List<SpellingWord>, stats: Map<String, SpellingStats>, size: Int = 10,
    random: Random = Random.Default): List<SpellingWord> =
    words.shuffled(random)
        .sortedWith(compareBy<SpellingWord> { (stats[it.key] ?: SpellingStats()).let { s -> s.correct - s.mistakes }.coerceAtMost(3) }
            .thenBy { stats[it.key]?.lastAt ?: 0L })
        .take(size)

/**
 * Key words of one installed lesson for spelling: its `highlights.vocabulary`, in the studio's order, only cards
 * open with [access] (as in the song's own tabs). Songs without `highlights` (older packs) give nothing.
 */
internal fun JsonObject.spellingWords(songId: String, access: LessonAccess): List<SpellingWord> {
    val highlights = lessonHighlights() ?: return emptyList()
    val title = s("title")
    return highlights.vocabulary.filter { it.unlocked(access) }.mapNotNull { item ->
        val word = spellingText(item.card.s("lemma")) ?: return@mapNotNull null
        SpellingWord(songId, item.id, word, item.card.s("translationFa").trim(), item.card.s("translationEn").trim(), title)
    }
}

/** One entry per word across songs (the first song that teaches it). */
internal fun List<SpellingWord>.distinctWords(): List<SpellingWord> = distinctBy { it.word.lowercase() }
