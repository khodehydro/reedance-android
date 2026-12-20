package com.hydro.reedance

import com.hydro.reedance.install.PackMedia
import com.hydro.reedance.install.StrictPackZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * The teacher voices' one take in a song pack (docs/interop/SONG_VOICES_FA.md §3, §10.2, Studio 1.0.76): exactly one
 * `voice.mp3|m4a|wav` for every box. `voice-v-*`, `story.*` and a second take are refused (teaching languages still
 * take the pack up to 20 entries).
 */
class SongVoicesPackTest {
    private val mp3 = "ID3".toByteArray() + ByteArray(13) { 4 }
    private val m4a = byteArrayOf(0, 0, 0, 0x18) + "ftypM4A ".toByteArray() + ByteArray(8)
    private val wav = "RIFF".toByteArray() + byteArrayOf(36, 0, 0, 0) + "WAVEfmt ".toByteArray()

    private fun reject(block: suspend () -> Unit) { try { runBlocking { block() } } catch(_: Exception) { return }; fail("Expected rejection") }

    @Test fun aTakeWithoutItsVoicesBlockIsRefusedByName() {
        // ANDROID_VOICES_FA.md §4: the other side of the contract — a `voice.<ext>` file whose lesson has no `voices`
        // block. PackInstaller refuses it with this rule, before the generic file compare.
        val withTake = listOf("lesson.json", "audio.mp3", "cover.jpg", "voice.mp3")
        assertTrue(PackMedia.voiceWithoutBlock(withTake, voices = false))
        assertFalse(PackMedia.voiceWithoutBlock(withTake, voices = true))
        assertFalse(PackMedia.voiceWithoutBlock(listOf("lesson.json", "audio.mp3", "cover.jpg"), voices = false))
        assertTrue(PackMedia.voiceWithoutBlock(listOf("voice.m4a"), voices = false))
    }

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
        "cover.jpg" to byteArrayOf(-1, -40, -1), "voice.mp3" to mp3)

    @Test fun oneTakeWithCoverAndAudioPasses() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("voices-pack").toFile()
        try {
            val out = File(root, "full")
            StrictPackZip.extract(zip(root, full()), out)
            assertArrayEquals(mp3, File(out, "voice.mp3").readBytes())
            PackMedia.checkTypeAndMagic("voice", File(out, "voice.mp3"), "audio/mpeg")
            // The same one take as m4a or wav; and a song with no voices at all.
            val small = File(root, "small")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.mp3" to mp3,
                "voice.m4a" to m4a)), small)
            PackMedia.checkTypeAndMagic("voice", File(small, "voice.m4a"), "audio/mp4")
            val wavTake = File(root, "wav")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.mp3" to mp3,
                "voice.wav" to wav)), wavTake)
            PackMedia.checkTypeAndMagic("voice", File(wavTake, "voice.wav"), "audio/wav")
            StrictPackZip.extract(zip(root, linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav)), File(root, "plain"))
        } finally { root.deleteRecursively() }
    }

    @Test fun aSecondTakeTheOldPerBoxFilesAndTheStoryAreRejected() {
        val root = java.nio.file.Files.createTempDirectory("voices-pack-bad").toFile()
        try {
            val base = linkedMapOf("lesson.json" to "{}".toByteArray(), "audio.wav" to wav)
            // Two takes (two extensions) no longer exist: one file narrates every box.
            reject { StrictPackZip.extract(zip(root, full().apply { put("voice.m4a", m4a) }), File(root, "a")) }
            // The per-box names of the old contract.
            for(name in listOf("voice-v-1.mp3", "voice-v-6.wav", "voice-1.mp3", "voice-v-01.mp3", "voice.ogg")) {
                reject { StrictPackZip.extract(zip(root, base + (name to mp3)), File(root, "c-$name")) }
            }
            // The story and its narration are gone with Studio 1.0.76.
            for(name in listOf("story.mp3", "story.m4a", "story.wav")) {
                reject { StrictPackZip.extract(zip(root, base + (name to mp3)), File(root, "s-$name")) }
            }
            // Wrong mime for the extension, or content that is not what the name says.
            val out = File(root, "e")
            runBlocking { StrictPackZip.extract(zip(root, base + ("voice.mp3" to mp3)), out) }
            reject { PackMedia.checkTypeAndMagic("voice", File(out, "voice.mp3"), "audio/mp4") }
            val fake = File(root, "voice.m4a").apply { writeBytes(mp3) }
            reject { PackMedia.checkTypeAndMagic("voice", fake, "audio/mp4") }
        } finally { root.deleteRecursively() }
    }
}
