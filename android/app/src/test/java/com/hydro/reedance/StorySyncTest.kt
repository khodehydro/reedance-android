package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
