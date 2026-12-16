package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Listen and fill in" (LyricsTraining-style; docs/interop/PRACTICE_GAMES_FA.md §3): the song plays and stops at
 * the end of each line that still has a gap; the learner fills its hidden words — choosing among four words at the
 * easy and medium levels, typing at the hard one — and the song goes on.
 *
 * The gaps and the wrong choices come only from the lesson's `gapFill.levels.<level>`, authored and reviewed in the
 * studio (ANDROID_PACKS_HANDOFF_FA.md §B8, Q8/Q10): the app hides no word and adds no choice of its own. A song
 * without `gapFill` has no game; a level the pack doesn't have is not offered.
 */
enum class GapLevel(val key: String, val typing: Boolean, val labelFa: String, val labelEn: String,
    val noteFa: String, val noteEn: String) {
    // The notes compare the levels only: the pack's gapFill decides the exact gaps, and the level card shows their count.
    Easy("easy", false, "آسون", "Easy", "کم‌ترین جای خالی؛ جواب رو از بین گزینه‌ها انتخاب کن", "Fewest gaps; pick the answer from the choices"),
    Medium("medium", false, "متوسط", "Medium", "جای خالی بیشتر؛ جواب رو از بین گزینه‌ها انتخاب کن", "More gaps; pick the answer from the choices"),
    Hard("hard", true, "سخت", "Hard", "بیشترین جای خالی؛ جواب رو خودت تایپ کن", "Most gaps; type the answer yourself");

    companion object { fun of(key: String): GapLevel? = entries.firstOrNull { it.key == key } }
}

data class GapToken(val index: Int, val surface: String, val gap: Boolean)

data class GapLine(
    val lineId: String,
    val startMs: Long,
    /** Where the song stops if this line isn't complete yet. */
    val endMs: Long,
    val tokens: List<GapToken>,
    val translationFa: String,
    val translationEn: String,
    /** The pack's wrong choices for this line (at least three at easy and medium; none at hard, where one types). */
    val distractors: List<String>,
) {
    val gaps: List<GapToken> get() = tokens.filter { it.gap }
}

/** A token that is a word (not only punctuation) — the only kind that can be hidden. */
private fun isWord(surface: String) = surface.any(Char::isLetterOrDigit)

/** Q8/Q10: only the pack's gapFill; no gapFill or no rows for [level] → no lines (the level / game is hidden). Foreign-language lines are left out. */
fun gapLines(lesson: JsonObject, level: GapLevel, lineLimit: Int = Int.MAX_VALUE): List<GapLine> {
    val rows = lesson.obj("gapFill").obj("levels").getAsJsonArray(level.key)?.map { it.asJsonObject }.orEmpty()
    if(rows.isEmpty()) return emptyList()
    val foreign = lesson.foreignLyricIds()
    val lyrics = lesson.a("lyrics").take(lineLimit)
    val duration = lesson.obj("media").obj("audio").n("durationMs")
    val byLine = rows.associate { it.s("lineId") to (it.getAsJsonArray("tokens").map { t -> t.asInt }.toSet() to it.strings("distractors")) }
    return lyrics.withIndex().filter { (_, line) -> line.s("id") !in foreign }.map { (index, line) ->
        val (hidden, distractors) = byLine[line.s("id")] ?: (emptySet<Int>() to emptyList())
        GapLine(line.s("id"), line.n("startMs"), lineEnd(lyrics, index, duration),
            line.a("tokens").mapIndexed { i, token -> GapToken(i, token.s("surface"), i in hidden && isWord(token.s("surface"))) },
            line.s("translationFa"), line.s("translationEn"), distractors)
    }
}

/**
 * Where a lyric line stops (src/shared/practice.ts `lineEnd`, ANDROID_PACKS_HANDOFF_FA.md §B3.2): its own end but never
 * past the next line's start (the stop must come before the next line is heard); else the next start; else the
 * audio's end; at least 300 ms after the start. The game and the installer's clip check share it.
 */
fun lineEnd(lyrics: List<JsonObject>, index: Int, durationMs: Long): Long {
    val line = lyrics[index]
    val start = line.n("startMs")
    val own = line.get("endMs")?.takeIf { !it.isJsonNull }?.asLong
    val next = lyrics.getOrNull(index + 1)?.n("startMs")
    val fallback = if(durationMs > start) durationMs else start + 6_000L
    val end = own?.let { if(next != null) minOf(it, next) else it } ?: next ?: fallback
    return end.coerceAtLeast(start + 300)
}

