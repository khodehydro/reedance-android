package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.install.DirectSongPack
import com.hydro.reedance.install.PackVersions
import com.hydro.reedance.install.PackVersions.Announced
import com.hydro.reedance.install.PackVersions.Installed
import com.hydro.reedance.install.Update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** reedance-site-doc `docs/package-version-handoff.md`: update state, version/hash checks and no rollback. */
class PackVersionsTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private fun reject(message: String? = null, block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch(error: IllegalArgumentException) {
            if(message != null) assertTrue(error.message, error.message!!.contains(message))
        }
    }

    @Test fun onlyWellFormedCatalogDataCounts() {
        assertEquals(Announced(3, a), PackVersions.announced(json("""{"packageVersion":3,"packageSha256":"$a"}""")))
        assertEquals(Announced(null, null), PackVersions.announced(json("""{"packageVersion":"3","packageSha256":"${a.uppercase()}"}""")))
        assertEquals(Announced(null, null), PackVersions.announced(json("""{"packageVersion":0}""")))
        assertEquals(Announced(null, null), PackVersions.announced(json("""{"packageVersion":2147483648}""")))
        assertEquals(Announced(null, null), PackVersions.announced(json("""{"packageVersion":1.5}""")))
        assertEquals(Announced(2147483647, null), PackVersions.announced(json("""{"packageVersion":2147483647}""")))
        assertEquals(Announced(null, null), PackVersions.announced(null))
    }

    @Test fun updateIsOfferedOnlyForAHigherAnnouncedVersion() {
        assertEquals(Update.NOT_INSTALLED, PackVersions.state(Announced(2, a), Installed(null, null)))
        assertEquals(Update.AVAILABLE, PackVersions.state(Announced(2, b), Installed(1, a)))
        assertEquals(Update.UP_TO_DATE, PackVersions.state(Announced(2, a), Installed(2, a)))
        assertEquals(Update.UP_TO_DATE, PackVersions.state(Announced(2, null), Installed(2, a)))
        assertEquals(Update.UP_TO_DATE, PackVersions.state(Announced(1, b), Installed(2, a))) // never a rollback
        assertEquals(Update.CONFLICT, PackVersions.state(Announced(2, b), Installed(2, a)))
        // Offline / unreviewed catalog entry: no version announced, no update assumed.
        assertEquals(Update.UNKNOWN, PackVersions.state(Announced(null, b), Installed(2, a)))
    }

    @Test fun installsOnlyGrowAndNeverReplaceTheSameVersion() {
        PackVersions.requireInstallable(2, b, Installed(1, a), 1)
        PackVersions.requireInstallable(1, a, Installed(null, null), null)
        reject("already installed") { PackVersions.requireInstallable(2, a, Installed(2, a), 2) }
        reject("Mismatch") { PackVersions.requireInstallable(2, b, Installed(2, a), 2) }
        reject("older than the installed") { PackVersions.requireInstallable(1, b, Installed(2, a), 2) }
        reject("already published") { PackVersions.requireInstallable(1, b, Installed(null, null), 2) } // after removal
    }

    @Test fun installedShaComesFromProvenanceOrGenerationFolder() {
        assertEquals(a, PackVersions.installedSha256("/files/packs/x/8-$b-stage", "DIRECT:$a"))
        assertEquals(b, PackVersions.installedSha256("/files/packs/x/8-$b-.stage-1", "f".repeat(64))) // signed manifest
        assertNull(PackVersions.installedSha256("/files/packs/x/legacy", "c".repeat(64)))
    }

    @Test fun songVersionMustMatchTheCatalogAndNewPacksNeedRelease() {
        val release = json("""{"release":{"contentVersionCode":8,"displayVersion":"1.2.0"}}""")
        val legacy = JsonObject()
        assertEquals(8, DirectSongPack.version(release, null, 8))
        reject("catalog") { DirectSongPack.version(release, null, 9) }
        assertEquals(1, DirectSongPack.version(legacy, null)) // fixed name, no catalog version: legacy policy
        assertEquals(5, DirectSongPack.version(legacy, 5, 5)) // legacy versioned name
        reject("release") { DirectSongPack.version(legacy, null, 3) } // reviewed by version → release required
        val name = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
        val source = json("""{"packageUrl":"https://dl.reedance.ir/songs/en/01/01/01.rdpack","packageVersion":8,"packageSha256":"$a"}""")
        assertEquals(Announced(8, a), DirectSongPack.announced(source, name))
        val versioned = DirectSongPack.parse("https://dl.reedance.ir/songs/v000008-$a.rdpack")
        reject { DirectSongPack.announced(json("""{"packageVersion":9}"""), versioned) }
        reject { DirectSongPack.announced(json("""{"packageSha256":"$b"}"""), versioned) }
        assertEquals(8, DirectSongPack.payload("x", "en", null, a, 8).get("catalogVersion").asInt)
    }
}
