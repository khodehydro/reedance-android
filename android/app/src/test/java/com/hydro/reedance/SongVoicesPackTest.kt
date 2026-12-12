package com.hydro.reedance

import com.hydro.reedance.install.PackMedia
import com.hydro.reedance.install.StrictPackZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Teacher voice files in a song pack (docs/interop/SONG_VOICES_FA.md §3.3, §10.2): voice-v-1 … voice-v-6, up to 12 entries. */
class SongVoicesPackTest {
    private val mp3 = "ID3".toByteArray() + ByteArray(13) { 4 }
    private val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".toByteArray() + ByteArray(8)
    private val wav = "RIFF".toByteArray() + byteArrayOf(36, 0, 0, 0) + "WAVEfmt ".toByteArray()

    private fun reject(block: suspend () -> Unit) { try { runBlocking { block() } } catch(_: Exception) { return }; fail("Expected rejection") }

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

    private fun full(): LinkedHashMap<String, ByteArray> = linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav,
        "cover.jpg" to byteArrayOf(-1, -40, -1), "story.m4a" to m4a, "class-teacher.mp3" to mp3, "class-model.m4a" to m4a).apply {
        (1..6).forEach { put("voice-v-$it.mp3", mp3) }
    }

    @Test fun twelveEntriesWithSixVoiceBoxesPass() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("voices-pack").toFile()
        try {
            val out = File(root, "full")
            StrictPackZip.extract(zip(root, full()), out)
            assertArrayEquals(mp3, File(out, "voice-v-6.mp3").readBytes())
            PackMedia.checkTypeAndMagic("voice", File(out, "voice-v-1.mp3"), "audio/mpeg")
            // A song with only its voices; m4a and wav boxes.
            val small = File(root, "small")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.mp3" to mp3,
                "voice-v-1.m4a" to m4a, "voice-v-2.wav" to wav, "voice-v-3.mp3" to mp3)), small)
            PackMedia.checkTypeAndMagic("voice", File(small, "voice-v-1.m4a"), "audio/mp4")
            PackMedia.checkTypeAndMagic("voice", File(small, "voice-v-2.wav"), "audio/wav")
            // Songs without voices are unchanged.
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav)), File(root, "plain"))
        } finally { root.deleteRecursively() }
    }

    @Test fun brokenVoiceFilesAreRejected() {
        val root = java.nio.file.Files.createTempDirectory("voices-pack-bad").toFile()
        try {
            // 13 entries.
            reject { StrictPackZip.extract(zip(root, full().apply { put("voice-v-1.m4a", m4a) }), File(root, "a")) }
            // The same box twice with two extensions.
            reject { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav,
                "voice-v-1.mp3" to mp3, "voice-v-1.m4a" to m4a)), File(root, "b")) }
            // Unknown voice names.
            for(name in listOf("voice-v-7.mp3", "voice-v-1.ogg", "voice-1.mp3", "voice-v-01.mp3")) {
                reject { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav, name to mp3)), File(root, "c-$name")) }
            }
            // Never in ReeTalk.
            reject { StrictPackZip.extract(zip(root, linkedMapOf("dialogue.json" to "{}".toByteArray(), "audio.wav" to wav, "voice-v-1.mp3" to mp3)),
                File(root, "d"), reeTalk = true) }
            // Wrong mime for the extension, or content that is not what the name says.
            val out = File(root, "e")
            runBlocking { StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav, "voice-v-1.mp3" to mp3)), out) }
            reject { PackMedia.checkTypeAndMagic("voice", File(out, "voice-v-1.mp3"), "audio/mp4") }
            val fake = File(root, "voice-v-2.m4a").apply { writeBytes(mp3) }
            reject { PackMedia.checkTypeAndMagic("voice", fake, "audio/mp4") }
        } finally { root.deleteRecursively() }
    }
}
