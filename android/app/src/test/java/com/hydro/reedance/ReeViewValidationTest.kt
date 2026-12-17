package com.hydro.reedance

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Schema + RV1..RV12 (REEVIEW_ANDROID_FA.md §5) on the Studio fixture and broken copies. */
class ReeViewValidationTest {
    private val spec = ReeViewPackSpec("en-the-lighthouse-keeper", "en", "", 1, 1)
    private val validator = ReeViewFixtures.validator

    private fun accepts(film: JsonObject): Boolean = try {
        ReeViewValidation.schema(validator, film); ReeViewValidation.semantics(film, spec); true
    } catch(_: IllegalArgumentException) { false }
    private fun schemaAccepts(film: JsonObject) = try { ReeViewValidation.schema(validator, film); true } catch(_: IllegalArgumentException) { false }
    private fun broken(edit: (JsonObject) -> Unit) = ReeViewFixtures.film.also(edit)
    private fun card(film: JsonObject, i: Int = 0): JsonObject = film.getAsJsonArray("cards")[i].asJsonObject
    private fun line(film: JsonObject, c: Int = 0, l: Int = 0): JsonObject = card(film, c).getAsJsonArray("lines")[l].asJsonObject
    private fun first(film: JsonObject, section: String, c: Int = 0): JsonObject = card(film, c).getAsJsonArray(section)[0].asJsonObject

    @Test fun bundledSchemaIsTheContractCopy() {
        assertEquals(File("../../contracts/reeview/reeview.android.schema.json").readText(), File("src/main/assets/reeview.schema.json").readText())
    }

    @Test fun publishedFixtureIsValid() {
        val film = ReeViewFixtures.film
        ReeViewValidation.schema(validator, film)
        ReeViewValidation.semantics(film, spec)
        ReeViewValidation.semantics(film.apply { addProperty("contentVersionCode", 2) }, spec.copy(version = 2))
    }

    @Test fun theVersionInsideIsTheCatalogVersion() {
        // A simple name (01.rdpack): the catalog's packageVersion is the version; lower is a stale host, higher is RV1.
        val simple = spec.copy(url = "https://dl.reedance.ir/reeview/01/01.rdpack", version = 7)
        ReeViewValidation.semantics(ReeViewFixtures.film.apply { addProperty("contentVersionCode", 7) }, simple)
        val stale = runCatching { ReeViewValidation.semantics(ReeViewFixtures.film.apply { addProperty("contentVersionCode", 6) }, simple) }
        assertTrue("${stale.exceptionOrNull()}", stale.exceptionOrNull() is StaleHostException)
        val higher = runCatching { ReeViewValidation.semantics(ReeViewFixtures.film.apply { addProperty("contentVersionCode", 8) }, simple) }
        assertEquals(ReeViewValidation.RV1, higher.exceptionOrNull()?.message)
        val zero = runCatching { ReeViewValidation.semantics(ReeViewFixtures.film.apply { addProperty("contentVersionCode", 0) }, simple) }
        assertEquals(ReeViewValidation.RV1, zero.exceptionOrNull()?.message)
        // A versioned name must equal the version inside, even when that is lower (never a "stale host").
        val versioned = spec.copy(url = "https://dl.reedance.ir/reeview/v000004.rdpack", version = 4)
        val named = runCatching { ReeViewValidation.semantics(ReeViewFixtures.film.apply { addProperty("contentVersionCode", 3) }, versioned) }
        assertEquals(ReeViewValidation.RV1, named.exceptionOrNull()?.message)
    }

