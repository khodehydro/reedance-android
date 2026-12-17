package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import com.hydro.reedance.install.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Catalog record rules and the 13 index.json cases (REEVIEW_ANDROID_FA.md §8.2, §12.2; deterministic packs, Studio 1.0.72). */
class ReeViewCatalogTest {
    private fun record(edit: JsonObject.() -> Unit = {}) = JsonParser.parseString("""{
        "movieId": "en-the-lighthouse-keeper", "language": "en", "titleFa": "نگهبان فانوس دریایی", "titleEn": "The Lighthouse Keeper",
        "level": "B1", "kind": "animation", "year": 2024, "summaryFa": "مایا", "coverUrl": "", "access": "free", "cardCount": 5,
        "durationMs": 70100, "packageVersion": 1, "packageSizeBytes": 212376,
        "packageUrl": "https://dl.reedance.ir/reeview/en/en-the-lighthouse-keeper/v000001.rdpack" }""").asJsonObject.apply(edit)

    @Test fun completeRecordMakesASpec() {
        val film = ReeViewCatalog.film(record())!!
        assertEquals(ReeViewPackSpec("en-the-lighthouse-keeper", "en", record().s("packageUrl"), 212376, 1, "free"), film.pack)
        assertEquals(1, film.pack!!.namedVersion)
        assertFalse(film.premium)
        assertEquals(5, film.cardCount)
        assertEquals(2024, film.year)
        // A simple file name is allowed; the catalog version is still required.
        val simple = ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/en/01.rdpack") })!!
        assertEquals(1, simple.version)
        assertNull(simple.namedVersion)
    }

    @Test fun thePackageVersionIsRequired() {
        val simple: JsonObject.() -> Unit = { addProperty("packageUrl", "https://dl.reedance.ir/reeview/01/01.rdpack") }
        // Without a well-formed packageVersion nothing is downloaded (never guessed), for both name shapes.
        assertNull(ReeViewCatalog.spec(record { simple(); remove("packageVersion") }))
        assertNull(ReeViewCatalog.spec(record { remove("packageVersion") }))
        assertNull(ReeViewCatalog.spec(record { simple(); add("packageVersion", com.google.gson.JsonNull.INSTANCE) }))
        for(bad in listOf(0, -1)) assertNull(ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", bad) }))
        assertNull(ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", 1.5) }))
        assertNull(ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", 2147483648L) }))
        assertNull(ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", "1") }))
        // A versioned name repeats it.
        assertNull(ReeViewCatalog.spec(record { addProperty("packageVersion", 2) }))
        assertEquals(2, ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", 2) })!!.version)
    }

    @Test fun theSizeIsOptionalAndApproximate() {
        // Only for the progress and the space check: a missing, zero, rounded or out-of-range size is "unknown" (0).
        assertEquals(0L, ReeViewCatalog.spec(record { remove("packageSizeBytes") })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 0) })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 268435457L) })!!.bytes)
        assertEquals(0L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", "48.9 MB") })!!.bytes)
        assertEquals(48900000L, ReeViewCatalog.spec(record { addProperty("packageSizeBytes", 48.9e6) })!!.bytes)
        assertEquals(212376L, ReeViewCatalog.spec(record { })!!.bytes)
    }

    @Test fun incompleteOrInconsistentLinksMakeNoSpec() {
        assertNull(ReeViewCatalog.spec(record { remove("packageUrl") }))
        assertNull(ReeViewCatalog.spec(record { add("packageUrl", com.google.gson.JsonNull.INSTANCE) }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "http://dl.reedance.ir/reeview/v000001.rdpack") }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/v000001.rdpack?x=1") }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/v000001.rdpack#x") }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://u@dl.reedance.ir/reeview/v000001.rdpack") }))
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/v01.rdpack") }))
        // The retired hash name is not a pack name any more.
        assertNull(ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/v000001-${"a".repeat(64)}.rdpack") }))
        // The old names are not read.
        assertNull(ReeViewCatalog.spec(record { remove("packageUrl"); addProperty("downloadUrl", "https://dl.reedance.ir/x/v000001.rdpack") }))
    }

    @Test fun buttonsFollowTheVersionTable() {
        val spec = ReeViewCatalog.spec(record { addProperty("packageVersion", 2); addProperty("packageUrl", "https://dl.reedance.ir/reeview/01/01.rdpack") })!!
        fun installed(version: Int) = InstalledReeView(JsonObject().apply { addProperty("contentVersionCode", version) }, File("x"), emptyMap())
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(spec, null)))
        assertEquals(ReeViewButton.UPDATE, reeViewButton(reeViewUpdate(spec, installed(1))))
        assertEquals(Update.UP_TO_DATE, reeViewUpdate(spec, installed(2)))
        assertEquals(Update.RESTORE_MEDIA, reeViewUpdate(spec, installed(2), mediaRemoved = true))
        assertEquals(ReeViewButton.NONE, reeViewButton(reeViewUpdate(spec, installed(2), mediaRemoved = true)))
        assertEquals(Update.NONE, reeViewUpdate(spec, installed(3)))
        assertEquals(ReeViewButton.NONE, reeViewButton(null))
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
        // A simple name rebuilt with Studio 1.0.72 as version 1: the catalog announces it.
        assertEquals(1, spec.version)
        assertNull(spec.namedVersion)
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(spec, null)))
        assertTrue(ReeViewCatalog.films(catalog, "es").isEmpty())
    }

    @Test fun debugCatalogPointsAtVersionedFixtures() {
        val catalog = JsonParser.parseString(File("src/debug/assets/reeview_catalog.json").readText()).asJsonObject
        val films = ReeViewCatalog.films(catalog, "en")
        assertEquals(2, films.size)
        films.forEach { film -> assertEquals(film.movieId, 1, film.pack!!.version) }
        assertEquals(1, films.single { it.movieId == "en-the-lighthouse-keeper" }.pack!!.namedVersion)
    }

    @Test fun indexCasesGiveTheirButtonAndOutcome() {
        val cases = ReeViewFixtures.index.a("cases")
        assertEquals(13, cases.size)
        for(case in cases) {
            val id = case.s("id")
            val spec = ReeViewCatalog.spec(case.obj("catalog"))
            val installed = case.get("installed")?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                InstalledReeView(JsonObject().apply { addProperty("contentVersionCode", it.n("version")) }, File("x"), emptyMap())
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
                    PackVersions.requireInstallable(spec.version, installed?.version, installed?.version)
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
