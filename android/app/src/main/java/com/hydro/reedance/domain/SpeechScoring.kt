package com.hydro.reedance.domain

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Speaking practice (docs/interop/PRACTICE_GAMES_FA.md §2): what the phone's offline speech recognition heard,
 * compared word by word with the sentence to say. No audio leaves the phone; only the recogniser's text is scored.
 *
 * Words are compared after [speechWords] (lower case, no punctuation or quote marks, digits kept, common English
 * contractions expanded), aligned with an edit distance so one missing or extra word costs one word only. A
 * word that is almost right (one letter off in a word of five or more letters, the recogniser's usual slip) counts half.
 */
data class SpeechWord(val text: String, val heard: Boolean, val partial: Boolean = false)

data class SpeechScore(
    /** 0–100. */
    val score: Int,
    val passed: Boolean,
    /** The target's words, each marked heard (or almost) — for colouring the sentence after an answer. */
    val words: List<SpeechWord>,
    /** The recogniser's hypothesis that scored best. */
    val heard: String,
    /** Which target (0 = `text`, then `accepted`) it matched best. */
    val target: Int,
)

const val DefaultSpeakPassScore = 70

private val englishContractions = mapOf(
    "i'm" to "i am", "you're" to "you are", "we're" to "we are", "they're" to "they are", "it's" to "it is",
    "he's" to "he is", "she's" to "she is", "that's" to "that is", "there's" to "there is", "what's" to "what is",
    "i've" to "i have", "you've" to "you have", "we've" to "we have", "they've" to "they have",
    "i'll" to "i will", "you'll" to "you will", "we'll" to "we will", "they'll" to "they will", "it'll" to "it will",
    "i'd" to "i would", "you'd" to "you would", "we'd" to "we would", "they'd" to "they would",
    "can't" to "can not", "cannot" to "can not", "won't" to "will not", "don't" to "do not", "doesn't" to "does not",
    "didn't" to "did not", "isn't" to "is not", "aren't" to "are not", "wasn't" to "was not", "weren't" to "were not",
    "haven't" to "have not", "hasn't" to "has not", "couldn't" to "could not", "wouldn't" to "would not",
    "shouldn't" to "should not", "ain't" to "is not", "gonna" to "going to", "wanna" to "want to", "gotta" to "got to",
    "let's" to "let us", "'cause" to "because", "cause" to "because", "y'all" to "you all", "ok" to "okay",
)

/** The comparable words of a sentence in [locale] (a BCP-47 tag; empty = no locale rules). */
fun speechWords(text: String, locale: String = ""): List<String> {
    val tag = locale.ifBlank { "und" }
    val language = Locale.forLanguageTag(tag).language
    val lowered = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.forLanguageTag(tag))
        .replace('’', '\'').replace('‘', '\'')
    val words = Regex("[\\p{L}\\p{M}\\p{N}']+").findAll(lowered).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
    if(language != "en") return words
    return words.flatMap { word -> (englishContractions[word] ?: word).split(' ') }
}

/** Levenshtein distance of two words (letters). */
private fun letterDistance(a: String, b: String): Int {
    if(a == b) return 0
    var previous = IntArray(b.length + 1) { it }
    for(i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for(j in 1..b.length) {
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if(a[i - 1] == b[j - 1]) 0 else 1)
        }
        previous = current
    }
    return previous[b.length]
}

/** 1 the same word, 0.5 almost (one letter off in a longer word), 0 different. */
private fun wordMatch(target: String, heard: String): Double = when {
    target == heard -> 1.0
    max(target.length, heard.length) >= 5 && letterDistance(target, heard) == 1 -> .5
    else -> 0.0
}

/** Aligns [heard] with [target] (word edit distance, substitutions weighted by [wordMatch]); returns per-target-word credit. */
private fun align(target: List<String>, heard: List<String>): DoubleArray {
    val n = target.size; val m = heard.size
    // cost[i][j]: the best (lowest) cost of target[0, i) against heard[0, j).
    val cost = Array(n + 1) { DoubleArray(m + 1) }
    for(i in 0..n) cost[i][0] = i.toDouble()
    for(j in 0..m) cost[0][j] = j.toDouble()
    for(i in 1..n) for(j in 1..m) {
        cost[i][j] = minOf(cost[i - 1][j] + 1, cost[i][j - 1] + 1, cost[i - 1][j - 1] + 1 - wordMatch(target[i - 1], heard[j - 1]))
    }
    val credit = DoubleArray(n)
    var i = n; var j = m
    while(i > 0 && j > 0) {
        val match = wordMatch(target[i - 1], heard[j - 1])
        when {
            cost[i][j] == cost[i - 1][j - 1] + 1 - match -> { credit[i - 1] = match; i--; j-- }
            cost[i][j] == cost[i - 1][j] + 1 -> i--
            else -> j--
        }
    }
    return credit
}

/**
 * The best score over every target ([targets]: the question's `text` then its `accepted`) and every recogniser
 * hypothesis ([hypotheses], best first). Extra words said beyond the sentence lower the score a little (so reading
 * a whole paragraph can't pass a short line), never below the words actually matched minus the extras.
 */
fun scoreSpeech(targets: List<String>, hypotheses: List<String>, locale: String = "", passScore: Int = DefaultSpeakPassScore): SpeechScore {
    var best: SpeechScore? = null
    val cleanTargets = targets.filter { speechWords(it, locale).isNotEmpty() }
    cleanTargets.forEachIndexed { targetIndex, target ->
        val words = speechWords(target, locale)
        hypotheses.forEach { hypothesis ->
            val heard = speechWords(hypothesis, locale)
            val credit = align(words, heard)
            val matched = credit.sum()
            val extras = (heard.size - words.size).coerceAtLeast(0)
            val score = (100.0 * (matched - extras * .25).coerceAtLeast(0.0) / words.size).roundToInt().coerceIn(0, 100)
            if(best == null || score > best!!.score) {
                best = SpeechScore(score, score >= passScore,
                    words.mapIndexed { i, w -> SpeechWord(w, credit[i] >= 1.0, credit[i] in 0.01..0.99) }, hypothesis, targetIndex)
            }
        }
    }
    return best ?: SpeechScore(0, false, cleanTargets.firstOrNull()?.let { speechWords(it, locale) }.orEmpty().map { SpeechWord(it, false) }, "", 0)
}
