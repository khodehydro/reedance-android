package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.ui.choiceOptionText
import com.hydro.reedance.ui.learningCellRtl
import org.junit.Assert.*
import org.junit.Test

class LearningDirectionTest {
    @Test fun persianAndMixedCellsAreRtlButOriginalWordsStayLtr() {
        assertTrue(learningCellRtl("kalp یعنی قلب (اسم)"))
        assertTrue(learningCellRtl("معنی فارسی"))
        assertFalse(learningCellRtl("gönül"))
        assertFalse(learningCellRtl("한국어"))
        assertFalse(learningCellRtl("123"))
        assertTrue(learningCellRtl("123", "rtl"))
        assertFalse(learningCellRtl("قلب", "ltr"))
    }

    @Test fun englishWordingThatQuotesAPersianWordStaysLtr() {
        assertFalse(learningCellRtl("calm, like «آرام»", persian = false))
        assertTrue(learningCellRtl("calm, like «آرام»"))
        assertTrue(learningCellRtl("آرام", persian = false))
        assertTrue(learningCellRtl("calm", "rtl", persian = false))
    }

    @Test fun choiceOptionsKnowTheLanguageTheyAreShownIn() {
        val both = JsonParser.parseString("""{"id":"a","fa":"آرام و ساکت","en":"calm, like «آرام»"}""").asJsonObject
        assertEquals("آرام و ساکت" to true, choiceOptionText(both, persian = true))
        assertEquals("calm, like «آرام»" to false, choiceOptionText(both, persian = false))
        val persianOnly = JsonParser.parseString("""{"id":"b","fa":"quiet یعنی آرام"}""").asJsonObject
        assertEquals("quiet یعنی آرام" to true, choiceOptionText(persianOnly, persian = false))
        val englishOnly = JsonParser.parseString("""{"id":"c","en":"quiet"}""").asJsonObject
        assertEquals("quiet" to false, choiceOptionText(englishOnly, persian = true))
    }
}