/** The clip a listening question must carry: first line's start → last line's [lineEnd]; null if not consecutive. */
fun expectedClip(lesson: JsonObject, lineIds: List<String>): Pair<Long, Long>? {
    val lyrics = lesson.a("lyrics")
    val first = lyrics.indexOfFirst { it.s("id") == lineIds.firstOrNull() }
    if(first < 0 || lineIds.isEmpty()) return null
    val indices = lineIds.indices.map { first + it }
    if(indices.any { lyrics.getOrNull(it)?.s("id") != lineIds[it - first] }) return null
    val duration = lesson.obj("media").obj("audio").n("durationMs")
    return lyrics[first].n("startMs") to lineEnd(lyrics, indices.last(), duration)
}

/**
 * The comparison key of a practice text (ANDROID_PACKS_HANDOFF_FA.md §B3.1, the Studio's `practiceKey`): NFC,
 * lower case in the lesson's locale, curly quotes as `'`, and no spaces or non-letter/digit characters at either end.
 */
fun practiceKey(text: String, locale: String = ""): String = Normalizer.normalize(text, Normalizer.Form.NFC)
    .lowercase(if(locale.isBlank()) Locale.ROOT else Locale.forLanguageTag(locale))
    .replace('’', '\'').replace('‘', '\'').trim().trim { !it.isLetterOrDigit() }

/** Two answers are the same word: case, accents' composition, quote marks and outer punctuation don't count. */
fun gapAnswerMatches(expected: String, given: String, locale: String = ""): Boolean =
    practiceKey(expected, locale).let { it.isNotEmpty() && it == practiceKey(given, locale) }

/** Four choices: the answer and the line's first three authored wrong words, in an order fixed for the gap (Q8). */
fun gapChoices(line: GapLine, gap: GapToken, locale: String = ""): List<String> {
    val clean = gap.surface.trim { !it.isLetterOrDigit() && it != '\'' }
    val wrong = line.distractors.filterNot { gapAnswerMatches(gap.surface, it, locale) }.take(3)
    return (wrong + clean).sortedBy { (it + line.lineId + gap.index).hashCode() }
}

/** The game's progress (immutable): which gap is next, what was answered right the first time. */
data class GapGame(
    val lines: List<GapLine>,
    /** The line the learner is working on (its gaps are filled in order). */
    val lineIndex: Int = 0,
    /** Filled gaps: lineIndex to token index. */
    val filled: Set<Pair<Int, Int>> = emptySet(),
    /** Gaps answered wrong at least once, or revealed. */
    val missed: Set<Pair<Int, Int>> = emptySet(),
) {
    val gapLineIndices: List<Int> get() = lines.indices.filter { lines[it].gaps.isNotEmpty() }
    val totalGaps: Int get() = lines.sumOf { it.gaps.size }
    /** The next unfilled gap of the current line, or null when the line is complete. */
    val currentGap: GapToken? get() = lines.getOrNull(lineIndex)?.gaps?.firstOrNull { (lineIndex to it.index) !in filled }
    val finished: Boolean get() = gapLineIndices.all { i -> lines[i].gaps.all { (i to it.index) in filled } }
    /** 0–100: gaps right the first time. */
    val score: Int get() = if(totalGaps == 0) 100 else (100.0 * (totalGaps - missed.size).coerceAtLeast(0) / totalGaps).roundToInt()

    /** The first line with an unfilled gap at or after [from] (the game starts at the first gap line). */
    fun nextGapLine(from: Int): Int? = gapLineIndices.firstOrNull { it >= from && lines[it].gaps.any { g -> (it to g.index) !in filled } }

    /** An answer for the current gap: right fills it, wrong only marks it missed. */
    fun answer(given: String, locale: String = ""): Pair<GapGame, Boolean> {
        val gap = currentGap ?: return this to false
        val key = lineIndex to gap.index
        return if(gapAnswerMatches(gap.surface, given, locale)) copy(filled = filled + key) to true
        else copy(missed = missed + key) to false
    }

    /** Shows the answer of the current gap (counts as missed). */
    fun reveal(): GapGame {
        val gap = currentGap ?: return this
        val key = lineIndex to gap.index
        return copy(filled = filled + key, missed = missed + key)
    }

    /** On to the next line with gaps (or past the end when none is left). */
    fun advance(): GapGame = copy(lineIndex = nextGapLine(lineIndex + 1) ?: lines.size)

    companion object {
        fun start(lines: List<GapLine>): GapGame {
            val game = GapGame(lines)
            return game.copy(lineIndex = game.nextGapLine(0) ?: lines.size)
        }
    }
}
