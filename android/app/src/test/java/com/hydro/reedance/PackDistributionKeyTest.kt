package com.hydro.reedance

import com.hydro.reedance.install.PackDistributionKey
import com.hydro.reedance.install.StudioEmbeddedKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** Reedance Studio exports with one fixed pack key (reedance-desktop docs/ANDROID_PACK_SPEC.md §1), in every build type. */
class PackDistributionKeyTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun encMainIsTheStudioPackKey() {
        assertEquals("54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000", hex(PackDistributionKey.load("enc-main")))
        // Each call returns its own copy, so wiping one after decryption never breaks the next install.
        PackDistributionKey.load("enc-main").fill(0)
        assertEquals("54a096a2", hex(PackDistributionKey.load("enc-main")).take(8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownDistributionKeyIdsAreRejected() {
        PackDistributionKey.load("enc-not-provisioned")
    }

    @Test fun noSigningKeyShipsSinceThereIsNoManifest() {
        // Studio 1.0.72: the GCM tag authenticates the pack; nothing is signed, so the app embeds no signing key.
        val names = StudioEmbeddedKeys::class.java.declaredMethods.map { it.name } + StudioEmbeddedKeys::class.java.declaredFields.map { it.name }
        assertFalse(names.toString(), names.any { it.contains("sign", ignoreCase = true) })
    }

    @Test fun songManifestsNoLongerShipInTheApp() {
        // Songs install straight from their .rdpack (install/DirectSongPack.kt); Studio 1.0.72 has no manifest at all.
        assertFalse(File("src/main/assets/packs").exists())
    }
}
