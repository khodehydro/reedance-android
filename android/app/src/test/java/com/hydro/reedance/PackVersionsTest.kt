package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.install.DirectSongPack
import com.hydro.reedance.install.PackVersions
import com.hydro.reedance.install.StaleHostException
import com.hydro.reedance.install.Update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Deterministic packs (Studio 1.0.72, PACK_FILE_NAMES_FA.md; desktop `src/main/packCheck.ts`): the version alone
 * identifies a pack — the button table, no rollback and the catalog version against the pack's.
 */
class PackVersionsTest {
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private fun reject(message: String? = null, block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch(error: IllegalArgumentException) {
            if(message != null) assertTrue(error.message, error.message!!.contains(message))
        }
    }

    @Test fun onlyAWellFormedPackageVersionCounts() {
        assertEquals(3, PackVersions.version(json("""{"packageVersion":3}""")))
        assertEquals(2147483647, PackVersions.version(json("""{"packageVersion":2147483647}""")))
        for(bad in listOf("""{"packageVersion":"3"}""", """{"packageVersion":0}""", """{"packageVersion":-1}""",
            """{"packageVersion":2147483648}""", """{"packageVersion":1.5}""", """{"packageVersion":null}""", "{}"))
            assertNull(bad, PackVersions.version(json(bad)))
        assertNull(PackVersions.version(null))
        assertEquals(4, PackVersions.version(json("""{"installedVersion":4}"""), "installedVersion"))
    }

    /** §5 case 6: the button of every state (desktop `decideUpdate`). */
    @Test fun buttonTable() {
        assertEquals(Update.NOT_INSTALLED, PackVersions.state(2, null)) // «دانلود»
        assertEquals(Update.AVAILABLE, PackVersions.state(2, 1)) // «به‌روزرسانی» + «نسخهٔ تازه»
        assertEquals(Update.AVAILABLE, PackVersions.state(2, 1, mediaRemoved = true)) // an update brings the media back too
        assertEquals(Update.UP_TO_DATE, PackVersions.state(2, 2)) // «به‌روزه»
        assertEquals(Update.RESTORE_MEDIA, PackVersions.state(2, 2, mediaRemoved = true)) // «بازگرداندن صدا»
        assertEquals(Update.NONE, PackVersions.state(1, 2)) // lower: nothing (no rollback)
        assertEquals(Update.NONE, PackVersions.state(null, 2)) // no catalog version: never guessed
        assertEquals(Update.NONE, PackVersions.state(null, null))
        // The same table for whole catalog records: a record that cannot be downloaded shows nothing.
        val ok = json("""{"packageUrl":"https://dl.reedance.ir/songs/en/01/01/01.rdpack","packageVersion":2}""")
        assertEquals(Update.NOT_INSTALLED, DirectSongPack.decide(ok, null))
        assertEquals(Update.AVAILABLE, DirectSongPack.decide(ok, 1))
        assertEquals(Update.UP_TO_DATE, DirectSongPack.decide(ok, 2))
        assertEquals(Update.RESTORE_MEDIA, DirectSongPack.decide(ok, 2, mediaRemoved = true))
        assertEquals(Update.NONE, DirectSongPack.decide(ok, 3))
        assertEquals(Update.NONE, DirectSongPack.decide(json("""{"packageUrl":"https://dl.reedance.ir/songs/en/01/01/01.rdpack"}"""), null))
        assertEquals(Update.NONE, DirectSongPack.decide(json("""{"packageUrl":"https://dl.reedance.ir/songs/v000003.rdpack","packageVersion":2}"""), 1))
        assertEquals(Update.NONE, DirectSongPack.decide(json("""{"packageUrl":null,"packageVersion":2}"""), null))
    }

    @Test fun installsOnlyGrowAndNeverReplaceTheSameVersion() {
        PackVersions.requireInstallable(2, 1, 1)
        PackVersions.requireInstallable(1, null, null)
        PackVersions.requireInstallable(1, null, 1) // removed v1 comes back: same version, not a rollback
        reject("already installed") { PackVersions.requireInstallable(2, 2, 2) }
        reject("older than the installed") { PackVersions.requireInstallable(1, 2, 2) }
        reject("older than a version installed before") { PackVersions.requireInstallable(1, null, 2) } // after removal
    }

    /** §5 case 7: the catalog says 4, the host still serves 3 — keep the installed pack, say the server is not ready. */
    @Test fun staleHostKeepsTheInstalledPack() {
        PackVersions.requireCatalogVersion(4, 4)
        try { PackVersions.requireCatalogVersion(3, 4); fail("Expected a stale host") } catch(error: StaleHostException) {
            assertEquals(3, error.packVersion)
            assertEquals(4, error.catalogVersion)
            assertTrue(error.message!!.startsWith("نسخهٔ تازه هنوز روی سرور آماده نیست"))
        }
        reject("higher") { PackVersions.requireCatalogVersion(5, 4) }
        // Through the post-download check of a simple name (01.rdpack) and of a versioned one.
        val simple = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
        try { DirectSongPack.check(3, simple, 4); fail("Expected a stale host") } catch(_: StaleHostException) { }
        DirectSongPack.check(4, simple, 4)
        // A versioned name that disagrees with the pack is refused before the stale-host rule (the name is a promise).
        val versioned = DirectSongPack.parse("https://dl.reedance.ir/songs/v000004.rdpack")
        reject("file name") { DirectSongPack.check(3, versioned, 4) }
    }

    @Test fun theCatalogVersionIsRequiredAndAVersionedNameRepeatsIt() {
        val simple = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
        assertEquals(8, DirectSongPack.catalogVersion(json("""{"packageVersion":8}"""), simple))
        reject("packageVersion") { DirectSongPack.catalogVersion(json("{}"), simple) }
        reject("packageVersion") { DirectSongPack.catalogVersion(json("""{"packageVersion":"8"}"""), simple) }
        val versioned = DirectSongPack.parse("https://dl.reedance.ir/songs/v000008.rdpack")
        assertEquals(8, DirectSongPack.catalogVersion(json("""{"packageVersion":8}"""), versioned))
        reject("catalog") { DirectSongPack.catalogVersion(json("""{"packageVersion":9}"""), versioned) }
    }
}
