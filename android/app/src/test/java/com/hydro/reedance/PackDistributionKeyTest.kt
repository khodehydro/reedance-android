package com.hydro.reedance

import com.hydro.reedance.install.PackDistributionKey
import com.hydro.reedance.install.StudioEmbeddedKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** Reedance Studio exports with one fixed key pair (reedance-desktop docs/ANDROID_PACK_SPEC.md §1), in every build type. */
class PackDistributionKeyTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun encMainIsTheStudioPackKey() {
        assertEquals("54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000", hex(PackDistributionKey.load("enc-main")))
        assertEquals("a5ee7bee7a114353c169baf6a50ae3ceb25002418a71632ecf2b012e84ebd4e3", hex(StudioEmbeddedKeys.signingPublicKey()))
        // Each call returns its own copy, so wiping one after decryption never breaks the next install.
        PackDistributionKey.load("enc-main").fill(0)
        assertEquals("54a096a2", hex(PackDistributionKey.load("enc-main")).take(8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownDistributionKeyIdsAreRejected() {
        PackDistributionKey.load("enc-not-provisioned")
    }

    @Test fun songManifestsNoLongerShipInTheApp() {
        // Songs install straight from their .rdpack (Studio 1.0.28+, install/DirectSongPack.kt); signed
        // latest.json manifests remain for ReeTalk and for remote song manifests only.
        assertFalse(File("src/main/assets/packs").exists())
    }
}
