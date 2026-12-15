package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import org.junit.Assert.*
import org.junit.Test

class EquivalentMatchMeaningsTest {
    private fun question(): JsonObject = JsonParser.parseString("""{
        "type":"match","pairs":[
            {"id":"big","text":"big","en":"large","fa":"قلب","lexemeId":"v1"},
            {"id":"large","text":"large","en":"large","fa":"دل","lexemeId":"v2"},
            {"id":"house","text":"house","en":"home","fa":"خانه","lexemeId":"v3"}
        ]}
    """).asJsonObject

    @Test fun duplicateMeaningsAcceptEitherBoxWithoutMissedWords() {
        val q = question()
        val swapped = listOf("large", "big", "house")
        assertTrue(grade(q, swapped, "en-US", "en").correct)
        assertTrue(grade(q, swapped, "en-US", "en").missed.isEmpty())
        assertEquals(listOf(true, true, true), matchCorrectness(q, swapped, "en"))
    }

    @Test fun appDefaultAlwaysGradesPersianEvenWhenEnglishMeaningsAreIdentical() {
        val q = question()
        val swapped = listOf("large", "big", "house")
        assertFalse(grade(q, swapped).correct)
        q.getAsJsonArray("pairs")[1].asJsonObject.addProperty("fa", "قلب")
        assertTrue(grade(q, swapped).correct)
        assertTrue(grade(q, swapped).missed.isEmpty())
    }

    @Test fun onlyVisibleTranslationDeterminesEquivalence() {
        val swapped = listOf("large", "big", "house")
        val result = grade(question(), swapped, "en-US", "fa")
        assertFalse(result.correct)
        assertEquals(setOf("v1", "v2"), result.missed)
    }

    @Test fun unrelatedMeaningsStillFailAndOnlyWrongRowsAreMissed() {
        val result = grade(question(), listOf("large", "house", "big"), meaningLanguage = "en")
        assertFalse(result.correct)
        assertEquals(setOf("v2", "v3"), result.missed)
        assertEquals(listOf(true, false, false), matchCorrectness(question(), listOf("large", "house", "big"), "en"))
    }

    @Test fun normalizedWhitespaceAndCaseAreEquivalent() {
        val q = question()
        q.getAsJsonArray("pairs")[1].asJsonObject.addProperty("en", "  LARGE\u00a0 ")
        assertTrue(grade(q, listOf("large", "big", "house"), meaningLanguage = "en").correct)
    }

    @Test fun missingMeaningsUnknownIdsAndReusedBoxesAreNotEquivalent() {
        val q = question()
        assertFalse(grade(q, listOf("big", "big", "house"), meaningLanguage = "en").correct)
        assertFalse(grade(q, listOf("unknown", "big", "house"), meaningLanguage = "en").correct)
        assertFalse(grade(q, listOf("large", "big"), meaningLanguage = "en").correct)
        q.getAsJsonArray("pairs")[0].asJsonObject.addProperty("en", "")
        q.getAsJsonArray("pairs")[1].asJsonObject.addProperty("en", "")
        assertFalse(grade(q, listOf("large", "big", "house"), meaningLanguage = "en").correct)
        assertTrue(grade(q, listOf("big", "large", "house"), meaningLanguage = "en").correct)
    }

    @Test fun equivalenceSupportsMoreThanTwoWordsAndCanonicalUnicode() {
        val q = question()
        q.getAsJsonArray("pairs").forEach { it.asJsonObject.addProperty("en", "café") }
        q.getAsJsonArray("pairs")[1].asJsonObject.addProperty("en", "cafe\u0301")
        assertTrue(grade(q, listOf("house", "big", "large"), meaningLanguage = "en").correct)
        q.getAsJsonArray("pairs")[2].asJsonObject.addProperty("en", "cafe")
        assertFalse(grade(q, listOf("house", "big", "large"), meaningLanguage = "en").correct)
    }
}
