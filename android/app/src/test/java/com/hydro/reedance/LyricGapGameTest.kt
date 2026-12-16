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
    private val authored = """, "gapFill": {"version": 1, "levels": {
        "easy": [{"lineId": "l1", "tokens": [2], "distractors": ["house", "road", "far", "near"]}, {"lineId": "l2", "tokens": [0], "distractors": ["Ah", "Hey", "No"]}],
        "hard": [{"lineId": "l3", "tokens": [2, 4]}]}}"""

    @Test fun withoutGapFillThereAreNoGapsAndNoGame() {
        // The app hides nothing by itself any more (ANDROID_PACKS_HANDOFF_FA.md §B8).
        GapLevel.entries.forEach { assertTrue(gapLines(lesson(), it).isEmpty()) }
        assertTrue(gapLines(lesson(authored), GapLevel.Medium).isEmpty()) // a level the pack doesn't have
    }

    @Test fun onlyTheAuthoredGapsAreHiddenAndLinesStopAtTheirEnd() {
        val lines = gapLines(lesson(authored), GapLevel.Hard)
        assertEquals(listOf("l1", "l2", "l3"), lines.map { it.lineId }) // lines without gaps play straight through
        assertTrue(lines[0].gaps.isEmpty() && lines[1].gaps.isEmpty())
        assertEquals(listOf("place", "belong"), lines[2].gaps.map { it.surface })
        assertEquals(4000L, lines[1].endMs) // no endMs: the next line's start
    }

    @Test fun choicesAreTheAnswerAndTheLinesFirstThreeWrongWordsOnly() {
        val line = gapLines(lesson(authored), GapLevel.Easy)[0]
        val choices = gapChoices(line, line.gaps.single(), "en-US")
        // "road" is another word of the song, but it is one of the line's authored wrong words: it may come up;
        // "near" (the fourth) never does, nor any other word of the song such as "country".
        assertEquals(setOf("home", "house", "road", "far"), choices.toSet())
        assertEquals(choices, gapChoices(line, line.gaps.single(), "en-US")) // the same order every time
    }

    @Test fun aLineThatRunsIntoTheNextStopsAtTheNextLineStart() {
        // An endMs past the next line's start (the schema allows it) must not play the next line.
        val overlap = JsonParser.parseString(lesson().toString().replace("\"endMs\":2000", "\"endMs\":3200")).asJsonObject
        val lines = gapLines(JsonParser.parseString(overlap.toString().dropLast(1) + authored + "}").asJsonObject, GapLevel.Easy)
        assertEquals(2500L, lines[0].endMs)
        val lyrics = overlap.getAsJsonArray("lyrics").map { it.asJsonObject }
        assertEquals(2500L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 0))
        assertEquals(4000L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 1))
        assertEquals(6000L, com.hydro.reedance.data.lyricLineEndMs(lyrics, 2))
        // The public lineEnd (the Studio's): the same ends, and the audio's end after the last line without endMs.
        assertEquals(listOf(2500L, 4000L, 6000L), lyrics.indices.map { lineEnd(lyrics, it, 9000) })
        val open = lyrics.map { it.deepCopy().apply { remove("endMs") } }
        assertEquals(9000L, lineEnd(open, 2, 9000))
        assertEquals(10_000L, lineEnd(open, 2, 0)) // unknown duration: six seconds
    }

    @Test fun theGameMovesLineByLineAndScoresFirstTries() {
        val withThird = authored.replace("""{"lineId": "l2", "tokens": [0], "distractors": ["Ah", "Hey", "No"]}]""",
            """{"lineId": "l2", "tokens": [0], "distractors": ["Ah", "Hey", "No"]}, {"lineId": "l3", "tokens": [4], "distractors": ["along", "below", "song"]}]""")
        val lines = gapLines(lesson(withThird), GapLevel.Easy)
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
