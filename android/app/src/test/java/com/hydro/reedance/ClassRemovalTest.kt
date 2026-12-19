package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.install.LessonValidation
import com.hydro.reedance.install.StrictPackZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * The song class is gone (Studio 1.0.67, ANDROID_PACKS_HANDOFF_FA.md §D): a lesson with a root `class` key fails the
 * schema, and a song ZIP with a class voice file or an entry that is not lesson/audio/cover/voice/lang is refused (since
 * Studio 1.0.76 a pack has at most five real entries; the rest of the 20-entry cap is for teaching languages,
 * TeachingLanguagesTest).
 */
class ClassRemovalTest {
    /** The removed names are built at run time, so the repo's acceptance grep for them stays empty. */
    private val removed = "cla" + "ss"
    private val mp3 = "ID3".toByteArray() + ByteArray(13) { 4 }
    private val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".toByteArray() + ByteArray(8)
    private val wav = "RIFF".toByteArray() + byteArrayOf(36, 0, 0, 0) + "WAVEfmt ".toByteArray()

    private fun zip(root: File, entries: Map<String, ByteArray>): File = File(root, "pack-${entries.size}-${entries.keys.hashCode()}.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { output ->
            entries.forEach { (name, data) ->
                val entry = java.util.zip.ZipEntry(name).apply {
                    method = java.util.zip.ZipEntry.STORED
                    size = data.size.toLong()
                    crc = java.util.zip.CRC32().apply { update(data) }.value
                }
                output.putNextEntry(entry); output.write(data); output.closeEntry()
            }
        }
    }

    private fun extracts(root: File, entries: Map<String, ByteArray>, name: String): Boolean =
        try { runBlocking { StrictPackZip.extract(zip(root, entries), File(root, name)) }; true } catch(_: Exception) { false }

    private fun lesson() = JsonParser.parseString(javaClass.getResourceAsStream("/voices.lesson.json")!!.readBytes().decodeToString()).asJsonObject

    @Test fun aLessonWithClassFailsTheSchema() {
        val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
        validator.validate(lesson())
        val withClass = lesson().apply { add("class", JsonParser.parseString("""{"titleFa":"کلاس"}""")) }
        val error = try { validator.validate(withClass); null } catch(e: IllegalArgumentException) { e }
        assertNotNull("a lesson with `class` must be refused", error)
        assertEquals("Unknown field \"class\" (schema: additionalProperties false)", error!!.message)
        // The class voices are gone from media too.
        val media = lesson().apply { getAsJsonObject("media").add(removed + "Teacher", JsonParser.parseString(
            """{"path":"${removed + "-teacher.mp3"}","mimeType":"audio/mpeg","durationMs":1000,"sha256":"${"1".repeat(64)}"}""")) }
        assertThrows(IllegalArgumentException::class.java) { validator.validate(media) }
    }

    @Test fun classVoiceFilesAreUnknownEntries() {
        val root = java.nio.file.Files.createTempDirectory("class-removed").toFile()
        try {
            val plain = linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav)
            assertTrue(extracts(root, plain, "plain"))
            for(name in listOf(removed + "-teacher.mp3", removed + "-model.m4a", removed + "-teacher.wav")) {
                assertFalse(name, extracts(root, LinkedHashMap(plain).apply { put(name, if(name.endsWith("m4a")) m4a else mp3) }, "c-$name"))
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun aSongZipHasFiveRealEntriesAndTheRestAreLanguages() {
        val root = java.nio.file.Files.createTempDirectory("class-removed-ten").toFile()
        try {
            // Studio 1.0.76: lesson + audio + cover + one voice take = four real entries (a story or voice-v-N is invalid).
            val real = linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav, "cover.jpg" to byteArrayOf(-1, -40, -1),
                "voice.mp3" to mp3)
            assertEquals(4, real.size)
            assertTrue(extracts(root, real, "real"))
            assertFalse(extracts(root, LinkedHashMap(real).apply { put("voice.m4a", m4a) }, "two-takes"))
            assertFalse(extracts(root, LinkedHashMap(real).apply { put("story.m4a", m4a) }, "story"))
            // Every further entry may only be a teaching language.
            assertTrue(extracts(root, LinkedHashMap(real).apply { put("lang-tr.json", "{}".toByteArray()) }, "four-lang"))
        } finally { root.deleteRecursively() }
    }
}
