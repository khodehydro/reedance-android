package com.hydro.reedance

import com.google.gson.JsonParser
import com.hydro.reedance.install.DirectSongPack
import com.hydro.reedance.install.PackVersions
import com.hydro.reedance.install.RemoteStamp
import com.hydro.reedance.install.RemoteStamps
import com.hydro.reedance.install.Update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Pack versions (#40): the only version is the one inside the pack; nothing in the app pins one. Whether the host serves
 * a new pack is told by its headers (`Last-Modified` / `ETag` / length), and installs only grow.
 */
class PackVersionsTest {
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private fun reject(message: String? = null, block: () -> Unit) {
        try { block(); fail("Expected rejection") } catch(error: IllegalArgumentException) {
            if(message != null) assertTrue(error.message, error.message!!.contains(message))
        }
    }

    @Test fun onlyAWellFormedVersionCounts() {
        assertEquals(3, PackVersions.version(json("""{"installedVersion":3}"""), "installedVersion"))
        assertEquals(2147483647, PackVersions.version(json("""{"contentVersionCode":2147483647}"""), "contentVersionCode"))
        for(bad in listOf("""{"v":"3"}""", """{"v":0}""", """{"v":-1}""", """{"v":2147483648}""", """{"v":1.5}""", """{"v":null}""", "{}"))
            assertNull(bad, PackVersions.version(json(bad), "v"))
        assertNull(PackVersions.version(null, "v"))
    }

    /** The button of every state: installed or not, the host's file changed or not, media removed or not. */
    @Test fun buttonTable() {
        assertEquals(Update.NOT_INSTALLED, PackVersions.state(null, null)) // «دانلود»
        assertEquals(Update.NOT_INSTALLED, PackVersions.state(null, true))
        assertEquals(Update.AVAILABLE, PackVersions.state(1, true)) // «به‌روزرسانی» + «نسخهٔ تازه»
        assertEquals(Update.AVAILABLE, PackVersions.state(1, true, mediaRemoved = true)) // an update brings the media back too
        assertEquals(Update.UP_TO_DATE, PackVersions.state(2, false)) // «به‌روزه»
        assertEquals(Update.UP_TO_DATE, PackVersions.state(2, null)) // unknown (offline): no update shown
        assertEquals(Update.RESTORE_MEDIA, PackVersions.state(2, false, mediaRemoved = true)) // «بازگرداندن صدا»
        // The same table for whole catalog records: a record without a valid link shows nothing; no version is read.
        val ok = json("""{"packageUrl":"https://dl.reedance.ir/songs/en/01/01/01.rdpack"}""")
        assertEquals(Update.NOT_INSTALLED, DirectSongPack.decide(ok, null, null))
        assertEquals(Update.AVAILABLE, DirectSongPack.decide(ok, 1, true))
        assertEquals(Update.UP_TO_DATE, DirectSongPack.decide(ok, 2, false))
        assertEquals(Update.RESTORE_MEDIA, DirectSongPack.decide(ok, 2, false, mediaRemoved = true))
        assertEquals(Update.AVAILABLE, DirectSongPack.decide(json("""{"packageUrl":"https://dl.reedance.ir/songs/en/01/01/01.rdpack","packageVersion":1}"""), 2, true))
        assertEquals(Update.NONE, DirectSongPack.decide(json("""{"packageUrl":null}"""), null, null))
        assertEquals(Update.NONE, DirectSongPack.decide(json("""{"packageUrl":"https://dl.reedance.ir/songs/v01.rdpack"}"""), 1, true))
    }

    @Test fun installsOnlyGrowAndAnyHigherVersionInstalls() {
        PackVersions.requireInstallable(2, 1, 1)
        PackVersions.requireInstallable(9, 1, 1) // any higher version: no catalog number to match (#40)
        PackVersions.requireInstallable(1, null, null)
        PackVersions.requireInstallable(1, null, 1) // removed v1 comes back: same version, not a rollback
        reject("already installed") { PackVersions.requireInstallable(2, 2, 2) }
        reject("older than the installed") { PackVersions.requireInstallable(1, 2, 2) }
        reject("older than a version installed before") { PackVersions.requireInstallable(1, null, 2) } // after removal
    }

    /** The host's headers against the ones recorded at install: a replaced file on the same link is an update. */
    @Test fun hostHeadersTellWhenThePackChanged() {
        val installed = RemoteStamp.of("Mon, 30 Nov 2026 10:00:00 GMT", "\"abc\"", 4542)
        assertEquals(false, RemoteStamps.changed(installed, installed))
        assertEquals(true, RemoteStamps.changed(installed, installed.copy(length = 4562))) // another size: another file
        assertEquals(true, RemoteStamps.changed(installed, installed.copy(lastModified = "Tue, 01 Dec 2026 09:00:00 GMT")))
        assertEquals(true, RemoteStamps.changed(RemoteStamp.of(null, "\"abc\"", null), RemoteStamp.of(null, "\"def\"", null)))
        assertEquals(false, RemoteStamps.changed(RemoteStamp.of(null, "W/\"abc\"", null), RemoteStamp.of(null, "\"abc\"", null)))
        assertEquals(false, RemoteStamps.changed(RemoteStamp.of(null, null, 4542), RemoteStamp.of(null, null, 4542)))
        // Installed before headers were recorded: offered once; the same version again only records the headers.
        assertEquals(true, RemoteStamps.changed(null, installed))
        // No answer, or a host without any of the three headers: unknown, nothing is shown.
        assertNull(RemoteStamps.changed(installed, null))
        assertNull(RemoteStamps.changed(installed, RemoteStamp.of(" ", "", 0)))
        assertNull(RemoteStamps.changed(RemoteStamp.of("Mon, 30 Nov 2026 10:00:00 GMT", null, null), RemoteStamp.of(null, "\"abc\"", null)))
        // Saved and read back the same.
        assertEquals(installed, RemoteStamp.fromJson(installed.toJson()))
        assertNull(RemoteStamp.fromJson(json("{}")))
        assertFalse(RemoteStamp().known)
    }

    @Test fun aVersionedNameRepeatsThePackVersionAndASimpleNameTakesAnyVersion() {
        val simple = DirectSongPack.parse("https://dl.reedance.ir/songs/en/01/01/01.rdpack")
        DirectSongPack.check(3, simple)
        DirectSongPack.check(4, simple) // the host replaced 01.rdpack with a newer pack: installs (#40)
        val versioned = DirectSongPack.parse("https://dl.reedance.ir/songs/v000004.rdpack")
        DirectSongPack.check(4, versioned)
        reject("file name") { DirectSongPack.check(3, versioned) } // the name is a promise
        reject("file name") { DirectSongPack.check(5, versioned) }
    }
}
