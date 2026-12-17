package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.contract.PackVerifier as V
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.lessonHighlights
import com.hydro.reedance.install.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Song packs (Studio 1.0.72, PACK_FILE_NAMES_FA.md): the golden `lesson.json`, the mandatory `release` block, the
 * `v000003.rdpack` / `01.rdpack` names and packs installed straight from `packageUrl`. Deterministic packs: no hash in
 * names, catalogs or on the device.
 */
class DirectSongPackTest {
    private val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
    private val validator = LessonValidation(schema)
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private val sample: JsonObject get() = V.strictJson(bytes("android-0.1.7-sample.lesson.json"), 4194304)
    private val noRelease: JsonObject get() = V.strictJson(bytes("lesson.json"), 4194304) // a lesson without `release`
    private fun check(lesson: JsonObject, version: Long = 8) { validator.validate(lesson); validator.semantics(lesson); validator.release(lesson, version) }
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }
    private fun rejectWith(message: String, block: () -> Unit) {
        try { block() } catch(error: Exception) { assertEquals(message, error.message); return }; fail("Expected rejection: $message")
    }
    // A real Studio song pack (contracts/v1/fixtures/android-packs): quiet-step version 2.
    private val packName = "v000002.rdpack"
    /** The retired release date key, built so the removed name never appears in the source. */
    private val datedKey = "released" + "At"

    @Test fun goldenStudioSampleIsAcceptedWithReleaseHighlightsAndStoryWords() {
        val lesson = sample
        check(lesson)
        assertEquals(8L, lesson.obj("release").n("contentVersionCode"))
        assertEquals(listOf("en:keep", "en:step"), lesson.lessonHighlights()!!.vocabulary.map { it.id })
    }

    /** §5 case 8: a lesson without `release` passes the schema (the block is optional there) but is never installed. */
    @Test fun aLessonWithoutReleaseIsRefused() {
        val lesson = noRelease
        validator.validate(lesson); validator.semantics(lesson)
        reject { validator.release(lesson, 1) }
        try { DirectSongPack.version(lesson); fail("Expected rejection") } catch(error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("release"))
        }
    }

    @Test fun appSchemaMergesAllThreeStudioFragments() {
        val defs = schema.obj("\$defs")
        val release = JsonParser.parseString(File("../../contracts/v1/fragments/lesson-release.fragment.json").readText()).asJsonObject
        assertEquals(release.obj("\$defs").obj("release"), defs.obj("release"))
        assertEquals(release.obj("properties").obj("release"), schema.obj("properties").obj("release"))
        val story = JsonParser.parseString(File("../../contracts/v1/fragments/lesson-story-words.fragment.json").readText()).asJsonObject
        assertEquals(story.obj("defs").obj("storyGloss").obj("properties").obj("lexemeId"), defs.obj("storyGloss").obj("properties").obj("lexemeId"))
        assertFalse(defs.obj("storyGloss").get("additionalProperties").asBoolean)
        val highlights = JsonParser.parseString(File("../../contracts/v1/fragments/lesson-highlights.fragment.json").readText()).asJsonObject
        highlights.obj("\$defs").entrySet().forEach { (name, definition) -> assertEquals(name, definition, defs.get(name)) }
        assertEquals(File("src/main/assets/lesson.schema.json").readText(), File("../../contracts/v1/lesson.schema.json").readText())
    }


    @Test fun releaseBlockIsStrict() {
        fun withRelease(change: JsonObject.() -> Unit) = sample.apply { obj("release").change() }
        reject { validator.validate(withRelease { addProperty("channel", "beta") }) }
        reject { validator.validate(withRelease { addProperty("contentVersionCode", 0) }) }
        reject { validator.validate(withRelease { addProperty("displayVersion", "1.2") }) }
        reject { validator.validate(withRelease { addProperty("displayVersion", "01.2.0") }) }
        reject { validator.validate(withRelease { remove("displayVersion") }) }
        reject { validator.validate(withRelease { remove("contentVersionCode") }) }
        // Studio 1.0.72 has no release date: a lesson that still carries one is refused.
        reject { validator.validate(withRelease { addProperty(datedKey, "2026-11-25T10:00:00.250Z") }) }
        validator.validate(sample)
        // The version inside the pack must be the one it is installed as.
        reject { validator.release(sample, 7) }
        reject { validator.release(sample, 9) }
        // Unknown keys anywhere else are still refused.
        reject { validator.validate(sample.apply { addProperty("unknown", true) }) }
    }

    @Test fun storyWordsMayOnlyLinkCardsHeardInTheSong() {
        fun firstWord(lesson: JsonObject): JsonObject =
            lesson.obj("story").getAsJsonArray("pages")[0].asJsonObject.a("lines")[0].a("words")[0]
        // Another key on a story word is still refused by the schema.
        reject { validator.validate(sample.apply { firstWord(this).addProperty("bold", true) }) }
        // Unknown card.
        val unknown = sample.apply { firstWord(this).addProperty("lexemeId", "en:missing") }
        validator.validate(unknown)
        rejectWith("Unknown story word") { validator.semantics(unknown) }
        // A card that is in vocabulary but on no lyric token.
        val unlinked = sample.apply {
            a("vocabulary").first { it.s("lexemeId") == "en:step" }.deepCopy().let { card ->
                card.addProperty("lexemeId", "en:spare"); card.addProperty("lemma", "spare"); card.addProperty("normalizedKey", "spare")
                getAsJsonArray("vocabulary").add(card)
            }
            firstWord(this).addProperty("lexemeId", "en:spare")
        }
        validator.validate(unlinked)
        rejectWith("Story word not in the song") { validator.semantics(unlinked) }
        // "Hope" links en:hope, which is then only heard on a lyric line in another language.
        val foreign = sample.apply { a("lyrics")[1].addProperty("language", "ko") }
        validator.validate(foreign)
        // Studio 1.0.74: a sentence (or a note) on that line is refused first; it teaches nothing in another language.
        rejectWith("Sentence links an unknown line") { validator.semantics(foreign) }
        val foreignStoryOnly = foreign.deepCopy().apply {
            a("sentences")[0].remove("lineId")
            getAsJsonArray("notes").remove(1) // note-keep-alive names line-2
        }
        validator.validate(foreignStoryOnly)
        rejectWith("Story word not in the song") { validator.semantics(foreignStoryOnly) }
        val foreignNote = foreign.deepCopy().apply { a("sentences")[0].remove("lineId") }
        rejectWith("Note links an unknown line") { validator.semantics(foreignNote) }
    }


    /** §5 case 5: only `v` + 6..10 digits (canonical, 1..2^31-1) is a versioned name; simple names are allowed. */
    @Test fun packNamesAreParsedStrictly() {
        assertEquals(3, DirectSongPack.fileName("v000003.rdpack").version)
        assertEquals(2, DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/07/$packName").version)
        assertEquals(1234567, DirectSongPack.parse("https://dl.reedance.ir/a/v1234567.rdpack").version)
        assertEquals(2147483647, DirectSongPack.fileName("v2147483647.rdpack").version)
        // Our host layout: a simple name replaced in place on every release. The version comes from inside.
        assertEquals(DirectSongPack.PackName(null), DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack"))
        assertEquals(DirectSongPack.PackName(null), DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/12/a-year-without-rain.rdpack"))
        assertEquals(DirectSongPack.PackName(null), DirectSongPack.fileName("video_1.rdpack"))
        for(bad in listOf(
            "v3.rdpack", // too few digits
            "v0000003.rdpack", // padded beyond 6 digits
            "v000003-${"a".repeat(64)}.rdpack", // the retired hash name
            "v000000.rdpack", // version 0
            "v9999999999.rdpack", // above Int.MAX_VALUE
            "v01.rdpack", // v + digit is reserved for complete versioned names
            "V000003.rdpack",
            "01.zip", "A Year.rdpack", ".rdpack", "-01.rdpack", "${"a".repeat(65)}.rdpack",
        )) reject { DirectSongPack.fileName(bad) }
        for(bad in listOf(
            "http://dl.reedance.ir/songs/en/01/07/$packName", // not https
            "http://dl.reedance.ir/songs/en/01/07/07.rdpack",
            "https://dl.reedance.ir/songs/$packName?x=1",
            "https://dl.reedance.ir/songs/01.rdpack#x",
            "https://user@dl.reedance.ir/songs/$packName",
            "https:///songs/01.rdpack",
            "https://dl.reedance.ir/songs/v000003-${"a".repeat(64)}.rdpack",
        )) reject { DirectSongPack.parse(bad) }
        val direct = JsonObject().apply { addProperty("language", "en"); addProperty("packageUrl", "https://dl.reedance.ir/x/$packName"); addProperty("packageVersion", 2) }
        assertTrue(DirectSongPack.installable(direct))
        assertTrue(DirectSongPack.installable(JsonObject().apply { addProperty("packageUrl", "https://dl.reedance.ir/songs/en/01/01/01.rdpack"); addProperty("packageVersion", 1) }))
        assertFalse(DirectSongPack.installable(direct.deepCopy().apply { addProperty("packageVersion", 3) })) // the name says 2
        assertFalse(DirectSongPack.installable(direct.deepCopy().apply { remove("packageVersion") })) // never guessed
        assertFalse(DirectSongPack.installable(JsonObject().apply { addProperty("packageUrl", "http://dl.reedance.ir/songs/en/01/01/01.rdpack"); addProperty("packageVersion", 1) }))
        assertFalse(DirectSongPack.installable(JsonObject().apply { addProperty("language", "en") }))
    }

    @Test fun bundledCatalogAnnouncesVersionOneForEverySong() {
        val distribution = JsonParser.parseString(File("src/main/assets/pack_distribution_default.json").readText()).asJsonObject
        val songs = distribution.obj("songs").entrySet()
        assertEquals(6, songs.size)
        songs.forEach { (id, source) ->
            val record = source.asJsonObject
            assertEquals(id, 1, PackVersions.version(record))
            assertTrue(id, DirectSongPack.installable(record))
            assertEquals(id, null, DirectSongPack.parse(record.s("packageUrl")).version) // simple names: NN.rdpack
        }
    }

    @Test fun versionComesFromInsideThePackAndMustMatchTheNameAndCatalog() {
        assertEquals(8, DirectSongPack.version(sample))
        val simple = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
        DirectSongPack.check(8, simple, 8)
        DirectSongPack.check(8, DirectSongPack.fileName("v000008.rdpack"), 8)
        DirectSongPack.check(8, DirectSongPack.fileName("v000008.rdpack"), null) // bundled: no catalog
        reject { DirectSongPack.check(8, DirectSongPack.fileName("v000007.rdpack"), 7) } // name ≠ inside
        reject { DirectSongPack.check(9, simple, 8) } // the pack is newer than the catalog announces
        reject { DirectSongPack.version(sample.apply { obj("release").addProperty("contentVersionCode", 0) }) }
    }

    @Test fun directPackDecryptsValidatesAndRejectsTampering() = runBlocking {
        val pack = bytes("android-packs/song/$packName")
        val key = mapOf("enc-main" to PackDistributionKey.load("enc-main"))
        val root = java.nio.file.Files.createTempDirectory("direct-pack-test").toFile()
        try {
            val zip = File(root, "authenticated.zip").apply { writeBytes(V.decrypt(pack, key)) }
            val content = File(root, "content")
            StrictPackZip.extract(zip, content)
            val lesson = V.strictJson(File(content, "lesson.json").readBytes(), 4194304)
            val version = DirectSongPack.version(lesson)
            assertEquals(2, version)
            check(lesson, version.toLong())
            DirectSongPack.check(version, DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/07/$packName"), 2)
            assertEquals("quiet-step", lesson.s("songId"))
            assertEquals("en", lesson.s("targetLanguage"))
            // Deterministic: the same pack hosted under a simple name (simple/song-v2/01.rdpack) is the same bytes.
            assertArrayEquals(pack, bytes("android-packs/simple/song-v2/01.rdpack"))
            DirectSongPack.check(version, DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack"), 2)
            // One flipped byte: AES-GCM refuses the bytes (no whole-file hash is needed for that).
            val tampered = pack.copyOf().also { it[it.size - 40] = (it[it.size - 40].toInt() xor 1).toByte() }
            reject { V.decrypt(tampered, key) }
        } finally { root.deleteRecursively() }
    }
}