    /** The 20 mutations of the Studio test (tests/reeview-fixtures.test.ts, `broken`). */
    @Test fun studioBrokenCopiesAreRefused() {
        val mutations: List<Pair<String, (JsonObject) -> Unit>> = listOf(
            "unknown top-level key" to { f -> f.addProperty("extra", 1) },
            "unknown card key" to { f -> card(f).addProperty("extra", 1) },
            "contentType" to { f -> f.addProperty("contentType", "lesson") },
            "schemaVersion 2" to { f -> f.addProperty("schemaVersion", 2) },
            "contentVersionCode 0" to { f -> f.addProperty("contentVersionCode", 0) },
            "contentVersionCode 1.5" to { f -> f.addProperty("contentVersionCode", 1.5) },
            "movieId pattern" to { f -> f.addProperty("movieId", "xx-film") },
            "level" to { f -> f.addProperty("level", "D1") },
            "no cards" to { f -> f.add("cards", JsonArray()) },
            "36 cards" to { f -> val c = card(f); f.add("cards", JsonArray().apply { repeat(36) { add(c.deepCopy()) } }) },
            "clip path" to { f -> card(f).obj("clip").addProperty("path", "clip-1.mp4") },
            "clip mime" to { f -> card(f).obj("clip").addProperty("mimeType", "video/webm") },
            "clip sha256" to { f -> card(f).obj("clip").addProperty("sha256", "ABC") },
            "clip duration" to { f -> card(f).obj("clip").addProperty("durationMs", 500) },
            "clip without width" to { f -> card(f).obj("clip").remove("width") },
            "line without tokens" to { f -> line(f).add("tokens", JsonArray()) },
            "line id" to { f -> line(f).addProperty("id", "l-1") },
            "note kind" to { f -> first(f, "notes").addProperty("kind", "joke") },
            "question type" to { f -> first(f, "questions").addProperty("type", "quiz") },
            "question extra key" to { f -> first(f, "questions").addProperty("extra", 1) },
            // Studio 1.0.74: a card's `idioms` became `sentences` (with a required kind); the old shape is refused.
            "card idioms" to { f -> card(f).add("idioms", card(f).getAsJsonArray("sentences").deepCopy()) },
            "sentence kind" to { f -> first(f, "sentences").remove("kind") },
            "11 sentences" to { f -> val s = first(f, "sentences"); card(f).add("sentences", JsonArray().apply { repeat(11) { add(s.deepCopy()) } }) },
        )
        assertEquals(23, mutations.size)
        for((name, mutate) in mutations) assertFalse("Android must refuse: $name", accepts(broken(mutate)))
        // Like the Studio test, these are schema failures (the Android evaluator alone refuses them).
        for((name, mutate) in mutations.filter { it.first != "line id" }) assertFalse("schema must refuse: $name", schemaAccepts(broken(mutate)))
    }

    private fun rv(expected: String, edit: (JsonObject) -> Unit, spec: ReeViewPackSpec = this.spec) {
        val film = broken(edit)
        ReeViewValidation.schema(validator, film) // still schema-valid: only the RV rule refuses it
        val error = assertThrows(IllegalArgumentException::class.java) { ReeViewValidation.semantics(film, spec) }
        assertEquals(expected, error.message)
    }

