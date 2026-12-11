package com.hydro.reedance

import com.hydro.reedance.install.PackMedia
import com.hydro.reedance.install.StrictPackZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Song class pack files (docs/interop/SONG_CLASS_FA.md §3.3, §10.3 L3, §12.2): the two voices next to the song. */
class SongClassPackTest {
    private val mp3Id3 = "ID3".toByteArray() + ByteArray(13) { 4 }
    private val mp3Sync = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64) + ByteArray(12)
    private val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".toByteArray() + ByteArray(8)
    private val wav = "RIFF".toByteArray() + byteArrayOf(36, 0, 0, 0) + "WAVEfmt ".toByteArray()

    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }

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

    @Test fun classVoicesInMp3AndM4aPassTheZipAndMediaChecks() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("class-pack").toFile()
        try {
            // The full song pack: lesson, audio, cover, story and both class voices (6 entries; 17-character name).
            val out = File(root, "full")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav, "cover.jpg" to byteArrayOf(-1, -40, -1),
                "story.m4a" to m4a, "class-teacher.mp3" to mp3Id3, "class-model.m4a" to m4a)), out)
            assertArrayEquals(mp3Id3, File(out, "class-teacher.mp3").readBytes())
            PackMedia.checkTypeAndMagic("classTeacher", File(out, "class-teacher.mp3"), "audio/mpeg")
            PackMedia.checkTypeAndMagic("classModel", File(out, "class-model.m4a"), "audio/mp4")
            // MP3 frame sync (no ID3 tag) and WAV are accepted too.
            val other = File(root, "other")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.mp3" to mp3Sync,
                "class-teacher.wav" to wav, "class-model.mp3" to mp3Sync)), other)
            PackMedia.checkTypeAndMagic("classTeacher", File(other, "class-teacher.wav"), "audio/wav")
            PackMedia.checkTypeAndMagic("classModel", File(other, "class-model.mp3"), "audio/mpeg")
            // Wrong mime for the extension, or content that is not what the name says.
            reject { PackMedia.checkTypeAndMagic("classTeacher", File(out, "class-teacher.mp3"), "audio/mp4") }
            val fake = File(root, "class-model.m4a").apply { writeBytes(mp3Id3) }
            reject { PackMedia.checkTypeAndMagic("classModel", fake, "audio/mp4") }
            // Songs without a class are unchanged.
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav)), File(root, "plain"))
        } finally { root.deleteRecursively() }
    }

    @Test fun classVoicesComeAsAPairAndNeverInReeTalk() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("class-pack-bad").toFile()
        try {
            reject { runBlocking { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav,
                "class-teacher.mp3" to mp3Id3)), File(root, "one")) } }
            reject { runBlocking { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav,
                "class-teacher.mp3" to mp3Id3, "class-model.mp3" to mp3Id3, "class-model.m4a" to m4a)), File(root, "three")) } }
            reject { runBlocking { StrictPackZip.extract(zip(root, linkedMapOf("dialogue.json" to "{}".toByteArray(), "audio.wav" to wav,
                "class-teacher.mp3" to mp3Id3)), File(root, "reetalk"), reeTalk = true) } }
            reject { runBlocking { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav,
                "class-teachers.mp3" to mp3Id3, "class-model.mp3" to mp3Id3)), File(root, "name")) } }
        } finally { root.deleteRecursively() }
    }
}
