package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.contract.PackVerifier as V
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import java.io.File

class PackInstallValidationTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private fun reject(block: () -> Unit) { try { block() } catch(_: Exception) { return }; fail("Expected rejection") }
    @Test fun strictExtractorReadsAuthenticatedGoldenZipAndRejectsTrailingBytes() = runBlocking {
        val keys = JsonParser.parseString(String(bytes("keys.test.json"))).asJsonObject
        val manifest = V.manifest(bytes("latest.json"), mapOf("sig-test-v1" to V.base64(keys.s("ed25519PublicKeyBase64url"))), "quiet-step", "en")
        val zip = V.decryptFixture(bytes(manifest.obj("package").s("fileName")), manifest, mapOf("enc-test-v1" to V.base64(keys.s("aes256KeyBase64url"))))
        val root = java.nio.file.Files.createTempDirectory("pack-test").toFile()
        try {
            val input = File(root, "pack.zip").apply { writeBytes(zip) }
            val out = File(root, "content")
            StrictPackZip.extract(input, out)
            assertArrayEquals(bytes("lesson.json"), File(out, "lesson.json").readBytes())
            input.appendBytes(byteArrayOf(0))
            reject { runBlocking { StrictPackZip.extract(input, File(root, "bad")) } }
        } finally { root.deleteRecursively() }
    }
    @Test fun zipAcceptsOneOptionalStoryTrackAndRejectsMultipleTracks() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("story-pack-test").toFile()
        try {
            fun zip(vararg paths: String): File = File(root, "story.zip").apply {
                java.util.zip.ZipOutputStream(outputStream()).use { output ->
                    paths.forEach { name ->
                        val data = byteArrayOf(1, 2, 3)
                        val entry = java.util.zip.ZipEntry(name).apply {
                            method = java.util.zip.ZipEntry.STORED
                            size = data.size.toLong()
                            crc = java.util.zip.CRC32().apply { update(data) }.value
                        }
                        output.putNextEntry(entry)
                        output.write(data)
                        output.closeEntry()
                    }
                }
            }
            val out = File(root, "ok")
            StrictPackZip.extract(zip("lesson.json", "audio.wav", "cover.jpg", "story.m4a"), out)
            assertArrayEquals(byteArrayOf(1, 2, 3), File(out, "story.m4a").readBytes())
            reject { runBlocking {
                StrictPackZip.extract(zip("lesson.json", "audio.wav", "story.m4a", "story.wav"), File(root, "bad"))
            } }
        } finally { root.deleteRecursively() }
    }

    @Test fun reeTalkPacksWithAndWithoutCoverAreAcceptedButNeverTwoCovers() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("reetalk-pack-test").toFile()
        try {
            var count = 0
            fun zip(vararg paths: String): File = File(root, "reetalk-${count++}.zip").apply {
                java.util.zip.ZipOutputStream(outputStream()).use { output ->
                    paths.forEach { name ->
                        val data = byteArrayOf(1, 2, 3)
                        output.putNextEntry(java.util.zip.ZipEntry(name).apply {
                            method = java.util.zip.ZipEntry.STORED
                            size = data.size.toLong()
                            crc = java.util.zip.CRC32().apply { update(data) }.value
                        })
                        output.write(data)
                        output.closeEntry()
                    }
                }
            }
            // Studio 1.0.24+: dialogue.json + audio only.
            val bare = File(root, "bare")
            StrictPackZip.extract(zip("dialogue.json", "audio.mp3"), bare, reeTalk = true)
            assertEquals(setOf("dialogue.json", "audio.mp3"), bare.list()!!.toSet())
            // Packs already published keep their cover.
            val covered = File(root, "covered")
            StrictPackZip.extract(zip("dialogue.json", "audio.mp3", "cover.jpg"), covered, reeTalk = true)
            assertEquals(setOf("dialogue.json", "audio.mp3", "cover.jpg"), covered.list()!!.toSet())
            reject { runBlocking { StrictPackZip.extract(zip("dialogue.json", "audio.mp3", "cover.jpg", "cover.png"), File(root, "two"), reeTalk = true) } }
            reject { runBlocking { StrictPackZip.extract(zip("dialogue.json", "audio.mp3", "story.mp3"), File(root, "story"), reeTalk = true) } }
            reject { runBlocking { StrictPackZip.extract(zip("dialogue.json", "cover.jpg"), File(root, "silent"), reeTalk = true) } }
        } finally { root.deleteRecursively() }
    }

    @Test fun reeTalkFolderMustMatchTheDeclaredMediaExactly() {
        val root = java.nio.file.Files.createTempDirectory("reetalk-media-test").toFile()
        try {
            fun folder(name: String, vararg files: String) = File(root, name).apply {
                mkdirs(); (listOf("dialogue.json") + files).forEach { File(this, it).writeBytes(byteArrayOf(1)) }
            }
            fun media(cover: String?) = JsonParser.parseString(
                if(cover == null) """{"audio":{"path":"audio.mp3"}}"""
                else """{"audio":{"path":"audio.mp3"},"cover":{"path":"$cover"}}""").asJsonObject
            val bare = folder("bare", "audio.mp3")
            val (audio, none) = reeTalkMediaFiles(bare, media(null))
            assertEquals(File(bare, "audio.mp3"), audio)
            assertNull(none)
            val covered = folder("covered", "audio.mp3", "cover.jpg")
            assertEquals(File(covered, "cover.jpg"), reeTalkMediaFiles(covered, media("cover.jpg")).second)
            // An undeclared cover file, a declared but missing cover, or a cover under another name are refused.
            reject { reeTalkMediaFiles(covered, media(null)) }
            reject { reeTalkMediaFiles(bare, media("cover.jpg")) }
            reject { reeTalkMediaFiles(folder("renamed", "audio.mp3", "cover.png"), media("cover.jpg")) }
            reject { reeTalkMediaFiles(folder("path", "audio.mp3", "cover.jpg"), media("../cover.jpg")) }
            reject { reeTalkMediaFiles(folder("extra", "audio.mp3", "notes.txt"), media(null)) }
        } finally { root.deleteRecursively() }
    }

    @Test fun grammarLineLinksAreOptionalAndStrict() {
        val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
        val validator = LessonValidation(schema)
        val old = V.strictJson(bytes("lesson.json"), 4194304)
        validator.validate(old); validator.semantics(old)
        val id = old.a("lyrics").first().s("id")
        fun linked(vararg ids: String) = old.deepCopy().apply {
            a("grammar").first().add("lineIds", com.google.gson.JsonArray().apply { ids.forEach { add(it) } })
        }
        val valid = linked(id)
        validator.validate(valid); validator.semantics(valid)
        reject { validator.validate(linked()) }
        reject { validator.validate(linked(id, id)) }
        reject { validator.semantics(linked("missing-line")) }
        val foreign = linked(id).apply { a("lyrics").first().addProperty("language", "ko") }
        validator.validate(foreign)
        reject { validator.semantics(foreign) }
    }

    @Test fun lessonSchemaAcceptsStudioStoryMetadataAndRejectsUnknownStoryPaths() {
        val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
        val validator = LessonValidation(schema)
        val lesson = V.strictJson(bytes("lesson.json"), 4194304)
        val narration = lesson.obj("media").obj("audio").deepCopy().apply { addProperty("path", "story.wav") }
        lesson.obj("media").add("storyAudio", narration)
        lesson.add("story", JsonParser.parseString("""{"title":"An optional story","text":"A quiet step."}"""))
        validator.validate(lesson)
        narration.addProperty("path", "audio.wav")
        reject { validator.validate(lesson) }
    }

    @Test fun storyTimingAcceptsCompleteAndLegacyNarrationButRejectsInvalidRanges() {
        val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
        val lesson = V.strictJson(bytes("lesson.json"), 4194304)
        lesson.obj("media").add("storyAudio", lesson.obj("media").obj("audio").deepCopy().apply {
            addProperty("path", "story.wav")
            addProperty("durationMs", 500)
        })
        lesson.add("story", JsonParser.parseString("""{"title":"Story","pages":[
          {"lines":[{"text":"One","startMs":20,"endMs":100}]},
          {"lines":[{"text":"Two","startMs":120,"endMs":500}]}]}"""))
        fun check(candidate: com.google.gson.JsonObject) { validator.validate(candidate); validator.semantics(candidate) }
        fun edit(change: (com.google.gson.JsonObject, com.google.gson.JsonArray, List<com.google.gson.JsonObject>) -> Unit) =
            lesson.deepCopy().apply {
                val pages = obj("story").getAsJsonArray("pages")
                change(this, pages, pages.flatMap { it.asJsonObject.a("lines") })
            }
        check(lesson)
        check(edit { _, _, lines -> lines.forEach { it.remove("startMs"); it.remove("endMs") } })
        assertThrows(IllegalArgumentException::class.java) { check(edit { value, _, _ -> value.obj("media").remove("storyAudio") }) }
        assertThrows(IllegalArgumentException::class.java) { check(edit { _, pages, _ -> pages.add("Untimed prose") }) }
        assertThrows(IllegalArgumentException::class.java) { check(edit { _, _, lines -> lines.last().remove("endMs") }) }
        assertThrows(IllegalArgumentException::class.java) { check(edit { _, _, lines -> lines.last().addProperty("startMs", 10) }) }
        assertThrows(IllegalArgumentException::class.java) { check(edit { _, _, lines -> lines.first().addProperty("endMs", 121) }) }
        assertThrows(IllegalArgumentException::class.java) { check(edit { _, _, lines -> lines.last().addProperty("endMs", 501) }) }
    }

    @Test fun schemaAndSemanticChecksRejectBadReferencesAndTimeline() {
        val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
        val validator = LessonValidation(schema)
        val lesson = V.strictJson(bytes("lesson.json"), 4194304)
        validator.validate(lesson); validator.semantics(lesson)
        val bad = lesson.deepCopy().apply { addProperty("unknown", true) }
        reject { validator.validate(bad) }
        lesson.a("lyrics")[1].addProperty("startMs", 0)
        reject { validator.semantics(lesson) }
    }

    // Studio 1.0.17 languages: the golden lesson retargeted to de/fr/ru with text in each language's own
    // alphabet. Lexeme ids stay Latin slugs (ru:tikhiy, not ru:тихий).
    private class Retarget(val locale: String, val words: Map<String, Pair<String, String>>, val text: String, val tokens: List<Pair<String, String?>>)
    private val retargets = mapOf(
        "ru" to Retarget("ru-RU", mapOf("quiet" to ("tikhiy" to "тихий"), "step" to ("shag" to "шаг"), "keep" to ("khranit" to "хранить"), "hope" to ("nadezhda" to "надежда")),
            "Один тихий шаг.", listOf("Один" to null, "тихий" to "quiet", "шаг." to "step")),
        "de" to Retarget("de-DE", mapOf("quiet" to ("leise" to "leise"), "step" to ("schritt" to "Schritt"), "keep" to ("halten" to "halten"), "hope" to ("hoffnung" to "Hoffnung")),
            "Ein leiser Schritt.", listOf("Ein" to null, "leiser" to "quiet", "Schritt." to "step")),
        "fr" to Retarget("fr-FR", mapOf("quiet" to ("tranquille" to "tranquille"), "step" to ("pas" to "pas"), "keep" to ("garder" to "garder"), "hope" to ("espoir" to "espoir")),
            "Un pas tranquille, j'espère.", listOf("Un" to null, "pas" to "step", "tranquille," to "quiet", "j'espère." to "hope")),
    )
    private fun retargeted(lang: String): com.google.gson.JsonObject {
        val spec = retargets.getValue(lang)
        val text = String(bytes("lesson.json")).replace(Regex("\"en:([a-z0-9-]+)\"")) { match ->
            "\"$lang:${spec.words[match.groupValues[1]]?.first ?: match.groupValues[1]}\""
        }
        return JsonParser.parseString(text).asJsonObject.apply {
            addProperty("targetLanguage", lang)
            addProperty("locale", spec.locale)
            a("vocabulary").forEach { word ->
                val slug = word.s("lexemeId").substringAfter(':')
                spec.words.values.firstOrNull { it.first == slug }?.let { (_, lemma) ->
                    word.addProperty("lemma", lemma)
                    word.addProperty("normalizedKey", lemma.lowercase(java.util.Locale.forLanguageTag(spec.locale)))
                }
            }
            a("lyrics").first().apply {
                addProperty("text", spec.text)
                add("tokens", com.google.gson.JsonArray().apply {
                    spec.tokens.forEach { (surface, word) -> add(com.google.gson.JsonObject().apply {
                        addProperty("surface", surface); addProperty("translationFa", "—"); addProperty("translationEn", "—")
                        if(word != null) addProperty("lexemeId", "$lang:${spec.words.getValue(word).first}")
                    }) }
                })
            }
        }
    }

    @Test fun germanFrenchAndRussianLessonsAreAccepted() {
        val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
        for(lang in listOf("de", "fr", "ru")) {
            val lesson = retargeted(lang)
            validator.validate(lesson); validator.semantics(lesson)
            assertEquals(retargets.getValue(lang).text, lesson.a("lyrics").first().a("tokens").joinToString(" ") { it.s("surface") })
        }
        // A separable German verb: two tokens of one line may point at the same lexeme.
        val separable = retargeted("de").apply {
            a("lyrics").first().a("tokens").first().addProperty("lexemeId", "de:schritt")
        }
        validator.validate(separable); validator.semantics(separable)
    }

    @Test fun newLanguagesStillRejectCyrillicIdsMismatchedPrefixesBadLocalesAndUnknownLanguages() {
        val validator = LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject)
        fun check(lesson: com.google.gson.JsonObject) { validator.validate(lesson); validator.semantics(lesson) }
        reject { check(retargeted("ru").apply { a("vocabulary").first().addProperty("lexemeId", "ru:любовь") }) }
        reject { check(retargeted("de").apply { a("vocabulary").first().addProperty("lexemeId", "fr:leise") }) }
        reject { check(retargeted("ru").apply { addProperty("locale", "xx-RU") }) }
        reject { check(retargeted("fr").apply { addProperty("targetLanguage", "it"); addProperty("locale", "it-IT") }) }
    }
}
