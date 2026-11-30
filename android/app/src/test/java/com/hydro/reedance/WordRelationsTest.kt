package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.install.LessonValidation
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class WordRelationsTest {
    private val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
    private fun lesson() = javaClass.getResourceAsStream("/lesson.json")!!.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    private fun related(text: String) = com.google.gson.JsonObject().apply {
        addProperty("text", text); addProperty("translationFa", "آرام"); addProperty("translationEn", "calm")
    }
    private fun fixture() = lesson().apply {
        a("vocabulary").first().apply {
            add("synonyms", com.google.gson.JsonArray().apply { add(related("serene")) })
            add("antonyms", com.google.gson.JsonArray().apply { add(related("noisy")) })
        }
    }
    @Test fun acceptsLegacyAndStudioFormat() {
        for(d in listOf(lesson(), fixture())) { validator.validate(d); validator.semantics(d) }
        val linked = fixture()
        linked.a("vocabulary").first().a("synonyms").single().addProperty("lexemeId", linked.a("vocabulary")[1].s("lexemeId"))
        validator.validate(linked); validator.semantics(linked)
    }
    @Test fun rejectsShapeErrors() {
        fun rejects(change: (com.google.gson.JsonObject) -> Unit) {
            val d = fixture(); change(d.a("vocabulary").first())
            assertThrows(IllegalArgumentException::class.java) { validator.validate(d) }
        }
        rejects { it.getAsJsonArray("synonyms").remove(0) }
        rejects { repeat(8) { n -> it.getAsJsonArray("synonyms").add(related("extra$n")) } }
        rejects { it.a("synonyms").single().addProperty("unknown", true) }
    }
    @Test fun rejectsNormalizedConflictsAndBadLinks() {
        fun rejects(change: (com.google.gson.JsonObject) -> Unit) {
            val d = fixture(); change(d.a("vocabulary").first())
            validator.validate(d)
            assertThrows(IllegalArgumentException::class.java) { validator.semantics(d) }
        }
        rejects { it.a("synonyms").single().addProperty("text", " ${it.s("lemma").uppercase()} ") }
        rejects { it.getAsJsonArray("synonyms").add(related(" SERENE ")) }
        rejects { it.a("antonyms").single().addProperty("text", "SERENE") }
        rejects { it.a("synonyms").single().addProperty("lexemeId", "en:does-not-exist") }
        rejects { it.a("synonyms").single().addProperty("lexemeId", it.s("lexemeId")) }
        rejects { it.a("synonyms").single().addProperty("lexemeId", "es:calma") }
    }
}
