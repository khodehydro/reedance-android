package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Listen and say" (گوش بده و بخون): a lyric line plays once and stops exactly at its end; the learner holds the
 * microphone and says the line back; the phone's offline recogniser (OfflineSpeech.kt) hears it and [scoreSpeech]
 * marks each word heard or missed.
 *
 * Only lines worth saying are played ([echoLines]): at least [EchoMinDistinctWords] different real words. Singing
 * sounds — ooh, oh, yeah, na na na, la-la, mmm, whoa, … ([isVocable]) — don't count as words, so a line made of them
 * (or of one word and them) never comes up, and they are left out of the sentence the learner is scored on.
 */
const val EchoMinDistinctWords = 3

/** Singing sounds and fillers in any language (compared lower case, outer apostrophes trimmed). */
private val vocables = setOf(
    "oh", "ohh", "ooh", "oooh", "oo", "ooo", "ah", "aah", "ahh", "aw", "aww", "uh", "uhh", "um", "umm", "ehh",
    "mm", "mmm", "hm", "hmm", "mhm", "mmhmm", "uhuh", "huh", "doo", "dum", "bam", "shalala",
    "yeah", "yeh", "yea", "hey", "heyy", "ayy", "ayo", "whoa", "woah", "woo", "whoo", "hah", "hoo", "yay", "oop",
)

/**
 * Sounds that are real words in other languages (la, da, ha, yo, …): singing in an English song; elsewhere only when
 * sung twice or more in a row ("la la la"), so Spanish "la casa" or Italian "ho visto" keep their words.
 */
private val sometimesVocables = setOf("o", "la", "na", "da", "di", "dee", "de", "ba", "ra", "sha", "ha", "ho", "ay", "ey", "eh",
    "er", "yo", "wo", "ow", "yah", "haha", "lala", "nana", "dada")

/** What a stretched sound shrinks to (letters doubled or more made single): "ooooh" → "oh", "yeahhh" → "yeah". */
private val vocableRoots = setOf("o", "oh", "a", "ah", "u", "uh", "e", "eh", "m", "hm", "mh", "na", "la", "da", "do", "de",
    "wo", "who", "woh", "ho", "ha", "yeah", "hey", "whoa", "woah", "ay", "yo", "ye", "aw", "ow", "yay")

/** One syllable sung three times or more in one word: "lalala", "nanana", "hahaha", "dododo". */
private val repeatedSyllable = Regex("^(na|la|da|di|du|do|ba|ha|he|ho|oh|ah|uh|oo|mm|yeah|hey|whoa|woah|sha)\\1{2,}$")

private fun squeeze(word: String): String = buildString { word.forEach { if(isEmpty() || last() != it) append(it) } }

/** The comparable form of one sung word: lower case, NFC, curly quotes straightened, outer punctuation off. */
fun echoWord(surface: String, locale: String = ""): String =
    Normalizer.normalize(surface, Normalizer.Form.NFC).lowercase(if(locale.isBlank()) Locale.ROOT else Locale.forLanguageTag(locale))
        .replace('’', '\'').replace('‘', '\'').trim { !it.isLetterOrDigit() }

/**
 * A singing sound rather than a word ([word] already through [echoWord]). [english]: the song is in English, where
 * [sometimesVocables] are never words; [repeated]: the same word is sung right before or after it.
 */
fun isVocable(word: String, english: Boolean = true, repeated: Boolean = false): Boolean {
    if(word.isEmpty() || word.none(Char::isLetter)) return true
    if(word in vocables) return true
    if(word in sometimesVocables && (english || repeated)) return true
    // Hyphenated runs: "na-na-na", "la-la", "ooh-ooh" (the parts repeat each other).
    if('-' in word) return word.split('-').filter { it.isNotEmpty() }.let { parts ->
        parts.isNotEmpty() && parts.all { isVocable(it, english, repeated || parts.size > 1 && parts.distinct().size == 1) }
    }
    val squeezed = squeeze(word)
    if(squeezed != word && squeezed in vocableRoots) return true
    return repeatedSyllable.matches(word) || repeatedSyllable.matches(squeezed)
}

