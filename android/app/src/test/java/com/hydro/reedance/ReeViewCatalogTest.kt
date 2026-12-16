package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Catalog record rules and the 15 index.json cases (REEVIEW_ANDROID_FA.md §8.2, §12.2). */
class ReeViewCatalogTest {
    private val sha1 = "8b8356e53a110e723444b88ab3e78cbe326f36ff39f3df4d6c3b317466714b16"
    private fun record(edit: JsonObject.() -> Unit = {}) = JsonParser.parseString("""{
        "movieId": "en-the-lighthouse-keeper", "language": "en", "titleFa": "نگهبان فانوس دریایی", "titleEn": "The Lighthouse Keeper",
        "level": "B1", "kind": "animation", "year": 2024, "summaryFa": "مایا", "coverUrl": "", "access": "free", "cardCount": 5,
        "durationMs": 70100, "packageVersion": 1, "packageSha256": "$sha1", "packageSizeBytes": 212376,
        "packageUrl": "https://dl.reedance.ir/reeview/en/en-the-lighthouse-keeper/v000001-$sha1.rdpack" }""").asJsonObject.apply(edit)

    @Test fun completeRecordMakesASpec() {
        val film = ReeViewCatalog.film(record())!!
        assertEquals(ReeViewPackSpec("en-the-lighthouse-keeper", "en", record().s("packageUrl"), 212376, sha1, 1, "free"), film.pack)
        assertFalse(film.premium)
        assertEquals(5, film.cardCount)
        assertEquals(2024, film.year)
        // A plain (unversioned) file name is allowed.
        assertNotNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/en/01.rdpack") }))
    }

