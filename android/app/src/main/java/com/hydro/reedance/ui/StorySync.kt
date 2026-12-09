package com.hydro.reedance.ui

import com.google.gson.JsonObject
import com.hydro.reedance.data.a
import com.hydro.reedance.data.s
import com.hydro.reedance.data.tr
import java.text.BreakIterator
import java.util.Locale

internal data class StoryGloss(val text: String, val meaningFa: String, val meaningEn: String,
    val lexemeId: String? = null) {
    fun meaning(fa: Boolean) = if(fa) meaningFa.ifBlank { meaningEn } else meaningEn.ifBlank { meaningFa }
    /** Borrowed from the song lyrics (Studio 1.0.30 `words[].lexemeId`): drawn bold. */
    val fromSong: Boolean get() = lexemeId != null
}
internal data class StoryLine(val text: String, val meaningFa: String = "", val meaningEn: String = "", val words: List<StoryGloss> = emptyList(),
    val startMs: Int? = null, val endMs: Int? = null) {
    fun meaning(fa: Boolean) = if(fa) meaningFa.ifBlank { meaningEn } else meaningEn.ifBlank { meaningFa }
}
internal data class LessonStory(val title: String, val locale: String, val pages: List<List<StoryLine>>)

private fun storyProse(text: String, locale: String): List<StoryLine> {
    val sentences = BreakIterator.getSentenceInstance(Locale.forLanguageTag(locale))
    return text.lineSequence().flatMap { paragraph ->
        sentences.setText(paragraph)
        buildList {
            var start = sentences.first()
            var end = sentences.next()
            while(end != BreakIterator.DONE) {
                val sentence = paragraph.substring(start, end).trim()
                if(sentence.isNotEmpty()) {
                    var remainder = sentence
                    while(remainder.length > 220) {
                        val split = remainder.lastIndexOf(' ', 220).takeIf { it > 0 } ?: break
                        add(StoryLine(remainder.substring(0, split)))
                        remainder = remainder.substring(split + 1).trimStart()
                    }
                    add(StoryLine(remainder))
                }
                start = end
                end = sentences.next()
            }
        }.asSequence()
    }.toList()
}

internal fun lessonStory(lesson: JsonObject?, songId: String): LessonStory? {
    if(lesson == null || lesson.s("songId") != songId) return null
    val story = lesson.get("story")?.takeIf { it.isJsonObject }?.asJsonObject
    val title = story?.s("title").orEmpty()
    val locale = lesson.s("locale").ifBlank { lesson.s("targetLanguage") }
    val pages = story?.get("pages")?.takeIf { it.isJsonArray }?.asJsonArray
        ?.mapNotNull { page ->
            when {
                page.isJsonPrimitive && page.asJsonPrimitive.isString -> storyProse(page.asString, locale)
                page.isJsonObject -> page.asJsonObject.a("lines").map { line ->
                    StoryLine(line.s("text"), line.tr("meaning", true), line.tr("meaning", false),
                        line.a("words").map { StoryGloss(it.s("text"), it.tr("meaning", true), it.tr("meaning", false),
                            it.s("lexemeId").ifBlank { null }) },
                        line.storyTime("startMs"), line.storyTime("endMs"))
                }
                else -> emptyList()
            }.filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() }
        }.orEmpty().ifEmpty { listOf(storyProse(story?.s("text").orEmpty(), locale)).filter { it.isNotEmpty() } }
    return if(title.isNotBlank() && pages.isNotEmpty() && locale.isNotBlank()) LessonStory(title, locale, pages)
    else null
}

/**
 * Character ranges of `line.text` to draw bold (song words, Studio 1.0.30). Walks `words` in order, exactly like
 * the studio's `storySegments`: each `text` is searched from the end of the previous match, case-sensitive first,
 * then ignoring case. A word that cannot be found is skipped and does not move the cursor; a found word without
 * `lexemeId` still moves it, so repeats resolve correctly. The text itself is never altered.
 */
internal fun storyBoldRanges(line: StoryLine): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    var cursor = 0
    for(word in line.words) {
        if(word.text.isEmpty()) continue
        var at = line.text.indexOf(word.text, cursor)
        if(at < 0) at = line.text.indexOf(word.text, cursor, ignoreCase = true)
        if(at < 0) continue
        if(word.fromSong) ranges += at until at + word.text.length
        cursor = at + word.text.length
    }
    return ranges
}

private fun JsonObject.storyTime(key: String): Int? = get(key)
    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
    ?.let { runCatching { it.asBigDecimal.intValueExact() }.getOrNull() }

/** Timed lines are ordered and disjoint; the end is exclusive, including in gaps. */
internal fun activeStoryLine(lines: List<StoryLine>, positionMs: Int): Int {
    val found = lines.binarySearch { (it.startMs ?: Int.MAX_VALUE).compareTo(positionMs) }
    val candidate = if(found >= 0) found else -found - 2
    return candidate.takeIf { index ->
        val line = lines.getOrNull(index) ?: return@takeIf false
        line.startMs?.let { it <= positionMs } == true && line.endMs?.let { positionMs < it } == true
    } ?: -1
}

internal fun storyPageForLine(pageStarts: List<Int>, line: Int): Int = pageStarts.indexOfLast { it <= line }
