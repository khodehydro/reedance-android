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
 *
 * The app does not use the catalog's `packageVersion` (the version is only the one inside the pack, and the host's
 * headers tell when it serves a new pack, RemoteStamps). Each case is run against the file its link serves; the few
 * cases whose result came from the catalog number are listed in [newRule] with the result under the app's rule.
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

    private enum class Outcome { INSTALLED, UNCHANGED }

    /**
     * What happens after [file] is downloaded for [catalog] with [installed] on the device: [Outcome.INSTALLED] when the
     * pack would be activated, [Outcome.UNCHANGED] when it is the installed version again (already up to date), throws
     * for every rejection (the installed pack then stays untouched).
     */
    private fun install(file: String, catalog: JsonObject, installed: Int?): Outcome {
        val name = DirectSongPack.parse(catalog.s("packageUrl"))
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
                DirectSongPack.check(version, name)
                validator.validate(content); validator.semantics(content); validator.release(content, version.toLong())
                require(files.keys == setOf("lesson.json") + media(content).keys) { "file set" }
            }
            "reetalk" -> {
                content = V.strictJson(files.getValue("dialogue.json"), 4194304)
                require(content.s("dialogueId") == catalog.s("dialogueId")) { "dialogueId" }
                require(content.s("categoryId") == catalog.s("categoryId")) { "categoryId" }
                require(content.s("targetLanguage") == catalog.s("language")) { "language" }
                version = PackVersions.version(content, "contentVersionCode") ?: error("contentVersionCode")
                DirectSongPack.check(version, name)
                require(files.keys == setOf("dialogue.json") + media(content).keys) { "file set" }
            }
            else -> error("kind")
        }
        media(content).forEach { (path, sha) -> require(V.sha256(files.getValue(path)) == sha) { "$path sha256" } }
        require(catalogAccessProblem(PackAccessReader.read(content), catalog.s("access")) == null) { "access" }
        if(version == installed) return Outcome.UNCHANGED
        PackVersions.requireInstallable(version, installed, installed)
        return Outcome.INSTALLED
    }

    /**
     * Cases whose fixture result came from the catalog's `packageVersion`, with the result under the app's rule (the
     * button, then the outcome of downloading what the link serves):
     * - a rollback link: the host's file differs from the installed one → «به‌روزرسانی»; the older pack is refused;
     * - a catalog number that disagrees with the link name, or none at all: the number is not read → the v2 pack installs;
     * - the host still serving the installed pack: its file is the installed one → no button; downloading it changes nothing.
     */
    private val newRule = mapOf(
        "song-rollback-v1-after-v2" to ("update" to "reject"),
        "reetalk-rollback-v1-after-v2" to ("update" to "reject"),
        "song-catalog-version-differs-from-name" to ("update" to "install"),
        "song-catalog-without-version" to ("update" to "install"),
        "song-simple-host-still-old" to ("none" to "no-action"),
        "reetalk-simple-host-still-old" to ("none" to "no-action"),
    )

    /** The pack file the case's link serves: its own file; else the installed one (up to date) or the named version. */
    private fun served(case: JsonObject, installedFile: String?): String? {
        case.get("file")?.takeIf { it.isJsonPrimitive }?.asString?.let { return it }
        if(case.s("expect") == "no-action") return installedFile
        val url = case.obj("catalog").get("packageUrl")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val name = runCatching { DirectSongPack.parse(url) }.getOrNull() ?: return null
        val kind = case.obj("catalog").s("kind")
        return name.version?.let { "${if(kind == "reetalk") "reetalk" else "song"}/${url.substringAfterLast('/')}" }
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
            val installedObject = case.get("installed")?.takeIf { it.isJsonObject }?.asJsonObject
            val installed = installedObject?.n("version")?.toInt()
            val file = served(case, installedObject?.s("file"))
            // What the host's headers would say: another file than the installed one (deterministic packs: same bytes,
            // same file).
            val hostChanged = file?.let { served -> installedObject?.let { !bytes(served).contentEquals(bytes(it.s("file"))) } }
            val decision = DirectSongPack.decide(catalog, installed, hostChanged)
            val (expectedButton, expected) = newRule[id] ?: (case.s("button") to case.s("expect"))
            assertEquals(id, expectedButton, button(decision))
            when(expected) {
                "no-action" -> {
                    assertEquals(id, Update.UP_TO_DATE, decision)
                    // Downloading anyway (e.g. an install from before the headers were recorded) changes nothing.
                    assertEquals(id, Outcome.UNCHANGED, install(file!!, catalog, installed))
                }
                "refuse" -> { assertEquals(id, Update.NONE, decision); assertNull(id, file) } // no valid link: never downloaded
                "install" -> {
                    val result = runCatching { install(file!!, catalog, installed) }
                    assertNull("$id: ${result.exceptionOrNull()}", result.exceptionOrNull())
                    assertEquals(id, Outcome.INSTALLED, result.getOrNull())
                }
                "reject" -> {
                    val error = runCatching { install(file!!, catalog, installed) }.exceptionOrNull()
                    assertNotNull(id, error)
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
            val kind = pack.s("kind").ifEmpty { "song" }
            val catalog = JsonObject().apply {
                addProperty("kind", kind)
                addProperty(if(kind == "reetalk") "dialogueId" else "songId", pack.s("contentId").ifEmpty { "quiet-step" })
                addProperty("language", pack.s("language").ifEmpty { "en" })
                if(pack.has("categoryId")) addProperty("categoryId", pack.s("categoryId"))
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
