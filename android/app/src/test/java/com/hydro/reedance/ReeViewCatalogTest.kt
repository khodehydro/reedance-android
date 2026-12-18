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
        "durationMs": 70100, "packageSizeBytes": 212376,
        "packageUrl": "https://dl.reedance.ir/reeview/en/en-the-lighthouse-keeper/v000001.rdpack" }""").asJsonObject.apply(edit)

    @Test fun completeRecordMakesASpec() {
        val film = ReeViewCatalog.film(record())!!
        assertEquals(ReeViewPackSpec("en-the-lighthouse-keeper", "en", record().s("packageUrl"), 212376, "free"), film.pack)
        assertEquals(1, film.pack!!.namedVersion)
        assertFalse(film.premium)
        assertEquals(5, film.cardCount)
        assertEquals(2024, film.year)
        // A simple file name is allowed; the version is the pack's own.
        val simple = ReeViewCatalog.spec(record { addProperty("packageUrl", "https://dl.reedance.ir/reeview/en/01.rdpack") })!!
        assertNull(simple.namedVersion)
    }

    @Test fun noPackageVersionIsNeededOrRead() {
        val simple: JsonObject.() -> Unit = { addProperty("packageUrl", "https://dl.reedance.ir/reeview/01/01.rdpack") }
        // #40: the version is only the one inside the pack; a link is enough for both name shapes.
        val plain = ReeViewCatalog.spec(record { simple() })!!
        assertNull(plain.namedVersion)
        assertEquals(1, ReeViewCatalog.spec(record { })!!.namedVersion)
        // A leftover packageVersion is ignored, whatever it says.
        for(leftover in listOf(0, 2, 99)) assertEquals(plain, ReeViewCatalog.spec(record { simple(); addProperty("packageVersion", leftover) }))
        assertEquals(1, ReeViewCatalog.spec(record { addProperty("packageVersion", 2) })!!.namedVersion)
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

    @Test fun buttonsFollowTheHostTable() {
        fun installed(version: Int) = InstalledReeView(JsonObject().apply { addProperty("contentVersionCode", version) }, File("x"), emptyMap())
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(null, null)))
        assertEquals(ReeViewButton.UPDATE, reeViewButton(reeViewUpdate(installed(1), hostChanged = true)))
        assertEquals(Update.UP_TO_DATE, reeViewUpdate(installed(2), hostChanged = false))
        assertEquals(Update.UP_TO_DATE, reeViewUpdate(installed(2), hostChanged = null)) // offline: no update shown
        assertEquals(Update.RESTORE_MEDIA, reeViewUpdate(installed(2), hostChanged = false, mediaRemoved = true))
        assertEquals(ReeViewButton.NONE, reeViewButton(reeViewUpdate(installed(2), hostChanged = false, mediaRemoved = true)))
        assertEquals(Update.AVAILABLE, reeViewUpdate(installed(2), hostChanged = true, mediaRemoved = true)) // brings clips back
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
        // A simple name and no version in the app: whatever the host serves is the version (#40).
        assertNull(spec.namedVersion)
        assertFalse(catalog.getAsJsonArray("films").any { it.asJsonObject.has("packageVersion") })
        assertEquals(ReeViewButton.DOWNLOAD, reeViewButton(reeViewUpdate(null, null)))
        assertTrue(ReeViewCatalog.films(catalog, "es").isEmpty())
    }

    @Test fun debugCatalogPointsAtVersionedFixtures() {
        val catalog = JsonParser.parseString(File("src/debug/assets/reeview_catalog.json").readText()).asJsonObject
        val films = ReeViewCatalog.films(catalog, "en")
        assertEquals(2, films.size)
        films.forEach { film -> assertNotNull(film.movieId, film.pack) }
        assertFalse(catalog.getAsJsonArray("films").any { it.asJsonObject.has("packageVersion") })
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
            // The file the link serves (the case's own, the installed one when up to date, else the named version) and
            // what the host's headers would say: another file than the installed one (deterministic packs).
            val installedFile = case.get("installed")?.takeIf { it.isJsonObject }?.asJsonObject?.s("file")
            val served = case.get("file")?.takeIf { it.isJsonPrimitive }?.asString
                ?: (if(case.s("expect") == "no-action") installedFile else spec?.namedVersion?.let { spec.url.substringAfterLast('/') })
            val hostChanged = served?.let { file -> installedFile?.let { !ReeViewFixtures.bytes(file).contentEquals(ReeViewFixtures.bytes(it)) } }
            val update = spec?.let { reeViewUpdate(installed, hostChanged) }
            val button = reeViewButton(update).name.lowercase()
            if(id == "reeview-wrong-language") {
                // Android skips the record before downloading (§12.2 note): spec == null || install rejected.
                assertNull(id, spec); continue
            }
            // The rollback case's result came from the catalog number: under the app's rule the host's file differs from
            // the installed one («به‌روزرسانی»), and the older pack is refused after the download.
            val (expectedButton, expected) = if(id == "reeview-rollback-v1-after-v2") "update" to "reject" else case.s("button") to case.s("expect")
            assertEquals(id, expectedButton, button)
            when(expected) {
                "no-action" -> assertEquals(id, Update.UP_TO_DATE, update)
                "refuse" -> assertTrue(id, spec == null && served == null)
                "install", "reject" -> {
                    val error = ReeViewFixtures.temp { root -> runCatching {
                        val film = ReeViewFixtures.install(served!!, spec!!, root)
                        PackVersions.requireInstallable(film.n("contentVersionCode").toInt(), installed?.version, installed?.version)
                    }.exceptionOrNull() }
                    assertEquals("$id: $error", expected == "install", error == null)
                }
                else -> fail(id)
            }
        }
    }
}
