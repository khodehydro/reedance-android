package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.storedTargetLanguage
import com.hydro.reedance.domain.TARGET_LANGUAGES
import com.hydro.reedance.domain.TARGET_LANGUAGE_CODES
import com.hydro.reedance.domain.LAUNCHED_LANGUAGE_CODES
import com.hydro.reedance.domain.targetLanguageOf
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class TargetLanguagesTest {
    private val schemaFile = File("src/main/assets/lesson.schema.json")
    private val defs = JsonParser.parseString(schemaFile.readText()).asJsonObject.getAsJsonObject("\$defs")

    @Test fun codesAreTheSevenLanguagesInDisplayOrder() {
        assertEquals(listOf("en", "tr", "es", "ko", "de", "fr", "ru"), TARGET_LANGUAGES.map { it.code })
        assertEquals(TARGET_LANGUAGES.size, TARGET_LANGUAGE_CODES.size)
        assertEquals("German", targetLanguageOf("de")?.en)
        assertEquals("فرانسوی", targetLanguageOf("fr")?.fa)
        assertEquals("روسی", targetLanguageOf("ru")?.fa)
        assertNull(targetLanguageOf("it"))
    }

    @Test fun listMatchesTheLessonSchemaEnumAndLocalePattern() {
        val schemaCodes = defs.getAsJsonObject("language").getAsJsonArray("enum").map { it.asString }.toSet()
        assertEquals(schemaCodes, TARGET_LANGUAGE_CODES)
        val locale = Regex(defs.getAsJsonObject("locale").get("pattern").asString)
        val lexeme = Regex(defs.getAsJsonObject("lexemeId").get("pattern").asString)
        TARGET_LANGUAGES.forEach { language ->
            assertTrue(language.defaultLocale, locale.matches(language.defaultLocale))
            assertTrue(language.defaultLocale.startsWith(language.code + "-"))
            assertTrue(lexeme.matches(language.code + ":word"))
            assertNotEquals(0, language.flag)
            assertTrue(language.fa.isNotBlank() && language.en.isNotBlank() && language.emoji.isNotBlank())
        }
        assertFalse(lexeme.matches("ru:любовь"))
    }

    @Test fun pickerKeepsOnlyEnglishOpenAndTurkishIsComingSoon() {
        assertEquals(listOf("en"), TARGET_LANGUAGES.filter { it.launched }.map { it.code })
        assertEquals(setOf("en"), LAUNCHED_LANGUAGE_CODES)
        assertFalse(targetLanguageOf("tr")!!.launched)
    }

    // Studio's vendored schema (1.0.17, 19f7705b…) with the merged fragments up to Studio 1.0.62 (highlights, release,
    // story words, voices, practice v2, access), without the song class Studio 1.0.67 removed (handoff §D-1), and the
    // Studio 1.0.72 release block (both keys required, no release date) and Studio 1.0.74's sentences (one list with a
    // kind, no idioms), notes and highlights.sentences up to 8; the same pin as scripts/test_assets.py.
    @Test fun schemaIsThePinnedMergedCopyInBothPlaces() {
        val bytes = schemaFile.readBytes()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("97a3608d87ac55e6305873b3293009e1e22477e3083899a764205bc6bcd2d2e1", sha)
        assertArrayEquals(bytes, File("../../contracts/v1/lesson.schema.json").readBytes())
    }

    @Test fun onlyTheLaunchedLanguageSurvivesReload() {
        assertEquals("en", storedTargetLanguage("en"))
        // Turkish (chosen in an older version) and the coming-soon languages fall back to English.
        for(code in listOf("tr", "ru", "de", "fr", "es", "ko")) assertEquals("en", storedTargetLanguage(code))
        assertEquals("en", storedTargetLanguage("it"))
        assertEquals("en", storedTargetLanguage(null))
    }
}
