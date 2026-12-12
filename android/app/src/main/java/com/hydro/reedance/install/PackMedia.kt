package com.hydro.reedance.install

import java.io.File

/** Mime mapping and magic bytes of the pack media files (PackInstaller; song class L3, SONG_CLASS_FA.md §10.3). */
internal object PackMedia {
    /**
     * Media kinds whose mime comes from `audio.<ext>`, whatever the file is called (story, class teacher, class model,
     * and a teacher voice box file `voice-v-N.*`, SONG_VOICES_FA.md §3.3).
     */
    val audioTracks = setOf("storyAudio", "classTeacher", "classModel", "voice")
    private val mime = mapOf("audio.mp3" to "audio/mpeg", "audio.m4a" to "audio/mp4", "audio.wav" to "audio/wav",
        "cover.jpg" to "image/jpeg", "cover.png" to "image/png", "cover.webp" to "image/webp",
        // A ReeView card clip clip-c-N.mp4 (REEVIEW_ANDROID_FA.md §6.2).
        "clip.mp4" to "video/mp4")

    fun checkTypeAndMagic(kind: String, file: File, mimeType: String) {
        val mimeName = when(kind) { in audioTracks -> "audio.${file.extension}"; "clip" -> "clip.mp4"; else -> file.name }
        require(mime[mimeName] == mimeType) { "نوع فایل $mimeName معتبر نیست / Unexpected media type for $mimeName" }
        val prefix = ByteArray(12)
        file.inputStream().use { require(it.read(prefix) == 12) { "فایل ${file.name} خیلی کوتاه است / ${file.name} is too short" } }
        val magic = prefix.toString(Charsets.ISO_8859_1)
        val ok = when(file.extension) {
            "wav" -> magic.startsWith("RIFF") && magic.substring(8) == "WAVE"
            "m4a", "mp4" -> magic.substring(4, 8) == "ftyp"
            "mp3" -> magic.startsWith("ID3") || ((prefix[0].toInt() and 255) == 255 && (prefix[1].toInt() and 224) == 224)
            "jpg" -> (prefix[0].toInt() and 255) == 255 && (prefix[1].toInt() and 255) == 216
            "png" -> prefix.copyOfRange(0, 8).contentEquals(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
            "webp" -> magic.startsWith("RIFF") && magic.substring(8) == "WEBP"
            else -> true
        }
        require(ok) { "محتوای فایل ${file.name} با نوعش نمی‌خواند / ${file.name} content does not match its type" }
    }
}
