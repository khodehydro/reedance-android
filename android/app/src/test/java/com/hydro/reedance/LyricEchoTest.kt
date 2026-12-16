package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class LyricEchoTest {
    private fun lesson(locale: String = "en-US") = JsonParser.parseString("""{
        "songId": "s", "locale": "$locale", "media": {"audio": {"durationMs": 20000}},
        "lyrics": [
          {"id": "l1", "startMs": 0, "endMs": 2600, "text": "Take me home, country road", "tokens": [{"surface": "Take"}]},
          {"id": "l2", "startMs": 2500, "text": "Ooh, oh, yeah", "tokens": [{"surface": "Ooh"}]},
          {"id": "l3", "startMs": 4000, "text": "Na na na, hey hey, goodbye", "tokens": [{"surface": "Na"}]},
          {"id": "l4", "startMs": 6000, "text": "Oh oh oh, I love you", "tokens": [{"surface": "Oh"}]},
          {"id": "l5", "startMs": 8000, "text": "Take me home, country road!", "tokens": [{"surface": "Take"}]},
          {"id": "l6", "startMs": 10000, "text": "Baby, baby, baby", "tokens": [{"surface": "Baby"}]}
        ]}""").asJsonObject

    @Test fun onlyLinesWithThreeDifferentRealWordsComeUp() {
        val lines = echoLines(lesson())
        // l2 only sounds, l3 one word, l5 the same words as l1, l6 one word three times.
        assertEquals(listOf("l1", "l4"), lines.map { it.lineId })
        assertEquals(2500L, lines[0].endMs) // never past the next line's start
        assertEquals("i love you", lines[1].target)
    }

    @Test fun singingSoundsAreNotWords() {
        for(line in listOf("Ooh, oh", "na na na", "La-la-la", "Oooh, yeahhh, mmm", "Lalala, whoa-oh", "Yeah, yeah, yeah")) {
            assertFalse(line, isEchoLine(line, "en-US"))
        }
        assertTrue(isEchoLine("Hey, I just met you", "en-US"))
        assertEquals(listOf("my", "baby"), echoRealWords("Shalala, my baby", "en-US"))
    }

    @Test fun soundsThatAreWordsElsewhereCountUnlessSungInARow() {
        assertTrue(isEchoLine("La casa es mía", "es"))
        assertFalse(isEchoLine("La la la la", "es"))
        assertTrue(isEchoLine("Ho visto il mare", "it"))
    }

    @Test fun scoringIgnoresTheSingingSounds() {
        val line = echoLines(lesson()).single { it.lineId == "l4" }
        val score = echoScore(line, listOf("I love you"), "en-US")
        assertEquals(100, score.score)
        assertTrue(score.passed)
        assertFalse(echoScore(line, listOf("I"), "en-US").passed)
    }

    @Test fun theGameKeepsEachLinesBestScore() {
        var game = EchoGame(echoLines(lesson()))
        game = game.record(40).record(90).record(70)
        assertEquals(90, game.best["l1"])
        game = game.next().skip()
        assertTrue(game.finished)
        assertEquals(1, game.passed)
        assertEquals(45, game.score)
    }
}