    @Test fun eachRuleRefusesWithItsBilingualMessage() {
        rv(ReeViewValidation.RV1, { it.addProperty("contentVersionCode", 3) })
        rv(ReeViewValidation.RV2, { }, spec.copy(movieId = "en-another-film"))
        rv(ReeViewValidation.RV2, { }, spec.copy(language = "es"))
        rv(ReeViewValidation.RV2, { it.addProperty("targetLanguage", "es") })
        rv(ReeViewValidation.RV3, { f -> f.getAsJsonArray("speakers").add(f.getAsJsonArray("speakers")[0].deepCopy()) })
        rv(ReeViewValidation.RV3, { f -> line(f).addProperty("speakerId", "nobody") })
        rv(ReeViewValidation.RV4, { f -> card(f).addProperty("id", "c-2"); card(f).obj("clip").addProperty("path", "clip-c-2.mp4") })
        rv(ReeViewValidation.RV4, { f -> card(f).obj("clip").addProperty("path", "clip-c-2.mp4") })
        rv(ReeViewValidation.RV5, { f -> line(f).addProperty("id", "c-1-l-2") })
        rv(ReeViewValidation.RV5, { f -> line(f, 0, 1).addProperty("startMs", 600); line(f, 0, 1).addProperty("endMs", 3000) })
        rv(ReeViewValidation.RV6, { f -> line(f, 0, 3).addProperty("endMs", 18151) })
        rv(ReeViewValidation.RV6, { f -> line(f).addProperty("endMs", 700) })
        rv(ReeViewValidation.RV7, { f -> first(f, "grammar").add("lineIds", JsonArray().apply { add("c-2-l-1") }) })
        rv(ReeViewValidation.RV7, { f -> first(f, "sentences").addProperty("lineId", "c-1-l-9") })
        rv(ReeViewValidation.RV7, { f -> first(f, "notes").add("lineIds", JsonArray().apply { add("c-2-l-1") }) })
        rv(ReeViewValidation.RV7, { f -> first(f, "questions").addProperty("lineId", "c-2-l-1") })
        rv(ReeViewValidation.RV8, { f -> first(f, "vocabulary").addProperty("lexemeId", "es:look") })
        rv(ReeViewValidation.RV8, { f -> line(f).getAsJsonArray("tokens")[1].asJsonObject.addProperty("lexemeId", "fr:look") })
        rv(ReeViewValidation.RV9, { f -> first(f, "sentences").addProperty("id", first(f, "grammar").s("id")) })
        rv(ReeViewValidation.RV9, { f -> first(f, "notes").addProperty("id", first(f, "sentences").s("id")) })
        rv(ReeViewValidation.RV10, { f -> first(f, "questions").addProperty("correctId", "z") })
        rv(ReeViewValidation.RV11, { f -> card(f, 1).obj("clip").addProperty("sourceStartMs", 1) })
    }

    // Studio 1.0.74: a note without lineIds is about the whole scene and is valid.
    @Test fun aNoteWithoutLinesIsAboutTheWholeScene() {
        val film = broken { f -> first(f, "notes").remove("lineIds"); first(f, "notes").addProperty("titleEn", "Whole scene") }
        assertTrue(accepts(film))
    }

    @Test fun clipSetMustMatchTheCards() = ReeViewFixtures.temp<Unit> { root -> // <Unit>: JUnit 4 needs a void test method
        val film = ReeViewFixtures.film
        fun dir(vararg names: String) = File(root, "d${names.size}-${names.hashCode()}").apply {
            mkdirs(); names.forEach { File(this, it).writeBytes(ByteArray(2048)) }
        }
        val all = arrayOf("reeview.json") + (1..5).map { "clip-c-$it.mp4" }
        assertEquals((1..5).map { "c-$it" }, ReeViewValidation.mediaFiles(dir(*all), film).keys.toList())
        val missing = assertThrows(IllegalArgumentException::class.java) { ReeViewValidation.mediaFiles(dir(*all.dropLast(1).toTypedArray()), film) }
        assertEquals(ReeViewValidation.RV12, missing.message)
        val extra = assertThrows(IllegalArgumentException::class.java) { ReeViewValidation.mediaFiles(dir(*(all + "clip-c-6.mp4")), film) }
        assertEquals(ReeViewValidation.RV12, extra.message)
        // A clip below 1 KiB is not a clip.
        val tiny = dir(*all).also { File(it, "clip-c-3.mp4").writeBytes(ByteArray(10)) }
        assertThrows(IllegalArgumentException::class.java) { ReeViewValidation.mediaFiles(tiny, film) }
    }

    @Test fun clipChecks() {
        val clip = card(ReeViewFixtures.film).obj("clip")
        ReeViewValidation.checkClipMetadata("c-1", clip, "yes", "yes", "160", "90", "18500")
        for(args in listOf(listOf("no", "yes", "160", "90", "18100"), listOf("yes", null, "160", "90", "18100"),
            listOf("yes", "yes", "162", "90", "18100"), listOf("yes", "yes", "160", "92", "18100"),
            listOf("yes", "yes", "160", "90", "19101"), listOf("yes", "yes", "160", "90", "0"), listOf("yes", "yes", "160", "90", null))) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                ReeViewValidation.checkClipMetadata("c-1", clip, args[0], args[1], args[2], args[3], args[4])
            }
            assertEquals("کلیپ کارت c-1 سالم نیست / Clip of c-1 is damaged", error.message)
        }
    }
}
