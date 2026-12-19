package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.contract.PackVerifier as V
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Teaching languages (docs/interop/TEACHING_LANGUAGES_FA.md, Studio 1.0.75): `lang-XX.json` entries in a song pack
 * (§7: names, at most ten, at most twenty entries) and the lesson the app opens for a teaching language (§6), with the
 * silent fallback to `lesson.json`.
 */
class TeachingLanguagesTest {
    private val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    /** quiet-step, contentVersionCode 8: the base lesson.json. */
    private val base: JsonObject get() = V.strictJson(bytes("android-0.1.7-sample.lesson.json"), 4194304)
    /** The same lesson translated to Turkish: only the `*Fa` slots change. */
    private fun turkish(): JsonObject = base.apply {
        getAsJsonArray("lyrics")[0].asJsonObject.addProperty("translationFa", "Sakin bir adım.")
        getAsJsonArray("sentences")[0].asJsonObject.addProperty("translationFa", "Umudu canlı tutuyorum.")
    }
    private fun JsonObject.bytes() = toString().toByteArray()
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }

    private fun zip(root: File, names: List<String>): File = File(root, "p-${names.hashCode()}.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { output ->
            names.forEach { name ->
                val data = "{}".toByteArray()
                output.putNextEntry(java.util.zip.ZipEntry(name).apply {
                    method = java.util.zip.ZipEntry.STORED
                    size = data.size.toLong()
                    crc = java.util.zip.CRC32().apply { update(data) }.value
                })
                output.write(data); output.closeEntry()
            }
        }
    }
    private val tenLanguages = listOf("tr", "ja", "ar", "de", "es", "fr", "it", "ko", "ru", "zh").map { "lang-$it.json" }
    /** The full song pack of Studio 1.0.76: lesson + audio + cover + the one voice take. */
    private val fullSong = listOf("lesson.json", "audio.mp3", "cover.jpg", "voice.mp3")

    @Test fun languageEntriesAreKnownZipNamesUpToTenAndTwentyEntries() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("lang-zip").toFile()
        try {
            val one = File(root, "one")
            StrictPackZip.extract(zip(root, listOf("lesson.json", "audio.mp3", "lang-tr.json")), one)
            assertTrue(File(one, "lang-tr.json").isFile)
            // A three-letter code is a language too.
            StrictPackZip.extract(zip(root, listOf("lesson.json", "audio.mp3", "lang-fil.json")), File(root, "fil"))
            // A full pack: lesson + audio + cover + one voice take + ten languages = 14 real entries (hard cap 20, §7).
            val full = File(root, "full")
            StrictPackZip.extract(zip(root, fullSong + tenLanguages), full)
            assertEquals(14, full.list()!!.size)
            // 11 to 20 entries also open without voices.
            StrictPackZip.extract(zip(root, listOf("lesson.json", "audio.mp3") + tenLanguages), File(root, "twelve"))
        } finally { root.deleteRecursively() }
    }

    @Test fun malformedLanguageNamesTooManyLanguagesAndTwentyOneEntriesAreRefused() {
        val root = java.nio.file.Files.createTempDirectory("lang-zip-bad").toFile()
        try {
            for(name in listOf("lang-tr.JSON", "language-tr.json", "lang-TR.json", "lang-t.json", "lang-turk.json", "lang_tr.json", "lang-tr.jsn", "langtr.json")) {
                reject { runBlocking { StrictPackZip.extract(zip(root, listOf("lesson.json", "audio.mp3", name)), File(root, "x-$name")) } }
            }
            // Eleven languages, even inside the 20-entry cap.
            reject { runBlocking { StrictPackZip.extract(zip(root, listOf("lesson.json", "audio.mp3") + tenLanguages + "lang-nl.json"), File(root, "eleven")) } }
            // 21 entries.
            reject { runBlocking { StrictPackZip.extract(zip(root, fullSong + tenLanguages + "lang-nl.json"), File(root, "too-many")) } }
            // A language file never replaces lesson.json.
            reject { runBlocking { StrictPackZip.extract(zip(root, listOf("lang-tr.json", "audio.mp3")), File(root, "no-lesson")) } }
        } finally { root.deleteRecursively() }
    }

    @Test fun aSoundLanguageFileIsTheWholeLessonInThatLanguage() {
        val files = mapOf("lang-tr.json" to turkish().bytes())
        val chosen = TeachingLanguages.select(base, "tr", 8, validator, read = { files[it] })
        assertEquals("lang-tr.json", chosen.languageFile)
        assertTrue(chosen.persianSlots) // the *Fa slots of the language file hold Turkish
        assertEquals("Sakin bir adım.", chosen.lesson.a("lyrics")[0].s("translationFa"))
        assertEquals("Umudu canlı tutuyorum.", chosen.lesson.a("sentences")[0].s("translationFa"))
        assertEquals("One calm step.", chosen.lesson.a("lyrics")[0].s("translationEn")) // *En stays English
    }

    @Test fun persianAndEnglishReadTheBaseLessonAndAMissingFileFallsBackToEnglish() {
        val files = mapOf("lang-tr.json" to turkish().bytes())
        var reads = 0
        val fa = TeachingLanguages.select(base, "fa", 8, validator, read = { reads++; files[it] })
        assertTrue(fa.persianSlots); assertNull(fa.languageFile)
        assertEquals("یک قدم آرام.", fa.lesson.a("lyrics")[0].s("translationFa"))
        val en = TeachingLanguages.select(base, "en", 8, validator, read = { reads++; files[it] })
        assertFalse(en.persianSlots); assertNull(en.languageFile)
        assertEquals(0, reads) // Persian and English never look for a file
        // Japanese is not in this pack: lesson.json with its English slots.
        val ja = TeachingLanguages.select(base, "ja", 8, validator, read = { files[it] })
        assertFalse(ja.persianSlots); assertNull(ja.languageFile)
        assertEquals(base, ja.lesson)
    }

    @Test fun aBrokenLanguageFileFallsBackSilentlyAndIsLogged() {
        val broken = linkedMapOf(
            "not JSON" to "{ nope".toByteArray(),
            "schema" to turkish().apply { remove("vocabulary") }.bytes(),
            "songId" to turkish().apply { addProperty("songId", "other-song") }.bytes(),
            "locale" to turkish().apply { addProperty("locale", "en-US") }.bytes(),
            "version" to turkish().apply { obj("release").addProperty("contentVersionCode", 9) }.bytes(),
            "line order" to turkish().apply {
                val lyrics = getAsJsonArray("lyrics"); val first = lyrics[0]; lyrics[0] = lyrics[1]; lyrics[1] = first
            }.bytes(),
            "media" to turkish().apply { obj("media").obj("audio").addProperty("sha256", "0".repeat(64)) }.bytes(),
        )
        for((case, data) in broken) {
            val logged = mutableListOf<String>()
            val chosen = TeachingLanguages.select(base, "tr", 8, validator, read = { if(it == "lang-tr.json") data else null }, log = { logged += it })
            assertNull(case, chosen.languageFile)
            assertFalse(case, chosen.persianSlots)
            assertEquals(case, base, chosen.lesson)
            assertEquals(case, 1, logged.size)
            assertTrue(case, logged.single().startsWith("lang-tr.json: "))
        }
        // A read error is the same silent fallback.
        val chosen = TeachingLanguages.select(base, "tr", 8, validator, read = { throw java.io.IOException("gone") })
        assertEquals(base, chosen.lesson)
    }

    @Test fun languagesComeFromTheFileNamesOfThePack() {
        assertEquals(listOf("ja", "tr"), TeachingLanguages.available(
            listOf("lesson.json", "audio.mp3", "lang-tr.json", "lang-ja.json", "lang-fa.json", "lang-en.json", "lang-tr.JSON", "voice-v-1.mp3")))
        assertEquals(emptyList<String>(), TeachingLanguages.available(listOf("lesson.json", "audio.wav")))
        assertEquals("tr", TeachingLanguages.code("lang-tr.json"))
        assertNull(TeachingLanguages.code("language-tr.json"))
        assertEquals("lang-tr.json", TeachingLanguages.fileName("tr"))
    }
}
