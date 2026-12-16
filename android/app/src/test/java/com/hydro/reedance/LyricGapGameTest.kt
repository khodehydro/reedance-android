package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class LyricGapGameTest {
    private fun lesson(gapFill: String = "") = JsonParser.parseString("""{
        "songId": "s", "locale": "en-US", "highlights": {"vocabulary": [{"lexemeId": "lx-home"}]},
        "vocabulary": [{"lexemeId": "lx-home", "lemma": "home"}, {"lexemeId": "lx-road", "lemma": "road"}],
        "lyrics": [
          {"id": "l1", "startMs": 0, "endMs": 2000, "text": "Take me home, country road", "tokens": [
            {"surface": "Take"}, {"surface": "me"}, {"surface": "home", "lexemeId": "lx-home"}, {"surface": ","},
            {"surface": "country"}, {"surface": "road", "lexemeId": "lx-road"}]},
          {"id": "l2", "startMs": 2500, "text": "Oh", "tokens": [{"surface": "Oh"}]},
          {"id": "l3", "startMs": 4000, "endMs": 6000, "text": "To the place I belong", "tokens": [
            {"surface": "To"}, {"surface": "the"}, {"surface": "place"}, {"surface": "I"}, {"surface": "belong"}]}
        ]$gapFill}""").asJsonObject

    @Test fun autoGapsPickKeyWordsFirstAndAtLeastOnePerLine() {
        val easy = autoGaps(lesson(), GapLevel.Easy)
        assertEquals(setOf(2), easy["l1"]) // the highlighted word
        assertEquals(setOf(0), easy["l2"])
        assertEquals(setOf(4), easy["l3"]) // the longest word
        val hard = autoGaps(lesson(), GapLevel.Hard)
        assertEquals(setOf(2, 5, 4), hard["l1"]) // 5 words × .5 → 3 (never the comma)
    }

    @Test fun authoredGapsWinAndLinesStopAtTheirEnd() {
        val lines = gapLines(lesson(""", "gapFill": {"version": 1, "levels": {"easy": [{"lineId": "l3", "tokens": [2], "distractors": ["face"]}]}}"""), GapLevel.Easy)
        assertEquals(listOf("l1", "l2", "l3"), lines.map { it.lineId })
        assertTrue(lines[0].gaps.isEmpty())
        assertEquals(listOf("place"), lines[2].gaps.map { it.surface })
        assertEquals(4000L, lines[1].endMs) // no endMs: the next line's start
        val choices = gapChoices(lines, lines[2], lines[2].gaps.single(), "en-US")
        assertEquals(4, choices.size)
        assertTrue("place" in choices && "face" in choices)
        assertEquals(choices.size, choices.map { it.lowercase() }.distinct().size)
    }

    @Test fun aLineThatRunsIntoTheNextStopsAtTheNextLineStart() {
        // An endMs past the next line's start (the schema allows it) must not play the next line.
        val overlap = JsonParser.parseString(lesson().toString().replace("\"endMs\":2000", "\"endMs\":3200")).asJsonObject
        val lines = gapLines(overlap, GapLevel.Easy)
        assertEquals(2500L, lines[0].endMs)
        val lyrics = overlap.getAsJsonArray("lyrics").map { it.asJsonObject }
        assertEquals(2500L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 0))
        assertEquals(4000L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 1))
        assertEquals(6000L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 2))
    }

    @Test fun theGameMovesLineByLineAndScoresFirstTries() {
        val lines = gapLines(lesson(), GapLevel.Easy)
        var game = GapGame.start(lines)
        assertEquals(0, game.lineIndex)
        assertEquals("home", game.currentGap?.surface)
        val (wrong, ok) = game.answer("house")
        assertFalse(ok); game = wrong
        val (right, ok2) = game.answer(" Home! ")
        assertTrue(ok2); game = right
        assertNull(game.currentGap)
        game = game.advance()
        assertEquals(1, game.lineIndex)
        game = game.answer("oh").first.advance()
        game = game.reveal()
        assertTrue(game.finished)
        assertEquals(33, game.score) // one of three right the first time
        assertEquals(lines.size, game.advance().lineIndex)
        assertTrue(gapAnswerMatches("don't", "Don’t"))
        assertFalse(gapAnswerMatches("", ""))
    }
}
