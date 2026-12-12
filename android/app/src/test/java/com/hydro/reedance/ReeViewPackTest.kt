package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import com.hydro.reedance.contract.PackVerifier as V

/** Shared helpers over the real Studio fixtures (REEVIEW_ANDROID_FA.md §12). */
internal object ReeViewFixtures {
    fun bytes(path: String) = javaClass.getResourceAsStream("/reeview/$path")!!.readBytes()
    val index: JsonObject by lazy { JsonParser.parseString(bytes("index.json").toString(Charsets.UTF_8)).asJsonObject }
    val film: JsonObject get() = JsonParser.parseString(bytes("reeview.v1.json").toString(Charsets.UTF_8)).asJsonObject
    val validator by lazy { ReeViewValidation.validator(File("src/main/assets/reeview.schema.json").readText()) }

    /** The installer's pipeline without the Android media stack: decrypt, ZIP, schema, RV1..RV12, sha256 and magic. */
    fun install(file: String, spec: ReeViewPackSpec, root: File): JsonObject {
        val pack = bytes(file)
        require(pack.size.toLong() == spec.bytes && V.sha256(pack) == spec.sha256) { "Package hash/length mismatch" }
        val payload = JsonObject().apply { add("package", JsonObject().apply {
            addProperty("encryptionKeyId", "enc-main"); addProperty("sha256", V.sha256(pack)); addProperty("sizeBytes", pack.size)
        }) }
        val zip = File(root, "authenticated.zip").apply { writeBytes(V.decryptFixture(pack, payload, mapOf("enc-main" to PackDistributionKey.load("enc-main")))) }
        val content = File(root, "content")
        runBlocking { StrictPackZip.extract(zip, content, reeView = true) }
        val film = V.strictJson(File(content, "reeview.json").readBytes(), ReeViewValidation.MAX_JSON)
        ReeViewValidation.schema(validator, film)
        ReeViewValidation.semantics(film, spec)
        val clips = ReeViewValidation.mediaFiles(content, film)
        film.a("cards").forEach { card ->
            val clip = clips.getValue(card.s("id"))
            ReeViewValidation.checkClipFile(card.s("id"), card.obj("clip"), clip, V.sha256(clip.readBytes()))
        }
        return film
    }

    /** The spec the trusted catalog would give for [file] (its versioned name pins version and hash). */
    fun specFor(file: String, size: Long): ReeViewPackSpec {
        val name = DirectSongPack.parse("https://dl.reedance.ir/reeview/en/en-the-lighthouse-keeper/" + file.substringAfterLast('/'))
        return ReeViewPackSpec("en-the-lighthouse-keeper", "en", "https://dl.reedance.ir/x/${file.substringAfterLast('/')}", size, name.sha256!!, name.version!!)
    }

    fun <T> temp(block: (File) -> T): T {
        val root = java.nio.file.Files.createTempDirectory("reeview-pack").toFile()
        try { return block(root) } finally { root.deleteRecursively() }
    }
}

class ReeViewPackTest {
    private fun outcome(file: String, spec: ReeViewPackSpec): Throwable? = ReeViewFixtures.temp { root ->
        try { ReeViewFixtures.install(file, spec, root); null } catch(e: Exception) { e }
    }

    @Test fun everyFixtureMatchesItsInstallableColumn() {
        val packs = ReeViewFixtures.index.a("packs")
        assertEquals(8, packs.size)
        for(pack in packs) {
            val file = pack.s("file")
            val error = outcome(file, ReeViewFixtures.specFor(file, pack.n("sizeBytes")))
            assertEquals("$file: $error", pack.get("installable").asBoolean, error == null)
        }
    }

    @Test fun validPacksHoldTheFilm() = ReeViewFixtures.temp { root ->
        val file = "v000001-c2fb974678a072ce4b8eb50cd48d344bc47e4d177781b28fc4c2039e7b9314ab.rdpack"
        val film = ReeViewFixtures.install(file, ReeViewFixtures.specFor(file, 212360), root)
        assertEquals("en-the-lighthouse-keeper", film.s("movieId"))
        assertEquals(1L, film.n("contentVersionCode"))
        assertEquals(listOf(4, 3, 3, 2, 3), film.a("cards").map { it.a("lines").size })
        assertEquals(listOf(18100L, 11200L, 15100L, 10700L, 15000L), film.a("cards").map { it.obj("clip").n("durationMs") })
        assertEquals(setOf("reeview.json") + (1..5).map { "clip-c-$it.mp4" }, File(root, "content").list()!!.toSet())
    }

    @Test fun eachInvalidPackFailsForItsOwnReason() {
        fun reason(dir: String): String {
            val pack = ReeViewFixtures.index.a("packs").single { it.s("file").startsWith("invalid/$dir/") }
            return outcome(pack.s("file"), ReeViewFixtures.specFor(pack.s("file"), pack.n("sizeBytes")))?.message.orEmpty()
        }
        assertEquals(ReeViewValidation.RV1, reason("reeview-version-3-named-4"))
        assertEquals(ReeViewValidation.damaged("c-2"), reason("reeview-broken-clip"))
        assertEquals(ReeViewValidation.RV6, reason("reeview-line-outside-clip"))
        assertEquals(ReeViewValidation.RV12, reason("reeview-undeclared-clip"))
        assertEquals(ReeViewValidation.RV12, reason("reeview-missing-clip"))
        // AES-GCM refuses the flipped ciphertext.
        val tampered = ReeViewFixtures.index.a("packs").single { it.s("file").startsWith("invalid/reeview-tampered/") }
        val error = outcome(tampered.s("file"), ReeViewFixtures.specFor(tampered.s("file"), tampered.n("sizeBytes")))
        assertTrue("$error", error is javax.crypto.AEADBadTagException)
    }
}
