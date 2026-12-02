package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.storedTargetLanguage
import com.hydro.reedance.domain.TARGET_LANGUAGES
import com.hydro.reedance.domain.TARGET_LANGUAGE_CODES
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

    @Test fun pickerKeepsOnlyEnglishAndTurkishOpen() {
        assertEquals(listOf("en", "tr"), TARGET_LANGUAGES.filter { it.launched }.map { it.code })
    }

    @Test fun schemaIsTheStudio1017CopyInBothPlaces() {
        val bytes = schemaFile.readBytes()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("19f7705b4199f33289e25004e7d84cbce8fa0e91dd5086e2e6b9d8d45ea6413a", sha)
        assertArrayEquals(bytes, File("../../contracts/v1/lesson.schema.json").readBytes())
    }

    @Test fun savedNewLanguagesSurviveReload() {
        for(code in listOf("ru", "de", "fr", "tr", "es", "ko", "en")) assertEquals(code, storedTargetLanguage(code))
        assertEquals("en", storedTargetLanguage("it"))
        assertEquals("en", storedTargetLanguage(null))
    }
}
