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
 * Reedance Studio 1.0.31 song packs (Android 0.1.7): the golden `lesson.json` the studio writes, the `release`
 * block, `lexemeId` on story words, and packs installed straight from `packageUrl` without `latest.json`.
 */
class DirectSongPackTest {
    private val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
    private val validator = LessonValidation(schema)
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private val sample: JsonObject get() = V.strictJson(bytes("android-0.1.7-sample.lesson.json"), 4194304)
    private val legacy: JsonObject get() = V.strictJson(bytes("lesson.json"), 4194304) // a 0.1.6-era lesson
    private fun check(lesson: JsonObject, version: Long = 8) { validator.validate(lesson); validator.semantics(lesson); validator.release(lesson, version) }
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }
    private fun rejectWith(message: String, block: () -> Unit) {
        try { block() } catch(error: Exception) { assertEquals(message, error.message); return }; fail("Expected rejection: $message")
    }
    // A real Studio 1.0.61 song pack (contracts/v1/fixtures/android-packs, with access.tier): quiet-step version 2.
    private val packName = "v000002-15cf19166ba2640a3ca813c8573bf74f4a2690f8b35db8e71ef5ab925d53acc6.rdpack"

    @Test fun goldenStudioSampleIsAcceptedWithReleaseHighlightsAndStoryWords() {
        val lesson = sample
        check(lesson)
        assertEquals(8L, lesson.obj("release").n("contentVersionCode"))
        assertEquals(listOf("en:keep", "en:step"), lesson.lessonHighlights()!!.vocabulary.map { it.id })
        // A lesson from before Studio 1.0.31 (no release, no story word ids) is still valid.
        check(legacy, version = 1)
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
        reject { validator.validate(withRelease { addProperty("releasedAt", "2026-11-25T10:00:00") }) }
        reject { validator.validate(withRelease { remove("releasedAt") }) }
        validator.validate(withRelease { addProperty("releasedAt", "2026-11-25T10:00:00.250Z") })
        // The version inside the pack must be the one in the file name.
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
        rejectWith("Story word not in the song") { validator.semantics(foreign) }
    }

    @Test fun packNamesAreParsedStrictly() {
        val name = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/07/$packName")
        assertEquals(2, name.version)
        assertEquals(packName.substring(8, 72), name.sha256)
        assertEquals(1234567, DirectSongPack.parse("https://dl.reedance.ir/a/v1234567-${"a".repeat(64)}.rdpack").version)
        // Our host layout: a fixed name replaced in place on every release. Version and hash come from inside.
        assertEquals(DirectSongPack.PackName(null, null), DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack"))
        assertEquals(DirectSongPack.PackName(null, null), DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/12/a-year-without-rain.rdpack"))
        for(bad in listOf(
            "http://dl.reedance.ir/songs/en/01/07/$packName", // not https
            "http://dl.reedance.ir/songs/en/01/07/07.rdpack",
            "https://dl.reedance.ir/songs/en/01/07/07.zip",
            "https://dl.reedance.ir/songs/en/01/07/A Year.rdpack",
            "https://dl.reedance.ir/songs/en/01/07/.rdpack",
            "https://dl.reedance.ir/songs/v00008-${"a".repeat(64)}.rdpack", // looks versioned: 5 digits
            "https://dl.reedance.ir/songs/v0000008-${"a".repeat(64)}.rdpack", // padded beyond 6 digits
            "https://dl.reedance.ir/songs/v000000-${"a".repeat(64)}.rdpack", // version 0
            "https://dl.reedance.ir/songs/v9999999999-${"a".repeat(64)}.rdpack", // above Int.MAX_VALUE
            "https://dl.reedance.ir/songs/v000008-${"A".repeat(64)}.rdpack", // upper-case hash
            "https://dl.reedance.ir/songs/v000008.rdpack", // looks versioned, no hash
            "https://dl.reedance.ir/songs/$packName?x=1",
            "https://dl.reedance.ir/songs/01.rdpack#x",
            "https://user@dl.reedance.ir/songs/$packName",
        )) reject { DirectSongPack.parse(bad) }
        val direct = JsonObject().apply { addProperty("language", "en"); addProperty("packageUrl", "https://dl.reedance.ir/x/$packName") }
        assertTrue(DirectSongPack.isDirect(direct))
        assertTrue(DirectSongPack.isDirect(JsonObject().apply { addProperty("packageUrl", "https://dl.reedance.ir/songs/en/01/01/01.rdpack") }))
        assertFalse(DirectSongPack.isDirect(direct.deepCopy().apply { addProperty("manifestUrl", "https://dl.reedance.ir/x/latest.json") }))
        assertFalse(DirectSongPack.isDirect(direct.deepCopy().apply { addProperty("manifestAsset", "packs/x/latest.json") }))
        assertFalse(DirectSongPack.isDirect(JsonObject().apply { addProperty("packageUrl", "http://dl.reedance.ir/songs/en/01/01/01.rdpack") }))
        assertFalse(DirectSongPack.isDirect(JsonObject().apply { addProperty("language", "en") }))
    }

    @Test fun versionComesFromInsideThePackAndMustMatchAVersionedName() {
        assertEquals(8, DirectSongPack.version(sample, null)) // fixed name: release.contentVersionCode
        assertEquals(8, DirectSongPack.version(sample, 8))
        reject { DirectSongPack.version(sample, 7) }
        assertEquals(1, DirectSongPack.version(legacy, null)) // a pack from before Studio 1.0.28
        assertEquals(5, DirectSongPack.version(legacy, 5))
        val unknown = DirectSongPack.payload("quiet-step", "en", null, "a".repeat(64))
        assertFalse(unknown.has("contentVersionCode")) // set from the lesson after decryption
        assertEquals(3L, DirectSongPack.payload("quiet-step", "en", 3, "a".repeat(64)).n("contentVersionCode"))
    }

    @Test fun versionOnlyGrows() {
        DirectSongPack.check(8, null, null) // first install
        DirectSongPack.check(8, 7, 7) // update
        DirectSongPack.check(2, null, 1) // the old in-APK manifest saw v1; the new pack is v2
        DirectSongPack.check(1, null, 1) // seen (or removed) v1 again: same version, not a rollback
        reject { DirectSongPack.check(8, 8, 8) } // already installed
        reject { DirectSongPack.check(7, 8, 8) } // rollback after installing v8
        reject { DirectSongPack.check(7, null, 8) } // rollback after removal
        try { DirectSongPack.check(1, 1, 1); fail("Expected rejection") } catch(error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("already installed"))
        }
    }

    @Test fun directPackDecryptsValidatesAndRejectsTampering() = runBlocking {
        val name = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/07/$packName")
        val pack = bytes("android-packs/song/$packName")
        assertEquals(name.sha256, V.sha256(pack))
        val payload = DirectSongPack.payload("quiet-step", "en", name.version, V.sha256(pack)).apply { obj("package").addProperty("sizeBytes", pack.size) }
        assertEquals(2L, payload.n("contentVersionCode"))
        assertEquals("enc-main", payload.obj("package").s("encryptionKeyId"))
        val key = mapOf("enc-main" to PackDistributionKey.load("enc-main"))
        val root = java.nio.file.Files.createTempDirectory("direct-pack-test").toFile()
        try {
            val zip = File(root, "authenticated.zip").apply { writeBytes(V.decryptFixture(pack, payload, key)) }
            val content = File(root, "content")
            StrictPackZip.extract(zip, content)
            val lesson = V.strictJson(File(content, "lesson.json").readBytes(), 4194304)
            check(lesson, DirectSongPack.version(lesson, name.version).toLong())
            assertEquals("quiet-step", lesson.s("songId"))
            assertEquals("en", lesson.s("targetLanguage"))
            // The same bytes hosted under a fixed name (songs/en/01/01/01.rdpack): nothing known before the download,
            // the version (2) comes from release.contentVersionCode inside the authenticated pack.
            val fixed = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
            val fixedPayload = DirectSongPack.payload("quiet-step", "en", fixed.version, V.sha256(pack)).apply { obj("package").addProperty("sizeBytes", pack.size) }
            assertTrue(V.decryptFixture(pack, fixedPayload, key).contentEquals(zip.readBytes()))
            assertEquals(2, DirectSongPack.version(lesson, fixed.version))
            validator.release(lesson, 2)
            DirectSongPack.check(2, null, 1) // the removed in-APK manifest had recorded v1
            reject { DirectSongPack.check(2, 2, 2) }
            // One flipped byte: the hash in the name no longer matches, and AES-GCM refuses the bytes anyway.
            val tampered = pack.copyOf().also { it[it.size - 40] = (it[it.size - 40].toInt() xor 1).toByte() }
            assertNotEquals(name.sha256, V.sha256(tampered))
            val trusting = payload.deepCopy().apply { obj("package").addProperty("sha256", V.sha256(tampered)) }
            reject { V.decryptFixture(tampered, trusting, key) }
        } finally { root.deleteRecursively() }
    }
}