/** The words of a line that count (not singing sounds), in order, each through [echoWord]. */
fun echoRealWords(text: String, locale: String = ""): List<String> {
    val english = locale.isBlank() || Locale.forLanguageTag(locale).language == "en"
    val words = Regex("[\\p{L}\\p{M}\\p{N}'’‘-]+").findAll(text).map { echoWord(it.value, locale) }.filter { it.isNotEmpty() }.toList()
    return words.filterIndexed { i, word ->
        !isVocable(word, english, repeated = words.getOrNull(i - 1) == word || words.getOrNull(i + 1) == word)
    }
}

/** How many different real words a line has (case and punctuation don't make a word different). */
fun echoDistinctWords(text: String, locale: String = ""): Int = echoRealWords(text, locale).toSet().size

/** A line worth saying back: at least [EchoMinDistinctWords] different real words. */
fun isEchoLine(text: String, locale: String = ""): Boolean = echoDistinctWords(text, locale) >= EchoMinDistinctWords

data class EchoLine(
    val lineId: String,
    val text: String,
    val startMs: Long,
    /** Where the song stops after the line: never past the next line's start. */
    val endMs: Long,
    /** The sentence the learner is scored on: the line without its singing sounds. */
    val target: String,
    val translationFa: String,
    val translationEn: String,
)

/**
 * The lines of the game, in song order: target-language lines (foreign ones are left out) with at least
 * [EchoMinDistinctWords] different real words. A line sung again with the same words comes up once only.
 * [lineLimit] keeps a preview to its free lines.
 */
fun echoLines(lesson: JsonObject, lineLimit: Int = Int.MAX_VALUE): List<EchoLine> {
    val locale = lesson.s("locale")
    val foreign = lesson.foreignLyricIds()
    val lyrics = lesson.a("lyrics")
    val duration = lesson.obj("media").obj("audio").n("durationMs")
    val seen = HashSet<List<String>>()
    return lyrics.take(lineLimit).mapIndexedNotNull { index, line ->
        if(line.s("id") in foreign) return@mapIndexedNotNull null
        val text = line.s("text").ifBlank { line.a("tokens").joinToString(" ") { it.s("surface") } }
        val words = echoRealWords(text, locale)
        if(words.toSet().size < EchoMinDistinctWords || !seen.add(words)) return@mapIndexedNotNull null
        val start = line.n("startMs")
        val fallback = (duration - start).takeIf { it in 300L..6_000L } ?: 6_000L
        EchoLine(line.s("id"), text, start, lyricLineEndMs(lyrics, index, fallback), words.joinToString(" "),
            line.s("translationFa"), line.s("translationEn"))
    }
}

/** What the recogniser heard against the line's real words (singing sounds are never asked for). */
fun echoScore(line: EchoLine, hypotheses: List<String>, locale: String = ""): SpeechScore =
    scoreSpeech(listOf(line.target), hypotheses.map { echoRealWords(it, locale).joinToString(" ") }, locale, EchoPassScore)

/** Singing a line back is harder than reading a sentence: a little more forgiving than [DefaultSpeakPassScore]. */
const val EchoPassScore = 60

/** The game's progress (immutable): which line, each line's best score so far, and the lines skipped. */
data class EchoGame(
    val lines: List<EchoLine>,
    val index: Int = 0,
    /** lineId to the best score (0–100) of its tries. */
    val best: Map<String, Int> = emptyMap(),
    val skipped: Set<String> = emptySet(),
) {
    val current: EchoLine? get() = lines.getOrNull(index)
    val finished: Boolean get() = index >= lines.size
    val passed: Int get() = best.count { it.value >= EchoPassScore }
    /** 0–100: the average best score over every line (a skipped line counts as 0). */
    val score: Int get() = if(lines.isEmpty()) 0 else lines.sumOf { best[it.lineId] ?: 0 }.toDouble().div(lines.size).roundToInt()

    fun record(score: Int): EchoGame {
        val line = current ?: return this
        return copy(best = best + (line.lineId to maxOf(score, best[line.lineId] ?: 0)))
    }
    fun next(): EchoGame = copy(index = (index + 1).coerceAtMost(lines.size))
    fun skip(): EchoGame = current?.let { copy(skipped = skipped + it.lineId).next() } ?: this
}
