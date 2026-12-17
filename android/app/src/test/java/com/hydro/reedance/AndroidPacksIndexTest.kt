package com.hydro.reedance

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.contract.PackVerifier as V
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.PackAccessReader
import com.hydro.reedance.domain.catalogAccessProblem
import com.hydro.reedance.install.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * §5 case 3: every case of Studio's shared `android-packs/index.json` (deterministic packs, Studio 1.0.72): the button
 * before the download and the outcome after it, with the app's own rules (DirectSongPack, PackVersions, LessonValidation,
 * StrictPackZip). The app installs song packs; ReeTalk records share the link and version rules, and their packs are
 * checked here the same way (identity, category, language, version, per-file sha256).
 */
class AndroidPacksIndexTest {
    private fun bytes(path: String) = javaClass.getResourceAsStream("/android-packs/$path")!!.readBytes()
    private val index: JsonObject by lazy { JsonParser.parseString(bytes("index.json").decodeToString()).asJsonObject }
    private val validator by lazy { LessonValidation(JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject) }

    private fun unzip(zip: ByteArray): Map<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input -> while(true) { val e = input.nextEntry ?: break; files[e.name] = input.readBytes() } }
        return files
    }

    /** Every media item a content file declares (any object with `path` and `sha256`): path → sha256. */
    private fun media(content: JsonElement): Map<String, String> {
        val out = linkedMapOf<String, String>()
        fun walk(e: JsonElement) {
            when {
                e.isJsonObject -> e.asJsonObject.let { o ->
                    if(o.has("path") && o.has("sha256")) out[o.get("path").asString] = o.get("sha256").asString
                    o.entrySet().forEach { walk(it.value) }
                }
                e.isJsonArray -> e.asJsonArray.forEach { walk(it) }
            }
        }
        walk(content)
        return out
    }

    /**
     * What happens after [file] is downloaded for [catalog] with [installed] on the device: returns normally when the
     * pack would be activated, throws for every rejection (the installed pack then stays untouched).
     */
    private fun install(file: String, catalog: JsonObject, installed: Int?) {
        val name = DirectSongPack.parse(catalog.s("packageUrl"))
        val catalogVersion = DirectSongPack.catalogVersion(catalog, name)
        val zip = V.decrypt(bytes(file), mapOf("enc-main" to PackDistributionKey.load("enc-main")))
        val files = unzip(zip)
        val content: JsonObject
        val version: Int
        when(catalog.s("kind")) {
            "song" -> {
                // The installer's strict extractor first (root files, exact ZIP structure).
                val root = java.nio.file.Files.createTempDirectory("android-pack").toFile()
                try { runBlocking { StrictPackZip.extract(File(root, "p.zip").apply { writeBytes(zip) }, File(root, "content")) } }
                finally { root.deleteRecursively() }
                content = V.strictJson(files.getValue("lesson.json"), 4194304)
                require(content.s("songId") == catalog.s("songId")) { "songId" }
                require(content.s("targetLanguage") == catalog.s("language")) { "language" }
                version = DirectSongPack.version(content)
                DirectSongPack.check(version, name, catalogVersion)
                validator.validate(content); validator.semantics(content); validator.release(content, version.toLong())
                require(files.keys == setOf("lesson.json") + media(content).keys) { "file set" }
            }
            "reetalk" -> {
                content = V.strictJson(files.getValue("dialogue.json"), 4194304)
                require(content.s("dialogueId") == catalog.s("dialogueId")) { "dialogueId" }
                require(content.s("categoryId") == catalog.s("categoryId")) { "categoryId" }
                require(content.s("targetLanguage") == catalog.s("language")) { "language" }
                version = PackVersions.version(content, "contentVersionCode") ?: error("contentVersionCode")
                DirectSongPack.check(version, name, catalogVersion)
                require(files.keys == setOf("dialogue.json") + media(content).keys) { "file set" }
            }
            else -> error("kind")
        }
        media(content).forEach { (path, sha) -> require(V.sha256(files.getValue(path)) == sha) { "$path sha256" } }
        require(catalogAccessProblem(PackAccessReader.read(content), catalog.s("access")) == null) { "access" }
        PackVersions.requireInstallable(version, installed, installed)
    }

    private fun button(update: Update) = when(update) {
        Update.NOT_INSTALLED -> "download"
        Update.AVAILABLE -> "update"
        else -> "none"
    }

    @Test fun everyCaseGivesItsButtonAndOutcome() {
        val cases = index.a("cases")
        assertEquals(31, cases.size)
        for(case in cases) {
            val id = case.s("id")
            val catalog = case.obj("catalog")
            val installed = case.get("installed")?.takeIf { it.isJsonObject }?.asJsonObject?.n("version")?.toInt()
            val decision = DirectSongPack.decide(catalog, installed)
            assertEquals(id, case.s("button"), button(decision))
            when(case.s("expect")) {
                "no-action" -> assertEquals(id, Update.UP_TO_DATE, decision)
                "refuse" -> assertEquals(id, Update.NONE, decision) // never downloaded
                "install" -> {
                    val error = runCatching { install(case.s("file"), catalog, installed) }.exceptionOrNull()
                    assertNull("$id: $error", error)
                }
                "reject" -> {
                    val error = runCatching { install(case.s("file"), catalog, installed) }.exceptionOrNull()
                    assertNotNull(id, error)
                    // §5 case 7 on real packs: the host still serves the previous pack under the simple name.
                    if(id.endsWith("host-still-old")) assertTrue("$id: $error", error is StaleHostException)
                }
                else -> fail(id)
            }
        }
    }

    @Test fun everyPackMatchesItsInstallableColumn() {
        val packs = index.a("packs")
        assertEquals(15, packs.size)
        for(pack in packs) {
            val file = pack.s("file")
            val named = DirectSongPack.fileName(file.substringAfterLast('/')).version
            val kind = pack.s("kind").ifEmpty { "song" }
            val catalog = JsonObject().apply {
                addProperty("kind", kind)
                addProperty(if(kind == "reetalk") "dialogueId" else "songId", pack.s("contentId").ifEmpty { "quiet-step" })
                addProperty("language", pack.s("language").ifEmpty { "en" })
                if(pack.has("categoryId")) addProperty("categoryId", pack.s("categoryId"))
                addProperty("packageVersion", named ?: pack.get("version")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1)
                addProperty("packageUrl", "https://dl.reedance.ir/x/${file.substringAfterLast('/')}")
                addProperty("access", "free")
            }
            val error = runCatching { install(file, catalog, null) }.exceptionOrNull()
            assertEquals("$file: $error", pack.get("installable").asBoolean, error == null)
        }
    }

    @Test fun samePackUnderAVersionedAndASimpleNameIsTheSameBytes() {
        // Deterministic packs: the site may host one build under both names.
        assertArrayEquals(bytes("song/v000001.rdpack"), bytes("simple/song-v1/01.rdpack"))
        assertArrayEquals(bytes("reetalk/v000002.rdpack"), bytes("simple/reetalk-v2/01.rdpack"))
    }
}
