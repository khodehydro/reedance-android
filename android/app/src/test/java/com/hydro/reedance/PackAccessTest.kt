package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import com.hydro.reedance.install.LessonValidation
import com.hydro.reedance.install.StudioEmbeddedKeys
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Whole-pack access (PREMIUM_ACCESS_ANDROID_FA.md §3–§4, §13.2): the desktop's real packs in
 * `contracts/v1/fixtures/access-packs` and the 11 catalog cases of its `index.json`, plus the access file's rules.
 */
class PackAccessTest {
    private val schema = JsonParser.parseString(File("src/main/assets/lesson.schema.json").readText()).asJsonObject
    private val validator = LessonValidation(schema)
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private fun obj(text: String): JsonObject = json(text)

    /** RDPACK1 (enc-main, AES-256-GCM, the header as AAD), then the one content JSON of the ZIP. */
    private fun content(path: String): Pair<String, JsonObject> {
        val pack = resource("access-packs/$path")
        val idLength = pack[8].toInt() and 255
        val header = 29 + idLength
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(StudioEmbeddedKeys.packKey(), "AES"), GCMParameterSpec(128, pack.copyOfRange(9 + idLength, 21 + idLength)))
        cipher.updateAAD(pack, 0, header)
        val zip = cipher.doFinal(pack, header, pack.size - header)
        ZipInputStream(zip.inputStream()).use { input ->
            while(true) {
                val entry = input.nextEntry ?: break
                if(entry.name in setOf("lesson.json", "dialogue.json")) return entry.name to json(input.readBytes().decodeToString())
            }
        }
        error("no content JSON in $path")
    }

    /** What the installer does with a pack and a catalog value: the tier it records, or null (refused). */
    private fun install(name: String, content: JsonObject, catalogAccess: String?): AccessTier? = try {
        if(name == "lesson.json") { validator.validate(content); validator.semantics(content) }
        val tier = PackAccessReader.read(content)
        if(catalogAccessProblem(tier, catalogAccess) == null) tier else null
    } catch(_: IllegalArgumentException) { null }

    @Test fun everyCatalogCaseOfTheDesktopFixtureHasItsResult() {
        val index = json(resource("access-packs/index.json").decodeToString())
        val packs = index.getAsJsonObject("packs")
        val cases = index.getAsJsonArray("cases").map { it.asJsonObject }
        assertEquals(11, cases.size)
        cases.forEach { case ->
            val pack = packs.getAsJsonObject(case.get("pack").asString)
            val (name, content) = content(pack.get("path").asString)
            val catalogAccess = case.get("catalogAccess")?.takeUnless { it.isJsonNull }?.asString
            val tier = install(name, content, catalogAccess)
            val label = case.get("name").asString
            assertEquals(label, case.get("expect").asString == "install", tier != null)
            assertEquals(label, case.get("enforcedTier")?.takeUnless { it.isJsonNull }?.asString, tier?.packValue)
        }
    }

    /** A pack whose `access` is missing or wrong is refused by the lesson validator itself, with the access reason (not a bare schema failure). */
    @Test fun theValidatorNamesTheAccessProblem() {
        val index = json(resource("access-packs/index.json").decodeToString())
        val bad = index.getAsJsonObject("packs").entrySet().map { it.value.asJsonObject }.map { content(it.get("path").asString) }
            .filter { (name, content) -> name == "lesson.json" && PackAccessReader.readOrNull(content) == null }
        assertTrue("the fixture has access-invalid lessons", bad.isNotEmpty())
        bad.forEach { (_, content) ->
            val message = try { validator.validate(content); null } catch(e: IllegalArgumentException) { e.message }
            assertTrue("$message", message != null && message.contains("access"))
        }
        // A lesson with a good access still goes on to the schema.
        val good = content(index.getAsJsonObject("packs").entrySet().map { it.value.asJsonObject }
            .first { PackAccessReader.readOrNull(content(it.get("path").asString).second) != null }.get("path").asString)
        validator.validate(good.second)
    }

    @Test fun theReaderAcceptsOnlyOneTierKey() {
        assertEquals(AccessTier.PREMIUM, PackAccessReader.read(obj("""{"access":{"tier":"premium"}}""")))
        assertEquals(AccessTier.FREE, PackAccessReader.read(obj("""{"access":{"tier":"free"}}""")))
        fun reason(text: String) = try { PackAccessReader.read(obj(text)); null } catch(e: IllegalArgumentException) { e.message }
        assertEquals(ACCESS_MISSING, reason("{}"))
        listOf("""{"access":null}""", """{"access":"premium"}""", """{"access":{}}""", """{"access":{"tier":"gold"}}""",
            """{"access":{"tier":"premium","expiresAt":"2030-01-01"}}""", """{"access":{"tier":1}}""").forEach { assertNotNull(it, reason(it)) }
        assertNull(PackAccessReader.readOrNull(obj("{}")))
    }

    @Test fun theCatalogMustSayTheSame() {
        assertNull(catalogAccessProblem(AccessTier.PREMIUM, "paid"))
        assertNull(catalogAccessProblem(AccessTier.FREE, "free"))
        listOf(null, "free", "vip").forEach { assertNotNull(catalogAccessProblem(AccessTier.PREMIUM, it)) }
        listOf(null, "paid").forEach { assertNotNull(catalogAccessProblem(AccessTier.FREE, it)) }
        assertEquals("paid", catalogAccessOf(obj("""{"access":"paid"}""")))
        assertNull(catalogAccessOf(obj("""{"access":{"tier":"premium"}}""")))
    }

    @Test fun theAccessFileKeepsTheRecordedTier() {
        val sha = "a".repeat(64)
        var records = ContentAccessRecords()
        // No record: installed counts as Premium (safe), not installed and essential songs as free.
        assertEquals(AccessTier.PREMIUM, records.tierOf("quiet-step", installed = true))
        assertEquals(AccessTier.FREE, records.tierOf("quiet-step", installed = false))
        assertEquals(AccessTier.FREE, records.tierOf("504-words-lesson-01", installed = true))
        records = records.with("quiet-step", ContentAccessRecord(AccessTier.FREE, 2, sha))
            .with(reeViewAccessKey("en-the-lighthouse-keeper"), ContentAccessRecord(AccessTier.PREMIUM, 1, sha))
        assertEquals(AccessTier.FREE, records.tierOf("quiet-step", installed = true))
        assertEquals(AccessTier.PREMIUM, records.tierOf("reeview:en-the-lighthouse-keeper", installed = true))
        val read = ContentAccessRecords.parse(records.toJson())
        assertEquals(records.items, read.items)
        assertEquals(1, json(records.toJson()).get("v").asInt)
        assertEquals(AccessTier.PREMIUM, read.without("quiet-step").tierOf("quiet-step", installed = true))
        // A damaged file reads as empty.
        assertTrue(ContentAccessRecords.parse("{not json").items.isEmpty())
        assertTrue(ContentAccessRecords.parse("""{"v":2,"items":{}}""").items.isEmpty())
    }

    @Test fun repairReadsTheTierFromThePackOnly() {
        val sha = "b".repeat(64)
        val premium = obj("""{"access":{"tier":"premium"}}""")
        val none = obj("""{"songId":"old"}""")
        val start = ContentAccessRecords().with("kept", ContentAccessRecord(AccessTier.FREE, 1, sha))
        val repaired = start.repaired(listOf(Triple("new", premium, 3L to sha), Triple("old", none, 1L to sha),
            Triple("kept", premium, 1L to sha)))
        assertEquals(ContentAccessRecord(AccessTier.PREMIUM, 3, sha), repaired.items["new"])
        assertNull(repaired.items["old"]) // no access in the pack: stays without a record, so it stays locked
        assertEquals(AccessTier.FREE, repaired.tierOf("kept", installed = true)) // an existing record is not replaced
    }
}
