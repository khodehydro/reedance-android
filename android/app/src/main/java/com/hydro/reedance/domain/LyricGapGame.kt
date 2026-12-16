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
 * The gaps come from the lesson's `gapFill.levels.<level>` when the pack has them (authored in the studio); until then
 * the app picks them itself ([autoGaps]): the song's key words first, then its other real words, about [GapLevel.ratio]
 * of each line's words and at least one per line.
 */
enum class GapLevel(val key: String, val ratio: Double, val typing: Boolean, val labelFa: String, val labelEn: String,
    val noteFa: String, val noteEn: String) {
    // The notes compare the levels only: a pack's own gapFill decides the exact gaps, and the level card shows their count.
    Easy("easy", .15, false, "آسون", "Easy", "کم‌ترین جای خالی؛ جواب رو از بین گزینه‌ها انتخاب کن", "Fewest gaps; pick the answer from the choices"),
    Medium("medium", .3, false, "متوسط", "Medium", "جای خالی بیشتر؛ جواب رو از بین گزینه‌ها انتخاب کن", "More gaps; pick the answer from the choices"),
    Hard("hard", .5, true, "سخت", "Hard", "بیشترین جای خالی؛ جواب رو خودت تایپ کن", "Most gaps; type the answer yourself");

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
    /** Authored wrong choices for this line (may be empty: the song's other words are used). */
    val distractors: List<String>,
) {
    val gaps: List<GapToken> get() = tokens.filter { it.gap }
}

/** A token that is a word (not only punctuation) — the only kind that can be hidden. */
private fun isWord(surface: String) = surface.any(Char::isLetterOrDigit)

/** The lines of the game for [level]: authored when the pack has `gapFill`, otherwise [autoGaps]. Foreign-language lines are left out. */
fun gapLines(lesson: JsonObject, level: GapLevel, lineLimit: Int = Int.MAX_VALUE): List<GapLine> {
    val foreign = lesson.foreignLyricIds()
    val lyrics = lesson.a("lyrics").take(lineLimit)
    val ends = lyrics.indices.associate { lyrics[it].s("id") to lyricEnd(lyrics, it, lesson) }
    val authored = lesson.obj("gapFill").obj("levels").getAsJsonArray(level.key)?.map { it.asJsonObject }
    val rows: Map<String, Pair<Set<Int>, List<String>>> = authored?.associate { row ->
        row.s("lineId") to (row.getAsJsonArray("tokens").map { it.asInt }.toSet() to row.strings("distractors"))
    } ?: autoGaps(lesson, level, lineLimit).mapValues { it.value to emptyList() }
    return lyrics.filter { it.s("id") !in foreign }.map { line ->
        val (hidden, distractors) = rows[line.s("id")] ?: (emptySet<Int>() to emptyList())
        GapLine(line.s("id"), line.n("startMs"), ends.getValue(line.s("id")),
            line.a("tokens").mapIndexed { i, token -> GapToken(i, token.s("surface"), i in hidden && isWord(token.s("surface"))) },
            line.s("translationFa"), line.s("translationEn"), distractors)
    }
}

private fun lyricEnd(lyrics: List<JsonObject>, index: Int, lesson: JsonObject): Long {
    val line = lyrics[index]
    val start = line.n("startMs")
    val own = line.get("endMs")?.takeIf { !it.isJsonNull }?.asLong
    val next = lyrics.getOrNull(index + 1)?.n("startMs")
    val duration = lesson.obj("media").obj("audio").n("durationMs").takeIf { it > start }
    // Never past the next line's start (an endMs may run into it): the stop must come before the next line is heard.
    val end = own?.let { if(next != null) minOf(it, next) else it } ?: next ?: duration ?: (start + 6_000L)
    return end.coerceAtLeast(start + 300)
}

/**
 * The app's own gaps for a lesson without `gapFill`: per lyric line, `max(1, round(words × ratio))` words, choosing the
 * song's highlighted words, then vocabulary words, then the longest; ties by position. Deterministic, so a level is
 * the same game every time.
 */
fun autoGaps(lesson: JsonObject, level: GapLevel, lineLimit: Int = Int.MAX_VALUE): Map<String, Set<Int>> {
    val foreign = lesson.foreignLyricIds()
    val highlighted = lesson.obj("highlights").a("vocabulary").map { it.s("lexemeId") }.toSet()
    return lesson.a("lyrics").take(lineLimit).filter { it.s("id") !in foreign }.associate { line ->
        val words = line.a("tokens").withIndex().filter { (_, token) -> isWord(token.s("surface")) }
        val count = if(words.isEmpty()) 0 else (words.size * level.ratio).roundToInt().coerceIn(1, words.size)
        val chosen = words.sortedWith(compareByDescending<IndexedValue<JsonObject>> { (_, token) ->
            (if(token.s("lexemeId") in highlighted) 100 else 0) + (if(token.s("lexemeId").isNotBlank()) 50 else 0) +
                token.s("surface").count(Char::isLetterOrDigit).coerceAtMost(12)
        }.thenBy { it.index }).take(count).map { it.index }.toSet()
        line.s("id") to chosen
    }
}

/** Two answers are the same word: case, accents' composition, quote marks and outer punctuation don't count. */
fun gapAnswerMatches(expected: String, given: String, locale: String = ""): Boolean {
    fun clean(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC)
        .lowercase(if(locale.isBlank()) Locale.ROOT else Locale.forLanguageTag(locale))
        .replace('’', '\'').replace('‘', '\'').trim().trim { !it.isLetterOrDigit() }
    return clean(expected).isNotEmpty() && clean(expected) == clean(given)
}

/**
 * Four choices for a gap (easy/medium): the answer and three wrong words — the line's authored distractors first, then
 * other words of the song (never the same word), in an order that is fixed for the gap.
 */
fun gapChoices(lines: List<GapLine>, line: GapLine, gap: GapToken, locale: String = ""): List<String> {
    val seen = HashSet<String>()
    fun key(text: String) = text.lowercase(Locale.ROOT).trim { !it.isLetterOrDigit() }
    seen += key(gap.surface)
    val pool = (line.distractors + lines.flatMap { other -> other.tokens.map { it.surface } }.sortedBy { (it + line.lineId).hashCode() })
        .map { it.trim { c -> !c.isLetterOrDigit() && c != '\'' } }
        .filter { isWord(it) && !gapAnswerMatches(gap.surface, it, locale) && seen.add(key(it)) }
    val wrong = pool.take(3)
    val clean = gap.surface.trim { !it.isLetterOrDigit() && it != '\'' }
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
