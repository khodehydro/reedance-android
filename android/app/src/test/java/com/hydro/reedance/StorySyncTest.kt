package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorySyncTest {
    @Test fun activeLineIncludesStartButNotEndOrSilence() {
        val lines = listOf(StoryLine("One", startMs = 10, endMs = 20), StoryLine("Two", startMs = 30, endMs = 40))
        assertEquals(listOf(-1, 0, 0, -1, -1, 1, -1), listOf(9, 10, 15, 20, 29, 30, 40).map { activeStoryLine(lines, it) })
    }

    @Test fun parserKeepsLineTimesButDoesNotInventProseTiming() {
        val lesson = JsonParser.parseString("""{"songId":"id","locale":"en-US","story":{"title":"Story","pages":[
          {"lines":[{"text":"One","startMs":0,"endMs":30}]},"Two."]}}""").asJsonObject
        val lines = lessonStory(lesson, "id")!!.pages.flatten()
        assertEquals(0, lines.first().startMs)
        assertEquals(30, lines.first().endMs)
        assertNull(lines.last().startMs)
        assertNull(lines.last().endMs)
    }

    @Test fun targetPageUsesMeasuredLineOffsets() {
        assertEquals(listOf(-1, 0, 0, 1, 2), listOf(-1, 0, 2, 3, 9).map { storyPageForLine(listOf(0, 3, 7), it) })
    }

    // Studio 1.0.30: story words borrowed from the song carry `lexemeId` and are drawn bold
    // (the same cases as the studio's tests/story-bold.test.ts).
    private fun line(text: String, vararg words: Pair<String, Boolean>) = StoryLine(text,
        words = words.map { (word, link) -> StoryGloss(word, "", "", if(link) "en:${word.lowercase().trim('.', ',')}" else null) })
    private fun StoryLine.bold() = storyBoldRanges(this).map { text.substring(it) }

    @Test fun parserReadsStoryWordLexemeIdsAndProseHasNoWords() {
        val lesson = JsonParser.parseString("""{"songId":"id","locale":"en-US","story":{"title":"Story","pages":[
          {"lines":[{"text":"A quiet night","words":[{"text":"A"},{"text":"quiet","lexemeId":"en:quiet"},{"text":"night","lexemeId":""}]}]},
          "Prose page."]}}""").asJsonObject
        val lines = lessonStory(lesson, "id")!!.pages.flatten()
        assertEquals(listOf(null, "en:quiet", null), lines.first().words.map { it.lexemeId })
        assertEquals(listOf(false, true, false), lines.first().words.map { it.fromSong })
        assertTrue(lines.last().words.isEmpty())
        assertEquals(emptyList<IntRange>(), storyBoldRanges(lines.last()))
    }

    @Test fun boldRangesFollowTheStudioWalk() {
        val first = line("One quiet step starts the night.", "One" to false, "quiet" to true, "step" to true,
            "starts" to false, "the" to false, "night." to false)
        assertEquals(listOf(4..8, 10..13), storyBoldRanges(first))
        // Case-insensitive fallback; a word that is not in the text is skipped; punctuation stays outside.
        val second = line("HOPE, then quiet... and hope.", "Hope" to true, "missing" to true, "quiet" to true, "hope." to true)
        assertEquals(listOf(0..3, 11..15, 24..28), storyBoldRanges(second))
        assertEquals(listOf("HOPE", "quiet", "hope."), second.bold())
        // A found word without a link still moves the cursor, so only the first "step" is bold.
        assertEquals(listOf(4..7), storyBoldRanges(line("the step and the step", "the" to false, "step" to true,
            "and" to false, "the" to false, "step" to false)))
        assertEquals(emptyList<IntRange>(), storyBoldRanges(StoryLine("No words here")))
        assertEquals(emptyList<IntRange>(), storyBoldRanges(line("Plain words", "Plain" to false, "words" to false)))
    }

    @Test fun goldenStudioSampleBoldsQuietStepAndHope() {
        val lesson = JsonParser.parseString(javaClass.getResourceAsStream("/android-0.1.7-sample.lesson.json")!!
            .readBytes().decodeToString()).asJsonObject
        val lines = lessonStory(lesson, "quiet-step")!!.pages.flatten()
        assertEquals(listOf("quiet", "step"), lines[0].bold())
        assertEquals(listOf("Hope"), lines[1].bold())
    }
}