    @Test fun aFixedNameNeedsNoPinnedHashOrVersion() {
        val fixed: JsonObject.() -> Unit = { addProperty("packageUrl", "https://dl.reedance.ir/reeview/01/01.rdpack") }
        val bare = ReeViewCatalog.spec(record { fixed(); remove("packageSha256"); remove("packageVersion"); remove("packageSizeBytes") })!!
        assertEquals(null to null, bare.version to bare.sha256)
        assertEquals(0L, bare.bytes)
        // Not installed: a download. Installed: no update offer without an announced version (UNKNOWN).
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(bare, null)))
        // Whatever the catalog does announce is kept (and checked by the installer).
        val pinned = ReeViewCatalog.spec(record { fixed() })!!
        assertEquals(1 to sha1, pinned.version to pinned.sha256)
        // Malformed values are errors, never "not pinned".
        assertNull(ReeViewCatalog.spec(record { fixed(); addProperty("packageSha256", "abc") }))
        assertNull(ReeViewCatalog.spec(record { fixed(); addProperty("packageVersion", 0) }))
        // A versioned name still needs both (fixture case reeview-catalog-without-hash).
        assertNull(ReeViewCatalog.spec(record { remove("packageSha256") }))
        assertNull(ReeViewCatalog.spec(record { remove("packageVersion") }))
    }

    @Test fun theSizeIsOptionalAndApproximate() {
        // Only the hash pins the file: a missing, zero, rounded or out-of-range size is "unknown" (0), never a refusal.
        assertEquals(0L, ReeViewCatalog.spec(record { remove("packageSizeBytes") })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 0) })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 268435457L) })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", "48.9 MB") })!!.bytes)
        assertEquals(48900000L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 48.9e6) })!!.bytes)
        assertEquals(212376L, ReeViewCatalog.spec(record { })!!.bytes)
    }

    @Test fun incompleteOrInconsistentRecordsMakeNoSpec() {
        assertNull(ReeViewCatalog.spec(record { remove("packageSha256") }))
        assertNull(ReeViewCatalog.spec(record { remove("packageVersion") }))
        assertNull(ReeViewCatalog.spec(record { remove("packageUrl") }))
        assertNull(ReeViewCatalog.spec(record { add("packageUrl", com.google.gson.JsonNull.INSTANCE) }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "http://dl.reedance.ir/reeview/v000001-$sha1.rdpack") }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageSha256", sha1.uppercase()) }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageVersion", 0) }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageVersion", 1.5) }))
        // A versioned name must repeat the version and the hash.
        assertNull(ReeViewCatalog.spec(record { addProperty("packageVersion", 2) }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageSha256", "a".repeat(64)) }))
        // The old names are not read.
        assertNull(ReeViewCatalog.spec(record { remove("packageUrl"); addProperty("downloadUrl", "https://dl.reedance.ir/x/v000001-$sha1.rdpack") }))
    }

    @Test fun recordsWithWrongIdentityAreSkipped() {
        assertNull(ReeViewCatalog.film(record { addProperty("language", "es") }))
        assertNull(ReeViewCatalog.film(record { addProperty("movieId", "xx-film") }))
        assertNull(ReeViewCatalog.film(record { addProperty("movieId", "en-Film") }))
        val catalog = JsonObject().apply { addProperty("schemaVersion", 1); add("films", com.google.gson.JsonArray().apply {
            add(record()); add(record { addProperty("movieId", "es-la-casa"); addProperty("language", "es") }); add(record { addProperty("language", "es") })
        }) }
        assertEquals(listOf("en-the-lighthouse-keeper"), ReeViewCatalog.films(catalog, "en").map { it.movieId })
        assertEquals(listOf("es-la-casa"), ReeViewCatalog.films(catalog, "es").map { it.movieId })
        // Unknown access counts as paid.
        assertTrue(ReeViewCatalog.film(record { addProperty("access", "vip") })!!.premium)
        assertTrue(ReeViewCatalog.film(record { addProperty("access", "paid") })!!.premium)
    }

    @Test fun bundledCatalogListsIyanuWithADownload() {
        val catalog = JsonParser.parseString(File("src/main/assets/reeview_catalog.json").readText()).asJsonObject
        assertEquals(1L, catalog.n("schemaVersion"))
        val film = ReeViewCatalog.films(catalog, "en").single()
        assertEquals("en-iyanu-the-war-of-twin-princes", film.movieId)
        assertFalse(film.premium)
        assertEquals(24, film.cardCount)
        val spec = film.pack!!
        assertEquals("https://dl.reedance.ir/reeview/01/01.rdpack", spec.url)
        // A fixed name replaced on every Studio build: nothing pinned, the version comes from inside the pack.
        assertNull(spec.version)
        assertNull(spec.sha256)
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(spec, null)))
        assertTrue(ReeViewCatalog.films(catalog, "es").isEmpty())
    }

    @Test fun indexCasesGiveTheirButtonAndOutcome() {
        val cases = ReeViewFixtures.index.a("cases")
        assertEquals(15, cases.size)
        for(case in cases) {
            val id = case.s("id")
            val spec = ReeViewCatalog.spec(case.obj("catalog"))
            val installed = case.get("installed")?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                InstalledReeView(JsonObject().apply { addProperty("contentVersionCode", it.n("version")) }, File("x"), emptyMap(), it.s("sha256"))
            }
            val update = spec?.let { reeViewUpdate(it, installed) }
            val button = reeViewButton(update).name.lowercase()
            if(id == "reeview-wrong-language") {
                // Android skips the record before downloading (§12.2 note): spec == null || install rejected.
                assertNull(id, spec); continue
            }
            assertEquals(id, case.s("button"), button)
            when(case.s("expect")) {
                "no-action" -> assertEquals(id, Update.UP_TO_DATE, update)
                "refuse" -> assertTrue(id, spec == null || button == "none" && runCatching {
                    PackVersions.requireInstallable(spec.version!!, spec.sha256, PackVersions.Installed(installed?.version, installed?.sha256), installed?.version)
                }.isFailure)
                "install", "reject" -> {
                    val file = case.s("file")
                    val error = ReeViewFixtures.temp { root -> runCatching { ReeViewFixtures.install(file, spec!!, root) }.exceptionOrNull() }
                    assertEquals("$id: $error", case.s("expect") == "install", error == null)
                }
                else -> fail(id)
            }
        }
    }
}
