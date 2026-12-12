package com.hydro.reedance

import com.hydro.reedance.install.PackMedia
import com.hydro.reedance.install.StrictPackZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The `reeView` profile of StrictPackZip (REEVIEW_ANDROID_FA.md §3.3–3.4) and the mp4 media rule (§6.2). */
class ReeViewZipTest {
    private val mp4 = byteArrayOf(0, 0, 0, 0x20) + "ftypisom".toByteArray() + ByteArray(1100) { (it % 7).toByte() }
    private val json = "{\"contentType\":\"reeview\"}".toByteArray()

    private fun reject(block: suspend () -> Unit) { try { runBlocking { block() } } catch(_: Exception) { return }; fail("Expected rejection") }

    private var counter = 0
    private fun zip(root: File, entries: List<Pair<String, ByteArray>>): File = File(root, "pack-${counter++}.zip").apply {
        java.util.zip.ZipOutputStream(outputStream()).use { output ->
            entries.forEach { (name, data) ->
                // STORE only: java.util.zip writes a data descriptor for deflate, which the strict ZIP refuses. The
                // real Studio fixtures (ReeViewPackTest) carry a deflated reeview.json.
                val entry = java.util.zip.ZipEntry(name).apply {
                    method = java.util.zip.ZipEntry.STORED
                    size = data.size.toLong()
                    crc = java.util.zip.CRC32().apply { update(data) }.value
                }
                output.putNextEntry(entry); output.write(data); output.closeEntry()
            }
        }
    }
    private fun clips(n: Int) = (1..n).map { "clip-c-$it.mp4" to mp4 }
    private fun temp(block: (File) -> Unit) {
        val root = java.nio.file.Files.createTempDirectory("reeview-zip").toFile()
        try { block(root) } finally { root.deleteRecursively() }
    }

    @Test fun oneAndThirtyFiveClipsPass() = temp { root ->
        runBlocking {
            val one = File(root, "one")
            StrictPackZip.extract(zip(root, listOf("reeview.json" to json) + clips(1)), one, reeView = true)
            assertEquals(setOf("reeview.json", "clip-c-1.mp4"), one.list()!!.toSet())
            PackMedia.checkTypeAndMagic("clip", File(one, "clip-c-1.mp4"), "video/mp4")
            val all = File(root, "all")
            StrictPackZip.extract(zip(root, listOf("reeview.json" to json) + clips(35)), all, reeView = true)
            assertEquals(36, all.list()!!.size)
            // Any order inside the ZIP.
            StrictPackZip.extract(zip(root, clips(2) + ("reeview.json" to json)), File(root, "order"), reeView = true)
        }
    }

    @Test fun wrongEntriesAreRejected() = temp { root ->
        var n = 0
        fun bad(entries: List<Pair<String, ByteArray>>) = reject { StrictPackZip.extract(zip(root, entries), File(root, "bad-${n++}"), reeView = true) }
        bad(listOf("reeview.json" to json) + clips(36)) // 37 entries
        for(name in listOf("clip-c-0.mp4", "clip-c-36.mp4", "clip-c-01.mp4", "Clip-c-1.mp4", "clip-c-1.MP4", "clip-c-1.mov",
            "lesson.json", "dialogue.json", "audio.mp3", "cover.jpg", "clips/clip-c-1.mp4"))
            bad(listOf("reeview.json" to json, name to mp4))
        bad(clips(2)) // no reeview.json
        bad(listOf("reeview.json" to json, "reeview.json" to json, "clip-c-1.mp4" to mp4))
        bad(listOf("reeview.json" to json)) // one entry
    }

    @Test fun reeViewFilesNeverPassAsSongOrReeTalk() = temp { root ->
        val wav = "RIFF".toByteArray() + byteArrayOf(36, 0, 0, 0) + "WAVEfmt ".toByteArray()
        reject { StrictPackZip.extract(zip(root, listOf("reeview.json" to json) + clips(1)), File(root, "song")) }
        reject { StrictPackZip.extract(zip(root, listOf("lesson.json" to json, "audio.wav" to wav, "clip-c-1.mp4" to mp4)), File(root, "song2")) }
        reject { StrictPackZip.extract(zip(root, listOf("dialogue.json" to json, "audio.wav" to wav, "clip-c-1.mp4" to mp4)), File(root, "talk"), reeTalk = true) }
        reject { StrictPackZip.extract(zip(root, listOf("reeview.json" to json) + clips(1)), File(root, "talk2"), reeTalk = true) }
        reject { StrictPackZip.extract(zip(root, listOf("reeview.json" to json) + clips(1)), File(root, "both"), reeTalk = true, reeView = true) }
        // Songs and ReeTalk are unchanged.
        runBlocking {
            StrictPackZip.extract(zip(root, listOf("lesson.json" to json, "audio.wav" to wav)), File(root, "plain-song"))
            StrictPackZip.extract(zip(root, listOf("dialogue.json" to json, "audio.wav" to wav)), File(root, "plain-talk"), reeTalk = true)
        }
    }

    @Test fun clipMimeAndMagic() = temp { root ->
        val good = File(root, "clip-c-1.mp4").apply { writeBytes(mp4) }
        PackMedia.checkTypeAndMagic("clip", good, "video/mp4")
        assertThrows(IllegalArgumentException::class.java) { PackMedia.checkTypeAndMagic("clip", good, "video/webm") }
        val bad = File(root, "clip-c-2.mp4").apply { writeBytes(ByteArray(64) { 1 }) }
        assertThrows(IllegalArgumentException::class.java) { PackMedia.checkTypeAndMagic("clip", bad, "video/mp4") }
        // m4a audio keeps working.
        val m4a = File(root, "audio.m4a").apply { writeBytes(mp4) }
        PackMedia.checkTypeAndMagic("audio", m4a, "audio/mp4")
    }
}
